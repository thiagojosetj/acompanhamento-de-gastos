"""Run the pure USB tests against a fake bridge, never platform-tools."""
from pathlib import Path
import subprocess
import tempfile

here = Path(__file__).resolve().parent
with tempfile.TemporaryDirectory() as tmp:
    subprocess.run(["javac", "--release", "21", "-encoding", "UTF-8", "-Xlint:all", "-Werror", "-proc:none",
                    "-d", tmp, str(here / "ClaraAndroid.java"), str(here / "ClaraAndroidTest.java")],
                   check=True, timeout=90)
    subprocess.run(["java", "-cp", tmp, "ClaraAndroidTest"], check=True, timeout=30)
