from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import os, json, threading, time, urllib.parse, sys, webbrowser, shutil
import setup_ui
root=Path(__file__).resolve().parents[1]
os.chdir(root)
state=root/'userdata/library.json'
state.parent.mkdir(exist_ok=True)
lock=threading.Lock()
last=time.monotonic()
class Server(ThreadingHTTPServer):
 request_queue_size=128
class Handler(SimpleHTTPRequestHandler):
 extensions_map={'.js':'text/javascript','.ogg':'audio/ogg','.moc3':'application/octet-stream'}
 def log_message(self,*a):pass
 def list_directory(self,path):self.send_error(403)
 def end_headers(self):
  self.send_header('Cross-Origin-Resource-Policy','same-origin')
  self.send_header('Cache-Control','no-cache')
  super().end_headers()
 def allowed(self):
  return self.headers.get('Host')==host and self.headers.get('Sec-Fetch-Site')!='cross-site'
 def reply(self,value):
  body=json.dumps(value,ensure_ascii=False).encode()
  self.send_response(200);self.send_header('Content-Type','application/json; charset=utf-8');self.send_header('Content-Length',str(len(body)));self.end_headers()
  if self.command!='HEAD':self.wfile.write(body)
 def do_POST(self):
  if not self.allowed() or self.path not in ('/api/state','/api/browse','/api/import') or self.headers.get('Origin')!='http://'+host or self.headers.get_content_type()!='application/json':return self.send_error(403)
  n=int(self.headers.get('Content-Length','0'))
  if not 0<n<4194304:return self.send_error(413)
  data=json.loads(self.rfile.read(n))
  if not isinstance(data,dict):return self.send_error(400)
  if self.path=='/api/browse':
   try:return self.reply(setup_ui.browse())
   except Exception:return self.reply(dict(error='请手动输入游戏安装路径'))
  if self.path=='/api/import':return self.reply(setup_ui.start(data.get('game')))
  with lock:
   tmp=state.with_suffix('.tmp')
   tmp.write_text(json.dumps(data,ensure_ascii=False),encoding='utf8')
   if state.exists():shutil.copyfile(state,state.with_suffix('.bak'))
   tmp.replace(state)
  self.send_response(204);self.end_headers()
 def send_head(self):
  global last
  if not self.allowed():return self.send_error(403)
  if self.path=='/__launcher_ping':
   last=time.monotonic();self.send_response(204);self.end_headers();return
  if self.path=='/api/import':
   last=time.monotonic()
   return self.reply(setup_ui.info())
  if self.path=='/api/state':
   with lock: b=state.read_bytes() if state.exists() else b'{}'
   self.send_response(200);self.send_header('Content-Type','application/json');self.send_header('Content-Length',str(len(b)));self.end_headers()
   if self.command=='GET':self.wfile.write(b)
   return
  p=Path(self.translate_path(self.path)).resolve()
  if p==root:
   if not (root/'library.json').exists():
    self.send_response(302);self.send_header('Location','/setup.html');self.end_headers();return
   p=root/'index.html'
  if not p.is_relative_to(root) or p.relative_to(root).parts[0] not in ('setup.html','index.html','library.json','style.css','src','assets','vendor','icons','data','data_r18_all'):return self.send_error(403)
  return super().send_head()
 def do_GET(self):
  try:super().do_GET()
  except (BrokenPipeError,ConnectionResetError,ConnectionAbortedError):pass
with Server(('127.0.0.1',0),Handler) as srv:
 host='127.0.0.1:'+str(srv.server_port)
 url='http://'+host+'/'
 webbrowser.open(url+('setup.html' if '--update' in sys.argv else ''))
 srv.timeout=2
 while setup_ui.status['phase']=='running' or time.monotonic()-last<300:srv.handle_request()
