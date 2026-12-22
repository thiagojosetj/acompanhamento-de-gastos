"""Exercise a manually assembled, disposable Windows preview using synthetic data only."""
import http.cookiejar
import json
import os
from pathlib import Path
import queue
import re
import socket
import subprocess
import sys
import tempfile
import threading
import time
import urllib.parse
import urllib.request
from urllib.error import HTTPError


def require(condition, stage):
    if not condition:
        raise RuntimeError(stage)


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, request, fp, code, message, headers, newurl):
        return None


def exercise(base, config):
    browser = urllib.request.build_opener(
        urllib.request.ProxyHandler({}), NoRedirect(),
        urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()),
    )

    def get(path):
        with browser.open(base + path, timeout=20) as response:
            require(response.status == 200, "GET")
            return response.read()

    def assert_private():
        try:
            get("api/transactions?month=2026-06")
        except HTTPError as error:
            require(error.code == 401, "API privada")
        else:
            raise RuntimeError("API privada")

    def post(path, values):
        csrf = json.loads(get("api/csrf"))
        request = urllib.request.Request(
            base + path, data=urllib.parse.urlencode(values).encode("utf-8"),
            headers={csrf["headerName"]: csrf["token"]},
        )
        with browser.open(request, timeout=30) as response:
            require(response.status == 204, "Resposta de sessao")

    require(b'id="login-form"' in get(""), "HTML")
    assert_private()
    post("login", {"username": config["Usuario"], "password": config["Senha"]})
    require(json.loads(get("api/transactions?month=2026-06"))["transactions"] == [], "Diario vazio")
    post("logout", {})
    assert_private()
    print("HTML, login, diario vazio, logout e API privada conferidos.", flush=True)


def run(folder, android=False):
    require(os.name == "nt", "Windows")
    folder = folder.resolve(strict=True)
    required = ("Abrir-Clara.cmd", "Abrir-Bancos.cmd", "ClaraPreview.java", "app.jar", "pg/bin/initdb.exe", "pg/bin/postgres.exe", "pg/bin/pg_ctl.exe",
                "Exemplo-BTG-Agosto-2026.csv", "Exemplo-Rico-Agosto-2026.csv", "Exemplo-XP-Agosto-2026.csv",
                "docs/EXEMPLOS_BANCARIOS.md")
    require(all((folder / name).is_file() for name in required), "Pacote de teste incompleto")
    temporary = Path(tempfile.mkdtemp(prefix="clara-verificacao-")).resolve()
    env = dict(os.environ, TEMP=str(temporary), TMP=str(temporary))
    cmd = Path(os.environ["SystemRoot"]) / "System32" / "cmd.exe"
    process = None
    base = None
    cleanup = False
    try:
        process = subprocess.Popen(
            [str(cmd), "/d", "/c", "Abrir-Previa-Android.cmd" if android else "Abrir-Clara.cmd --no-browser"],
            cwd=folder, env=env,
            stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
            creationflags=subprocess.CREATE_NO_WINDOW,
        )
        events = queue.Queue()

        def read():
            for raw in process.stdout:
                line = raw.decode("utf-8", "replace").strip()
                if android and line.startswith(".\\adb.exe -d reverse --no-rebind "):
                    events.put(("USB", line))
                item = re.fullmatch(r"(Endereco|Usuario|Senha)\s*:\s*(.+)", line)
                if item:
                    events.put((item[1], item[2]))
            events.put(None)

        threading.Thread(target=read, daemon=True).start()
        deadline = time.monotonic() + 260
        config = {}
        while len(config) < (4 if android else 3):
            item = events.get(timeout=max(0.1, deadline - time.monotonic()))
            require(item is not None, "Inicializacao")
            config[item[0]] = item[1]
            require(time.monotonic() < deadline, "Tempo de inicializacao")
        base = config["Endereco"]
        match = re.fullmatch(r"http://127\.0\.0\.1:(\d+)/", base)
        require(match is not None and 0 < int(match[1]) < 65536, "Endereco local")
        if android:
            require(config["USB"] == ".\\adb.exe -d reverse --no-rebind tcp:18181 tcp:" + match[1], "Porta USB")
            require((folder / "Exemplo-Julho-2026.ofx").is_file(), "Exemplo OFX")
        exercise(base, config)
    finally:
        if process is not None:
            try:
                if process.poll() is None:
                    process.stdin.write(b"\r\n")
                    process.stdin.flush()
                result = process.wait(timeout=85)
            except (OSError, subprocess.TimeoutExpired):
                result = None
                if process.poll() is None:
                    # Only the process tree launched by this test is targeted.
                    try:
                        subprocess.run([str(cmd.parent / "taskkill.exe"), "/PID", str(process.pid), "/T", "/F"],
                                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=20, check=False)
                        process.wait(timeout=20)
                    except (OSError, subprocess.TimeoutExpired):
                        pass
            process.stdin.close()
            process.stdout.close()
        else:
            result = None
        cleanup = result == 0 and not any(temporary.iterdir())
        if cleanup:
            temporary.rmdir()
        else:
            print("Encerramento ou limpeza nao confirmados. A pasta temporaria foi preservada.", flush=True)
        require(cleanup, "Limpeza")

    if base:
        port = urllib.parse.urlsplit(base).port
        with socket.socket() as probe:
            probe.settimeout(2)
            require(probe.connect_ex(("127.0.0.1", port)) != 0, "Porta encerrada")
    print("Previa encerrada, porta fechada e diretorio temporario removido.", flush=True)


if __name__ == "__main__":
    if len(sys.argv) != 2 and not (len(sys.argv) == 3 and sys.argv[2] == "--android-usb"):
        sys.exit("Uso: python verify-preview.py <pasta-do-pacote-de-teste> [--android-usb]")
    try:
        run(Path(sys.argv[1]), len(sys.argv) == 3)
    except (OSError, RuntimeError, ValueError, KeyError, queue.Empty, subprocess.SubprocessError):
        # Never display response bodies, captured output or disposable credentials.
        sys.exit("Falha no ensaio sintetico da previa.")
