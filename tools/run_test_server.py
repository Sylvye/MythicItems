"""Local-only test server controller; append console commands to test-server/commands.txt."""
from pathlib import Path
import subprocess,time
root=Path(__file__).resolve().parents[1]/'test-server'
commands=root/'commands.txt';commands.write_text('')
with (root/'controller.log').open('w',encoding='utf-8') as log:
 p=subprocess.Popen(['C:/Program Files/Eclipse Adoptium/jdk-25.0.4.101-hotspot/bin/java.exe','-Dterminal.jline=false','-Dterminal.ansi=false','-Xms512m','-Xmx1536m','-jar','paper-26.2-129.jar','nogui'],cwd=root,stdin=subprocess.PIPE,stdout=log,stderr=subprocess.STDOUT,creationflags=subprocess.CREATE_NO_WINDOW)
 print(f'Isolated server PID {p.pid}',flush=True)
 position=0
 while p.poll() is None:
  content=commands.read_text(encoding='utf-8')
  if len(content)>position:
   pending=content[position:];position=len(content);p.stdin.write(pending.encode());p.stdin.flush()
  time.sleep(.2)
 print(f'Server stopped: {p.returncode}',flush=True)
