"""Compile the launcher and exercise only pure configuration with invented inputs."""
from pathlib import Path
import subprocess
import tempfile

here = Path(__file__).resolve().parent
with tempfile.TemporaryDirectory() as tmp:
    subprocess.run(["javac", "--release", "21", "-encoding", "UTF-8", "-Xlint:all", "-Werror",
                    "-d", tmp, str(here / "ClaraPreview.java"), str(here / "ClaraSandboxTest.java")],
                   check=True, timeout=90)
    subprocess.run(["java", "-cp", tmp, "ClaraSandboxTest"], check=True, timeout=30)
    local = here.parent / "local"
    subprocess.run(["javac", "--release", "21", "-encoding", "UTF-8", "-Xlint:all", "-Werror",
                    "-d", tmp, str(here.parent / "backup" / "FinanceBackup.java"), str(local / "ClaraLocal.java"),
                    str(local / "ClaraPassportTest.java"), str(local / "ClaraRemoteTest.java")], check=True, timeout=90)
    subprocess.run(["java", "-cp", tmp, "ClaraPassportTest"], check=True, timeout=30)
    subprocess.run(["java", "-cp", tmp, "ClaraRemoteTest"], check=True, timeout=30)
