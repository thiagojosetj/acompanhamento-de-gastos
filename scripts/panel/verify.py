"""Run the panel checks on an isolated PostgreSQL instance and a packaged app."""

import json
import os
from pathlib import Path
import queue
import re
import secrets
import subprocess
import sys
import tempfile
import threading
import time

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
SYSTEM = {
    "PATH", "SYSTEMROOT", "WINDIR", "PATHEXT", "COMSPEC", "JAVA_HOME",
    "TEMP", "TMP", "TMPDIR", "HOME", "USERPROFILE", "LOCALAPPDATA", "APPDATA",
    "HOMEDRIVE", "HOMEPATH", "PROGRAMFILES", "PROGRAMFILES(X86)", "PROGRAMDATA",
    "LANG", "LC_ALL", "NODE_PATH", "PLAYWRIGHT_BROWSERS_PATH",
}


def docker(*args, **options):
    result = subprocess.run(
        ["docker", *args], check=True, timeout=90, capture_output=True,
        encoding="utf-8", errors="replace", **options,
    )
    return result.stdout.strip()


def database_port(client, container):
    mapping = client("port", container, "5432/tcp")
    match = re.fullmatch(r"127\.0\.0\.1:(\d+)", mapping)
    if not match:
        raise RuntimeError("O banco de teste não está restrito ao endereço local.")
    for _ in range(60):
        try:
            client("exec", container, "pg_isready", "-q", "-h", "127.0.0.1", "-U", "qa", "-d", "qa_ui")
            return match[1]
        except subprocess.CalledProcessError:
            time.sleep(0.5)
    raise RuntimeError("O banco de teste não ficou pronto.")


def application_port(app):
    # Drain both streams without retaining application logs or test credentials.
    port = queue.Queue(maxsize=1)

    def drain():
        for line in app.stdout:
            match = re.search(r"Tomcat started on port (\d+)", line)
            if match and port.empty():
                port.put_nowait(int(match[1]))

    reader = threading.Thread(target=drain, daemon=True)
    reader.start()
    deadline = time.monotonic() + 120
    while app.poll() is None and time.monotonic() < deadline:
        try:
            return port.get(timeout=0.5)
        except queue.Empty:
            pass
    raise RuntimeError("A aplicação de teste não ficou pronta.")


def exercise(jar, client, container, db_password, system, directory):
    port = database_port(client, container)
    password = secrets.token_urlsafe(32)
    app_env = dict(
        system, DB_USERNAME="qa", DB_PASSWORD=db_password,
        DB_URL=f"jdbc:postgresql://127.0.0.1:{port}/qa_ui",
        APP_USERNAME="qa-ui", APP_PASSWORD=password,
        SPRING_PROFILES_ACTIVE="sandbox-demo", CLARA_SANDBOX_ENABLED="true", CLARA_SANDBOX_OWNER="qa-ui",
    )
    with subprocess.Popen(
        ["java", "-Xmx384m", "-jar", str(jar), "--server.port=0", "--server.address=127.0.0.1"],
        cwd=directory, env=app_env, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT, encoding="utf-8", errors="replace",
    ) as app:
        try:
            web_port = application_port(app)
            client("exec", "-i", container, "psql", "-Xq", "-v", "ON_ERROR_STOP=1", "-U", "qa", "-d", "qa_ui",
                   input=(HERE / "seed.sql").read_text(encoding="utf-8"))
            if app.poll() is not None:
                raise RuntimeError("A aplicação encerrou antes do ensaio.")
            subprocess.run(
                ["node", str(HERE / "panel.cjs")], cwd=directory, env=system, check=True, timeout=210,
                input=json.dumps({"port": web_port, "password": password}).encode("utf-8"),
            )
        finally:
            if app.poll() is None:
                app.terminate()
                try:
                    app.wait(timeout=15)
                except subprocess.TimeoutExpired:
                    app.kill()
                    app.wait(timeout=10)


def main():
    if len(sys.argv) != 1:
        raise RuntimeError("O ensaio não aceita parâmetros.")
    jars = list((ROOT / "backend" / "target").glob("gastos-*.jar"))
    if len(jars) != 1 or not jars[0].is_file():
        raise RuntimeError("Execute o portão local para gerar um único JAR de produção.")
    system = {k: v for k, v in os.environ.items() if k.upper() in SYSTEM}
    try:
        subprocess.run(["node", "-e", "require('playwright').chromium"], cwd=HERE,
                       env=system, check=True, timeout=20, capture_output=True)
    except (OSError, subprocess.SubprocessError) as error:
        raise RuntimeError("Verifique a instalação do Node.js e do Playwright.") from error
    endpoint = docker("context", "inspect", "--format", '{{(index .Endpoints "docker").Host}}')
    if not all(uri.startswith(("unix:///", "npipe:////./pipe/")) for uri in (endpoint, os.getenv("DOCKER_HOST") or endpoint)):
        raise RuntimeError("O ensaio requer o Docker local.")
    docker_env = {k: v for k, v in os.environ.items() if k.upper() not in ("DOCKER_HOST", "DOCKER_CONTEXT")}

    def client(*args, **options):
        options.setdefault("env", docker_env)
        return docker("--host", endpoint, *args, **options)

    tag = secrets.token_hex(12)
    label = "codex.gastos.panel=" + tag
    db_password = secrets.token_urlsafe(32)
    run_env = dict(docker_env, POSTGRES_USER="qa", POSTGRES_DB="qa_ui", POSTGRES_PASSWORD=db_password)
    with tempfile.TemporaryDirectory(prefix="gastos-panel-") as directory:
        container = None
        try:
            container = client("run", "--pull=never", "-d", "--name", "codex-gastos-panel-" + tag,
                               "--label", label, "-e", "POSTGRES_USER", "-e", "POSTGRES_DB",
                               "-e", "POSTGRES_PASSWORD", "-p", "127.0.0.1::5432",
                               "postgres:17-alpine", env=run_env)
            if not re.fullmatch("[a-f0-9]{64}", container):
                raise RuntimeError("Não foi possível identificar o banco de teste.")
            exercise(jars[0], client, container, db_password, system, directory)
        finally:
            query = ("ps", "-aq", "--no-trunc", "--filter", "label=" + label)
            remaining = client(*query)
            if remaining:
                if not re.fullmatch("[a-f0-9]{64}", remaining) or (container and remaining != container):
                    raise RuntimeError("O identificador do contêiner de teste mudou.")
                client("rm", "-fv", remaining)
            if client(*query):
                raise RuntimeError("O contêiner do ensaio ainda existe.")
            print("Verificada a remoção do banco de teste.")


if __name__ == "__main__":
    try:
        main()
    except (OSError, subprocess.SubprocessError, RuntimeError) as error:
        # Do not display raw process output, environment or command lines.
        message = str(error) if isinstance(error, RuntimeError) else type(error).__name__
        sys.exit("Falha no ensaio local. " + message)
