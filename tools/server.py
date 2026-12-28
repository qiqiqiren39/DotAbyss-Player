from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import os, json, threading, time, urllib.parse, sys, webbrowser, shutil
import setup_ui,re
from media import Media
from paths import D as root, STATE as state, LOCALE, STAGING, initialize, write, read
from tasks import Tasks
from catalog import selected
import tempfile,msvcrt
os.chdir(root)

def cleanup():
 for p in STAGING.glob('session-*'):
  if not p.is_dir() or p.is_symlink() or p.is_junction():continue
  try:
   with (p/'active.lock').open('a+b') as f:
    msvcrt.locking(f.fileno(),msvcrt.LK_NBLCK,1)
   shutil.rmtree(p)
  except OSError:pass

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
  if not self.allowed() or self.headers.get('Origin')!='http://'+host or self.headers.get_content_type()!='application/json':return self.send_error(403)
  try:
   n=int(self.headers.get('Content-Length','0'))
   if not 0<n<4194304:return self.send_error(413)
   data=json.loads(self.rfile.read(n))
   if not isinstance(data,dict):return self.send_error(400)
   route=self.path
   if route=='/api/browse':return self.reply(setup_ui.browse())
   if route in ('/api/scan','/api/save','/api/sync','/api/delete'):return self.reply(tasks.start(route[5:],data))
   if route=='/api/tasks' and data.get('cancel'):
    tasks.cancel.set()
    return self.reply(tasks.info())
   if route=='/api/prepare':
    i=data['id']
    if not re.fullmatch(r'\d{11}',i):raise ValueError('无效剧情编号')
    if data['source']=='game':return self.reply(tasks.current(data.get('session')).prepare(i))
    if data['source']!='offline':raise ValueError('无效来源')
    media.get('media/'+i+'/story.json')
    return self.reply(dict(ok=True,emotions=sorted(media.emotions)))
   if route!='/api/state':return self.send_error(404)
   with lock:
    if state.exists():shutil.copyfile(state,state.with_suffix('.bak'))
    write(state,data)
   self.send_response(204);self.end_headers()
  except Exception as exc:
   self.reply(dict(error=str(exc) or type(exc).__name__))
 def send_media(self,key):
  try:
   if key.startswith('game/'):
    _,token,path=key.split('/',2)
    data=tasks.current(token).get(path)
   elif key.startswith('offline/'):
    path=key[8:]
    data=media.get(path if path.startswith('data/') else 'media/'+path)
   elif key=='library.json':data=media.get(key)
   else:return self.send_error(404)
  except (KeyError,FileNotFoundError,ValueError):
   return self.send_error(404)
  except Exception as exc:
   print('资源读取失败',key,exc,flush=True)
   return self.send_error(500)
  size=len(data)
  start,end=0,size-1
  header=self.headers.get('Range')
  if header:
   match=re.fullmatch(r'bytes=(\d*)-(\d*)',header)
   if not match or not any(match.groups()):return self.send_error(416)
   a,b=match.groups()
   start=int(a) if a else max(0,size-int(b))
   if a and b:end=min(end,int(b))
   if start>end:
    self.send_response(416);self.send_header('Content-Range',f'bytes */{size}');self.end_headers();return
   self.send_response(206)
   self.send_header('Content-Range',f'bytes {start}-{end}/{size}')
  else:self.send_response(200)
  self.send_header('Accept-Ranges','bytes')
  self.send_header('Content-Type',self.guess_type(key))
  self.send_header('Content-Length',str(end-start+1))
  self.end_headers()
  if self.command=='GET':self.wfile.write(memoryview(data)[start:end+1])

 def send_head(self):
  global last
  if not self.allowed():return self.send_error(403)
  if self.path=='/__launcher_ping':
   last=time.monotonic();self.send_response(204);self.end_headers();return
  if self.path=='/api/library':return self.send_media('library.json')
  if self.path=='/api/scan':
   session=tasks.session
   return self.reply(dict(game=selected(),library=session.lib if session else None,task=tasks.info()))
  if self.path=='/api/tasks':return self.reply(tasks.info())
  if self.path=='/api/state':
   with lock:return self.reply(read(state) if state.exists() else {})
  key=urllib.parse.unquote(urllib.parse.urlsplit(self.path).path).lstrip('/')
  if any(x in ('.','..') for x in key.split('/')) or any(x in key for x in ('\\',':','\0')):return self.send_error(403)
  if key.startswith('media/'):return self.send_media(key[6:])
  if re.fullmatch(r'locale/\d{11}\.json',key):
   p=LOCALE/key[7:]
   return self.reply(read(p)) if p.exists() else self.send_error(404)
  if not key:self.path='/index.html'
  p=Path(self.translate_path(self.path)).resolve()
  if not p.is_relative_to(root) or not p.is_file() or p.relative_to(root).parts[0] not in ('setup.html','index.html','style.css','src','vendor','icons'):return self.send_error(403)
  return super().send_head()
 def do_GET(self):
  try:super().do_GET()
  except (BrokenPipeError,ConnectionResetError,ConnectionAbortedError):pass
if __name__=='__main__':
 initialize()
 cleanup()
 media=Media()
 with tempfile.TemporaryDirectory(prefix='session-',dir=STAGING,ignore_cleanup_errors=True) as td, (Path(td)/'active.lock').open('a+b') as active, Server(('127.0.0.1',0),Handler) as srv:
  msvcrt.locking(active.fileno(),msvcrt.LK_NBLCK,1)
  tasks=Tasks(Path(td))
  host='127.0.0.1:'+str(srv.server_port)
  url='http://'+host+'/'
  webbrowser.open(url+('#scan' if '--update' in sys.argv else ''))
  srv.timeout=2
  last=time.monotonic()
  while tasks.info()['phase']=='running' or time.monotonic()-last<60:srv.handle_request()
