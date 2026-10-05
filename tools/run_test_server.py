"""Run the isolated acceptance server; append console commands to test-server/commands.txt."""
from pathlib import Path
import os
import shutil
import subprocess
import time

root = Path(__file__).resolve().parents[1] / "test-server"
commands = root / "commands.txt"
java_home = os.environ.get("JAVA_HOME")
java = str(Path(java_home) / "bin" / ("java.exe" if os.name == "nt" else "java")) if java_home else shutil.which("java")
if not java:
    raise SystemExit("Java 25 is required; set JAVA_HOME.")
commands.write_text("")
with (root / "controller.log").open("w", encoding="utf-8") as log:
    process = subprocess.Popen(
        [java, "-Dterminal.jline=false", "-Dterminal.ansi=false", "-Xms512m", "-Xmx1536m",
         "-jar", "paper-26.2-129.jar", "nogui"],
        cwd=root, stdin=subprocess.PIPE, stdout=log, stderr=subprocess.STDOUT,
    )
    print(f"Isolated server PID {process.pid}", flush=True)
    position = 0
    try:
        while process.poll() is None:
            content = commands.read_text(encoding="utf-8")
            if len(content) > position:
                pending = content[position:]
                position = len(content)
                process.stdin.write(pending.encode())
                process.stdin.flush()
            time.sleep(.2)
    finally:
        if process.poll() is None:
            process.stdin.write(b"stop\n")
            process.stdin.flush()
            process.wait(timeout=60)
    print(f"Server stopped: {process.returncode}", flush=True)
