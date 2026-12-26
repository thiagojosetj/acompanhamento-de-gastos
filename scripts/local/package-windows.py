"""Build Clara's Windows distribution from the already-built, local inputs."""

import argparse
import hashlib
import os
from pathlib import Path
import re
import shutil
import stat
import subprocess
import sys
import tempfile
from zipfile import BadZipFile, ZIP_DEFLATED, ZipFile


POSTGRES_SHA256 = 'a8cc32b7b87f849fe02f53a07a08f5f3fea1941bd607d347f1454e0502806a08'
LICENSES = {'server_license.txt', 'commandlinetools_3rd_party_licenses.txt'}
PG_REQUIRED = {'pgsql/bin/' + name for name in (
    'postgres.exe', 'pg_ctl.exe', 'initdb.exe', 'pg_dump.exe', 'pg_restore.exe', 'psql.exe')}
PG_REQUIRED |= {'pgsql/' + name for name in LICENSES}
LOCAL_FILES = ('Criar-Diario.cmd', 'Abrir-Diario.cmd', 'Salvar-Copia.cmd', 'Restaurar-Copia.cmd', 'Verificar-Bancos.cmd',
               'Abrir-Recuperado.cmd', 'Abrir-Celular.cmd', 'Abrir-Bancos.cmd', 'Abrir-Bancos-Celular.cmd',
               'Verificar-Celular.cmd', 'ClaraMobileReadiness.ps1', 'ClaraLocal.java', 'ClaraTailnet.ps1',
               '00-Comece-aqui.html', 'Configurar-Celular.html', 'Exemplo-Junho-2026.csv',
               'Exemplo-BTG-Agosto-2026.csv', 'Exemplo-Rico-Agosto-2026.csv', 'Exemplo-XP-Agosto-2026.csv')
PREVIEW_FILES = ('Abrir-Clara.cmd', 'ClaraPreview.java', 'Consultar-Sandbox.cmd')
ANDROID_FILES = ('Abrir-Android-USB.cmd', 'ClaraAndroid.java')
WINDOWS_RESERVED = re.compile(r'^(CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³])$', re.I)


def require(condition, message):
    if not condition:
        raise ValueError(message)


def checked_file(path):
    require(path.is_file() and path.resolve(strict=True) == path, 'Arquivo ausente, redirecionado ou inesperado.')
    return path


def input_path(requested):
    return checked_file(Path(os.path.abspath(requested)))


def safe_part(part):
    return (part and part not in ('.', '..')
            and not any(ord(c) < 32 or c in '\\<>:"|?*' for c in part)
            and not part.endswith((' ', '.')) and not WINDOWS_RESERVED.fullmatch(part.split('.')[0].rstrip(' ')))


def output_path(repo, requested):
    require(requested.suffix.lower() == '.zip' and safe_part(requested.name), 'Escolha uma saída .zip nova.')
    parent = requested.parent.resolve(strict=True)
    path = parent / requested.name
    require(parent.is_dir(), 'A pasta de destino precisa existir.')
    require(not path.is_relative_to(repo), 'O pacote precisa ficar fora do repositório.')
    require(all(part.lower() != '.git' for part in parent.parts)
            and not any((folder / '.git').exists() for folder in (parent, *parent.parents)),
            'O pacote precisa ficar fora de qualquer árvore Git.')
    require(not os.path.lexists(path), 'A saída já existe.')
    return path


def verify_postgres_digest(stream):
    digest = hashlib.file_digest(stream, 'sha256').hexdigest()
    require(digest == POSTGRES_SHA256, 'SHA-256 do ZIP PostgreSQL 17.12-4 não corresponde ao binário aprovado.')
    stream.seek(0)


def safe_member(info):
    name = info.filename
    parts = name.removesuffix('/').split('/')
    require(info.orig_filename == name and all(safe_part(part) for part in parts), 'Caminho impróprio no ZIP de origem.')
    mode = stat.S_IFMT(info.external_attr >> 16)
    require(mode in (0, stat.S_IFDIR if info.is_dir() else stat.S_IFREG)
            and not info.external_attr & 0x400, 'Tipo de entrada impróprio no ZIP de origem.')
    require(not info.flag_bits & 1, 'O ZIP de origem não deve conter entradas criptografadas.')
    return parts


def unique_files(files):
    names = set()
    for name in files:
        key = name.casefold()
        require(key not in names, 'Entrada duplicada no ZIP de origem.')
        names.add(key)
    require(not any('/'.join(name.split('/')[:i]) in names
                    for name in names for i in range(1, len(name.split('/')))),
            'Conflito entre arquivo e pasta no ZIP de origem.')


def postgres_members(archive):
    selected = []
    for info in archive.infolist():
        parts = safe_member(info)
        require(parts[0] == 'pgsql', 'Raiz inesperada no ZIP PostgreSQL.')
        if (len(parts) >= 3 and parts[1] in ('bin', 'lib', 'share')
                or len(parts) == 2 and parts[1] in LICENSES):
            if not info.is_dir():
                selected.append((info, 'Clara/pg/' + '/'.join(parts[1:])))
    names = [info.filename for info, _ in selected]
    unique_files(names)
    require(PG_REQUIRED.issubset(names) and any(name.startswith('pgsql/lib/') for name in names)
            and any(name.startswith('pgsql/share/') for name in names), 'Distribuição PostgreSQL incompleta.')
    return selected


def application_jar(repo):
    target = repo / 'backend' / 'target'
    require(target.is_dir() and target.resolve(strict=True) == target, 'Execute o build no diretório backend/target esperado.')
    jars = list(target.glob('gastos-*.jar'))
    require(len(jars) == 1, 'Esperado exatamente um JAR gastos-*.jar de produção em backend/target.')
    return checked_file(jars[0])


def jdbc_member(archive):
    files = []
    for info in archive.infolist():
        parts = safe_member(info)
        require('review-demo' not in parts and 'gastosdemo' not in parts
                and not any(part.startswith('ReviewDemo') for part in parts), 'JAR contém demonstração sintética.')
        if not info.is_dir():
            files.append(info.filename)
    unique_files(files)
    require('BOOT-INF/classes/br/com/acompanhamento/GastosApplication.class' in files
            and 'META-INF/MANIFEST.MF' in files, 'JAR de produção Spring Boot obrigatório.')
    require('BOOT-INF/classes/br/com/acompanhamento/integration/pluggy/PassportCheckConsole.class' in files,
            'Falta a classe do Verificar-Bancos.cmd. Gere novamente o JAR de produção antes de montar o pacote.')
    manifest = archive.read('META-INF/MANIFEST.MF').decode('utf-8')
    require('Start-Class: br.com.acompanhamento.GastosApplication' in manifest.splitlines()
            and 'Main-Class: org.springframework.boot.loader.launch.JarLauncher' in manifest.splitlines(),
            'Classe de inicialização inesperada no JAR.')
    drivers = [name for name in files if re.fullmatch(r'BOOT-INF/lib/postgresql-[0-9][A-Za-z0-9.-]*\.jar', name)]
    require(len(drivers) == 1, 'Esperado exatamente um driver JDBC PostgreSQL no JAR.')
    return drivers[0]


def tracked_resources(root):
    folder = 'backend/src/main/resources/'
    subprocess.run(['git', 'diff', '--quiet', 'HEAD', '--', 'backend/src/main', 'backend/pom.xml'],
                   cwd=root, check=True, timeout=20, stderr=subprocess.DEVNULL)
    tracked = subprocess.run(['git', 'ls-files', '-z', '--', folder], cwd=root, check=True,
                             timeout=20, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
    paths = [entry.decode('utf-8') for entry in tracked.stdout.split(b'\0') if entry]
    require(paths and all(name.startswith(folder) for name in paths), 'Não foi possível conferir os recursos versionados.')
    return {name[len(folder):]: checked_file(root / name).read_bytes() for name in paths}


def verify_app_files(archive, resources):
    metadata = {'META-INF/MANIFEST.MF', 'META-INF/services/java.nio.file.spi.FileSystemProvider',
                'META-INF/maven/br.com.acompanhamento/gastos/pom.xml',
                'META-INF/maven/br.com.acompanhamento/gastos/pom.properties',
                'BOOT-INF/classpath.idx', 'BOOT-INF/layers.idx'}
    seen = set()
    for entry in archive.infolist():
        name = entry.filename
        if entry.is_dir() or name in metadata:
            continue
        if (name.startswith('org/springframework/boot/loader/') and name.endswith('.class')
                or name.startswith('BOOT-INF/classes/br/com/acompanhamento/') and name.endswith('.class')
                or re.fullmatch(r'BOOT-INF/lib/[^/]+\.jar', name)):
            continue
        key = name.removeprefix('BOOT-INF/classes/')
        require(key != name and key in resources and entry.file_size == len(resources[key])
                and archive.read(entry) == resources[key], 'Recurso inesperado ou alterado no JAR de produção.')
        seen.add(key)
    require(seen == resources.keys(), 'Faltam recursos versionados no JAR de produção.')


def jdk_tools():
    configured = os.environ.get('JAVA_HOME')
    if configured:
        home = Path(configured).resolve(strict=True)
    else:
        javac = shutil.which('javac')
        require(javac is not None, 'JDK 21 obrigatório; configure JAVA_HOME.')
        home = Path(javac).resolve(strict=True).parent.parent
    suffix = '.exe' if os.name == 'nt' else ''
    release = checked_file(home / 'release').read_text(encoding='utf-8')
    require(re.search(r'^JAVA_VERSION="21(?:[.][^"\r\n]*)?"$', release, re.M), 'JDK 21 obrigatório.')
    return tuple(checked_file(home / 'bin' / (tool + suffix)) for tool in ('javac', 'jar'))


def run_tool(command, cwd):
    env = {key: value for key, value in os.environ.items()
           if key.upper() not in {'JAVA_TOOL_OPTIONS', 'JDK_JAVA_OPTIONS', '_JAVA_OPTIONS', 'CLASSPATH'}}
    subprocess.run(command, cwd=cwd, env=env, check=True, timeout=90,
                   stdout=subprocess.PIPE, stderr=subprocess.PIPE)


def bank_rehearsal(root, temporary):
    node = shutil.which('node')
    require(node is not None, 'A montagem do ensaio bancário requer Node.js.')
    folder = root / 'scripts' / 'review' / 'banks'
    builder = checked_file(folder / 'build.cjs')
    for name in ('session.js', 'page.html'):
        checked_file(folder / name)
    target = temporary / 'Testar-Bancos.html'
    env = {key: value for key, value in os.environ.items()
           if key.upper() in {'PATH', 'SYSTEMROOT', 'WINDIR', 'TEMP', 'TMP'}}
    subprocess.run([node, builder, target], cwd=temporary, env=env, check=True, timeout=30,
                   stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    return checked_file(target)


def compile_tools(root, temporary, driver, sources):
    javac, jar = jdk_tools()
    classes = temporary / 'finance-classes'
    classes.mkdir()
    finance = temporary / 'finance-tools.jar'
    flags = ('-encoding', 'UTF-8', '--release', '21', '-Xlint:all', '-Werror', '-proc:none')
    run_tool([javac, *flags, '-d', classes, checked_file(root / 'scripts/backup/FinanceBackup.java')], temporary)
    run_tool([jar, '--create', '--file', finance, '-C', classes, '.'], temporary)
    launchers = temporary / 'launcher-classes'
    launchers.mkdir()
    run_tool([javac, *flags, '-classpath', os.pathsep.join(map(str, (driver, finance))), '-d', launchers,
              *sources], temporary)
    return finance


def copy_member(source, member, output, name):
    with source.open(member) as incoming, output.open(name, 'w') as outgoing:
        shutil.copyfileobj(incoming, outgoing, length=1024 * 1024)


def publish(temporary, output):
    # Windows rename rejects an existing destination; on POSIX a hard link provides that guarantee.
    if os.name == 'nt':
        temporary.rename(output)
    else:
        os.link(temporary, output)
        temporary.unlink()


def build(root, postgres, destination):
    destination = output_path(root, destination)
    postgres = input_path(postgres)
    app = application_jar(root)
    example = checked_file(root / 'scripts' / 'panel' / 'synthetic-statement.xml')
    android = checked_file(root / 'scripts' / 'preview' / 'Abrir-Previa-Android.cmd')
    sources = [checked_file(root / 'scripts' / folder / name) for folder, names in (
        ('local', LOCAL_FILES), ('preview', PREVIEW_FILES), ('android', ANDROID_FILES)) for name in names]
    with postgres.open('rb') as pg_stream, app.open('rb') as app_stream, tempfile.TemporaryDirectory() as work:
        verify_postgres_digest(pg_stream)
        temporary = Path(work)
        with ZipFile(pg_stream) as pg, ZipFile(app_stream) as application:
            pg_files = postgres_members(pg)
            driver_name = jdbc_member(application)
            verify_app_files(application, tracked_resources(root))
            driver = temporary / 'postgresql.jar'
            with application.open(driver_name) as incoming, driver.open('xb') as outgoing:
                shutil.copyfileobj(incoming, outgoing, length=1024 * 1024)
            finance = compile_tools(root, temporary, driver, [source for source in sources if source.suffix == '.java'])
            rehearsal = bank_rehearsal(root, temporary)
            # Stage on the destination filesystem so publication does not overwrite or expose an incomplete archive.
            with tempfile.NamedTemporaryFile(prefix='.clara-', suffix='.zip', dir=destination.parent, delete=False) as staged:
                stage = Path(staged.name)
            try:
                with ZipFile(stage, 'w', compression=ZIP_DEFLATED) as output:
                    for member, name in pg_files:
                        copy_member(pg, member, output, name)
                    for path in (driver, finance, android, rehearsal, *sources):
                        output.write(path, 'Clara/' + path.name)
                    output.write(example, 'Clara/Exemplo-Julho-2026.ofx')
                    output.write(checked_file(root / 'docs' / 'ANDROID_USB.md'), 'Clara/docs/ANDROID_USB.md')
                    output.write(checked_file(root / 'docs' / 'EXEMPLOS_BANCARIOS.md'), 'Clara/docs/EXEMPLOS_BANCARIOS.md')
                    app_stream.seek(0)
                    with output.open('Clara/app.jar', 'w') as outgoing:
                        shutil.copyfileobj(app_stream, outgoing, length=1024 * 1024)
                publish(stage, destination)
            finally:
                stage.unlink(missing_ok=True)
    return destination


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--postgres', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    arguments = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    try:
        result = build(root, arguments.postgres, arguments.output)
    except (OSError, ValueError, subprocess.SubprocessError, RuntimeError, BadZipFile) as error:
        # Do not expose subprocess output or arbitrary input paths.
        sys.exit(str(error) if type(error) is ValueError else 'Falha na montagem local do pacote. Nenhuma saída existente foi substituída.')
    print(f'Pacote criado: {result}')


if __name__ == '__main__':
    main()
