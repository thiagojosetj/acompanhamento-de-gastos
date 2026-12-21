"""Ensaio Windows de backup e recuperação com perfil e dados sintéticos isolados."""
import importlib.util
import os
from pathlib import Path
import queue
import secrets
import shutil
import subprocess
import sys
import tempfile
import time


sys.dont_write_bytecode = True
spec = importlib.util.spec_from_file_location('verify_local', Path(__file__).with_name('verify-local.py'))
local = importlib.util.module_from_spec(spec)
spec.loader.exec_module(local)
TIMEOUT = 220
PASSWORD = secrets.token_urlsafe(32)


def ready(events):
    deadline = time.monotonic() + TIMEOUT
    config = {}
    while len(config) < 3:
        item = events.get(timeout=max(0.1, deadline - time.monotonic()))
        local.require(item is not None and time.monotonic() < deadline, 'Inicializacao')
        config[item[0]] = item[1]
    local.require(config['Endereco'] == 'http://127.0.0.1:18181/', 'Endereco local')
    return config


def command(folder, env, name, lines, processes, success):
    cmd = Path(env['SYSTEMROOT']) / 'System32' / 'cmd.exe'
    process = subprocess.Popen([str(cmd), '/d', '/c', name + ' --no-browser'], cwd=folder, env=env,
                               stdin=subprocess.PIPE, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                               creationflags=subprocess.CREATE_NO_WINDOW)
    processes.append(process)
    try:
        process.communicate(('\n'.join(lines) + '\n').encode('utf-8'), timeout=TIMEOUT)
    except subprocess.TimeoutExpired:
        # Stop only this test command and its descendants. Keep the artificial profile for inspection.
        if process.poll() is None:
            subprocess.run([str(cmd.with_name('taskkill.exe')), '/PID', str(process.pid), '/T', '/F'],
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=20, check=True)
        process.wait(timeout=30)
        raise
    local.require((process.returncode == 0) == success, 'Resultado do comando')


def run(folder):
    local.require(os.name == 'nt', 'Windows')
    folder = folder.resolve(strict=True)
    names = ('Criar-Diario.cmd', 'Abrir-Diario.cmd', 'Salvar-Copia.cmd', 'Restaurar-Copia.cmd', 'Abrir-Recuperado.cmd')
    local.require(all((folder / name).is_file() for name in names), 'Pacote')
    local.port_closed()
    profile = Path(tempfile.mkdtemp(prefix='clara-backup-teste-')).resolve()
    parent = profile.parent
    for name in ('local', 'temp', 'roaming', 'user'):
        (profile / name).mkdir()
    env = dict(os.environ, LOCALAPPDATA=str(profile / 'local'), TEMP=str(profile / 'temp'),
               TMP=str(profile / 'temp'), APPDATA=str(profile / 'roaming'), USERPROFILE=str(profile / 'user'))
    for key in tuple(env):
        if key.upper().startswith(('DB_', 'APP_', 'SPRING_', 'PG', 'POSTGRES_')) or key.upper() in (
                'JAVA_TOOL_OPTIONS', 'JDK_JAVA_OPTIONS', '_JAVA_OPTIONS', 'CLASSPATH'):
            env.pop(key, None)
    processes, sessions = [], []
    clean = False

    def launch(name, create=False):
        local.port_closed()
        process, events = local.start(folder, env, name)
        processes.append(process)
        sessions.append(process)
        config = ready(events)
        identity = local.exercise(config, create=create)
        local.stop(process)
        local.port_closed()
        return identity

    try:
        identity = launch('Criar-Diario.cmd', create=True)
        command(folder, env, 'Salvar-Copia.cmd', [PASSWORD, PASSWORD], processes, True)
        base = profile / 'local' / 'ClaraDiario-v1' / 'copias'
        local.require(base.is_dir() and base.resolve().is_relative_to(profile), 'Pasta da copia')
        copies = list(base.glob('*.gastosbackup'))
        local.require(len(copies) == 1 and copies[0].is_file() and copies[0].resolve().is_relative_to(profile), 'Copia unica')
        original = copies[0].resolve()
        damaged = profile / 'copia-adulterada.gastosbackup'
        data = bytearray(original.read_bytes())
        local.require(len(data) > 32, 'Copia vazia')
        data[-1] ^= 1
        damaged.write_bytes(data)
        restored = profile / 'local' / 'ClaraRecuperado-v1'
        for source, password in ((original, secrets.token_urlsafe(32)), (damaged, PASSWORD)):
            command(folder, env, 'Restaurar-Copia.cmd', [str(source), password], processes, False)
            local.require(not restored.exists(), 'Restauracao recusada criou pasta')
        command(folder, env, 'Restaurar-Copia.cmd', [str(original), PASSWORD], processes, True)
        local.require(restored.is_dir() and restored.resolve().is_relative_to(profile), 'Pasta recuperada')
        command(folder, env, 'Restaurar-Copia.cmd', [str(original), PASSWORD], processes, False)
        local.require(launch('Abrir-Recuperado.cmd') == identity, 'Identidade recuperada')
        local.require(launch('Abrir-Diario.cmd') == identity, 'Original preservado')
        local.port_closed()
        clean = True
    finally:
        if not clean:
            # Request a normal shutdown only for launchers that could own a session.
            for process in sessions:
                if process.poll() is None:
                    try:
                        local.stop(process)
                    except (OSError, RuntimeError, subprocess.SubprocessError):
                        pass
            print('Ensaio nao confirmado. Perfil temporario preservado.', file=sys.stderr)
        else:
            local.require(all(p.poll() is not None for p in processes), 'Processos ativos')
            local.require(profile.parent == parent and profile.name.startswith('clara-backup-teste-')
                          and profile.resolve() == profile, 'Perfil temporario inesperado')
            shutil.rmtree(profile)


if __name__ == '__main__':
    if len(sys.argv) != 2:
        sys.exit('Uso: python verify-backup.py <pasta-externa-do-pacote>')
    try:
        run(Path(sys.argv[1]))
    except Exception:
        sys.exit('Falha no ensaio sintetico de backup.')
    print('Backup, recusas, recuperacao e diario original conferidos.')
