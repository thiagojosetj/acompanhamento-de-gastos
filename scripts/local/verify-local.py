"""Verifica o diário Windows em perfil descartável, usando apenas dados sintéticos."""
import http.cookiejar
import json
import os
from pathlib import Path
import queue
import re
import shutil
import socket
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid


LAUNCH_STAGES = {'pacote', 'porta', 'destino', 'leitura-copia', 'senha-copia', 'pasta', 'trava',
                 'credenciais', 'initdb', 'perfil', 'cluster', 'permissoes', 'postgres',
                 'identidade-postgres', 'usuario-banco', 'restauracao', 'identidade-copia',
                 'marcador-ready', 'backup', 'aplicacao', 'sessao'}


class VerificationFailure(RuntimeError):
    """A diagnostic derived only from fixed labels in this synthetic verifier."""


def require(condition, stage):
    if not condition:
        raise VerificationFailure(stage)


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, request, fp, code, message, headers, newurl):
        return None


def start(folder, env, name):
    cmd = Path(env['SYSTEMROOT']) / 'System32' / 'cmd.exe'
    process = subprocess.Popen([str(cmd), '/d', '/c', name + ' --no-browser'], cwd=folder, env=env,
                               stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                               creationflags=subprocess.CREATE_NO_WINDOW)
    events = queue.Queue()
    events.stage = 'sem-indicador'

    def read():
        try:
            for raw in process.stdout:
                text = raw.decode('utf-8', 'replace').strip()
                marker = re.fullmatch(r'CLARA_ETAPA: ([a-z-]+)', text)
                if marker and marker[1] in LAUNCH_STAGES:
                    events.stage = marker[1]
                else:
                    match = re.fullmatch(r'(Endereco|Usuario|Senha)\s*:\s*(.+)', text)
                    if match:
                        events.put((match[1], match[2]))
        except (OSError, ValueError):
            # A closed pipe must not expose launcher output or a thread traceback.
            pass
        finally:
            events.put(None)

    import threading
    threading.Thread(target=read, daemon=True).start()
    return process, events


def credentials(events):
    deadline = time.monotonic() + 260
    config = {}
    while len(config) < 3:
        try:
            item = events.get(timeout=max(0.1, deadline - time.monotonic()))
        except queue.Empty:
            raise VerificationFailure('Inicializacao: tempo excedido (' + events.stage + ')') from None
        require(item is not None, 'Inicializacao: saida antecipada (' + events.stage + ')')
        require(time.monotonic() < deadline, 'Inicializacao: tempo excedido (' + events.stage + ')')
        config[item[0]] = item[1]
    require(config['Endereco'] == 'http://127.0.0.1:18181/', 'Endereco local')
    return config


def stop(process):
    try:
        require(process.poll() is None, 'Encerramento: saida antecipada')
        try:
            process.stdin.write(b'\r\n')
            process.stdin.flush()
        except BrokenPipeError:
            process.wait(timeout=85)
            raise VerificationFailure('Encerramento: canal de entrada fechado') from None
        require(process.wait(timeout=85) == 0, 'Encerramento: iniciador falhou')
    except subprocess.TimeoutExpired:
        raise VerificationFailure('Encerramento: tempo excedido') from None
    finally:
        if process.poll() is not None:
            try:
                process.stdin.close()
            except BrokenPipeError:
                pass
            process.stdout.close()


def port_closed():
    with socket.socket() as probe:
        probe.settimeout(2)
        require(probe.connect_ex(('127.0.0.1', 18181)) != 0, 'Porta ainda aberta')


def exercise(config, create=False):
    browser = urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect(),
        urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
    base = config['Endereco']

    def request(path, method='GET', data=None, headers=None, expected=200):
        req = urllib.request.Request(base + path, data=data, headers=headers or {}, method=method)
        try:
            with browser.open(req, timeout=30) as response:
                require(response.status == expected, 'Resposta HTTP')
                return response.read()
        except urllib.error.HTTPError as error:
            require(error.code == expected, 'Resposta HTTP')
            return b''

    def csrf():
        token = json.loads(request('api/csrf'))
        return {token['headerName']: token['token']}

    def form(path, values):
        request(path, 'POST', urllib.parse.urlencode(values).encode('utf-8'), csrf(), 204)

    def json_write(path, method, payload, status, extra=None):
        headers = {**csrf(), 'Content-Type': 'application/json', **(extra or {})}
        return request(path, method, json.dumps(payload).encode('utf-8'), headers, status)

    path = 'api/transactions?month=2026-06'
    request(path, expected=401)
    form('login', {'username': config['Usuario'], 'password': config['Senha']})
    initial = json.loads(request(path))['transactions']
    entry = {'date': '2026-06-12', 'description': 'Compra sintetica local', 'amountMinor': 1234, 'kind': 'EXPENSE'}
    edited = {**entry, 'description': 'Compra sintetica revisada', 'amountMinor': 1279}
    if create:
        require(initial == [], 'Diario inicialmente vazio')
        created = json.loads(json_write('api/transactions', 'POST', entry, 201, {'Idempotency-Key': str(uuid.uuid4())}))
        rows = json.loads(request(path))['transactions']
        require(len(rows) == 1 and rows[0]['id'] == created['id'], 'Lancamento criado')
        json_write('api/transactions/' + created['id'], 'PUT', {**edited, 'revision': rows[0]['revision']}, 204)
    rows = json.loads(request(path))['transactions']
    require(len(rows) == 1 and all(rows[0].get(key) == value for key, value in edited.items()), 'Recuperacao exata')
    result = rows[0]['id']
    form('logout', {})
    request(path, expected=401)
    return result


def run(folder):
    require(os.name == 'nt', 'Windows')
    folder = folder.resolve(strict=True)
    required = ('Criar-Diario.cmd', 'Abrir-Diario.cmd', 'Abrir-Bancos.cmd', 'Abrir-Celular.cmd', 'Verificar-Bancos.cmd',
                'Abrir-Bancos-Celular.cmd', 'Testar-Bancos.html', 'Exemplo-BTG-Agosto-2026.csv',
                'Exemplo-Rico-Agosto-2026.csv', 'Exemplo-XP-Agosto-2026.csv', 'docs/EXEMPLOS_BANCARIOS.md')
    require(all((folder / name).is_file() for name in required), 'Pacote')
    # Never contact a service that was already listening on the fixed port.
    with socket.socket() as probe:
        probe.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
        probe.bind(('127.0.0.1', 18181))
    profile = Path(tempfile.mkdtemp(prefix='clara-teste-local-')).resolve()
    for name in ('local', 'temp', 'roaming', 'user'):
        (profile / name).mkdir()
    env = dict(os.environ, LOCALAPPDATA=str(profile / 'local'), TEMP=str(profile / 'temp'),
               TMP=str(profile / 'temp'), APPDATA=str(profile / 'roaming'), USERPROFILE=str(profile / 'user'))
    for key in tuple(env):
        if key.upper().startswith(('DB_', 'APP_', 'SPRING_', 'PG', 'POSTGRES_')):
            env.pop(key, None)
    for key in ('JAVA_TOOL_OPTIONS', 'JDK_JAVA_OPTIONS', '_JAVA_OPTIONS', 'CLASSPATH'):
        env.pop(key, None)
    active = []
    clean = False
    try:
        # Redirected input must never enable a check or start the web application.
        cmd = Path(env['SYSTEMROOT']) / 'System32' / 'cmd.exe'
        result = subprocess.run([str(cmd), '/d', '/c', 'Verificar-Bancos.cmd'], cwd=folder, env=env,
                                input=b'\r\n', stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                timeout=20, creationflags=subprocess.CREATE_NO_WINDOW)
        require(result.returncode == 2 and b'sem console interativo' in result.stdout
                and b'Clara | Verificar' not in result.stdout and b'Digite SIM' not in result.stdout,
                'Verificacao de bancos')
        port_closed()
        process, events = start(folder, env, 'Criar-Diario.cmd')
        active.append(process)
        first = credentials(events)
        # A second instance must refuse without taking ownership of the active database.
        for name in ('Criar-Diario.cmd', 'Abrir-Diario.cmd'):
            other, other_events = start(folder, env, name)
            active.append(other)
            require(other.wait(timeout=35) != 0, 'Instancia concorrente aceita')
            other.stdin.close()
            other.stdout.close()
        identity = exercise(first, create=True)
        stop(process)
        port_closed()
        # The first launch must never replace a closed diary, even with the port free.
        existing, _ = start(folder, env, 'Criar-Diario.cmd')
        active.append(existing)
        require(existing.wait(timeout=35) != 0, 'Segunda criacao aceita')
        existing.stdin.close()
        existing.stdout.close()
        home = profile / 'local' / 'ClaraDiario-v1'
        require((home / 'ready').is_file() and (home / 'database.dpapi').is_file()
                and not (home / 'initial-password').exists(), 'Inicializacao incompleta')
        process, events = start(folder, env, 'Abrir-Diario.cmd')
        active.append(process)
        second = credentials(events)
        require(second['Usuario'] == first['Usuario'] and second['Senha'] != first['Senha'], 'Identidade e senha de sessao')
        require(exercise(second) == identity, 'Identidade do lancamento')
        stop(process)
        port_closed()
        clean = True
    finally:
        for process in active:
            if process.poll() is None:
                try:
                    stop(process)
                except (OSError, subprocess.TimeoutExpired, RuntimeError):
                    clean = False
        if clean:
            shutil.rmtree(profile)
        else:
            print('Encerramento nao confirmado. Perfil de teste preservado.', file=sys.stderr)
    print('Diario sintetico criado, editado e recuperado. Concorrencia e encerramento conferidos.')


if __name__ == '__main__':
    if len(sys.argv) != 2:
        sys.exit('Uso: python verify-local.py <pasta-externa-do-pacote>')
    try:
        run(Path(sys.argv[1]))
    except VerificationFailure as error:
        sys.exit('Falha no ensaio sintetico local: ' + str(error) + '.')
    except BrokenPipeError:
        sys.exit('Falha no ensaio sintetico local: canal de entrada fechado.')
    except (OSError, RuntimeError, ValueError, KeyError, queue.Empty, subprocess.SubprocessError):
        sys.exit('Falha no ensaio sintetico local.')
