from pathlib import Path
import os,subprocess,threading,shutil
from catalog import D, CAT, CONFIG, locate, write, read, R
guard=threading.Lock()
status=dict(phase='idle',message='')
def installed():
 try:return read(D/'library.json').get('version')==2
 except (OSError,ValueError,AttributeError):return False
def info():
 cache=locate()
 with guard:
  return dict(status,game=str(cache.parents[1]) if cache else '',catalog=any(CAT.glob('*.bin')),free=round(shutil.disk_usage(D).free/2**30,1),installed=installed())
def browse():
 code="""Add-Type -AssemblyName System.Windows.Forms
$f=New-Object System.Windows.Forms.FolderBrowserDialog
$f.ShowNewFolderButton=$false
$f.Description='Select dotabyss_x_cl'
if ($f.ShowDialog() -eq 'OK'){[Console]::OutputEncoding=[Text.Encoding]::UTF8;[Console]::Write($f.SelectedPath)}"""
 exe=Path(os.environ['SystemRoot'])/'System32/WindowsPowerShell/v1.0/powershell.exe'
 r=subprocess.run([exe,'-NoProfile','-STA','-Command',code],capture_output=True,creationflags=subprocess.CREATE_NO_WINDOW,check=True)
 return dict(game=r.stdout.decode('utf-8-sig').strip())
def start(value):
 path=str(value or '').strip().strip('"')
 if not path or not Path(path).drive or not Path(path).is_absolute() or path.startswith(('\\\\','//')):
  return dict(error='请选择本机游戏安装目录')
 game=Path(path)
 if not (game/'ドットアビスX_Data/Caches').is_dir():return dict(error='未找到游戏缓存，请选择 dotabyss_x_cl 文件夹并先完成批量下载')
 if not any(CAT.glob('*.bin')):return dict(error='未找到资源目录，请在当前用户下运行游戏')
 with guard:
  if status['phase']=='running':return dict(error='已有任务运行中')
  status.update(phase='running',message='检查本地缓存…')
 threading.Thread(target=run,args=(game,),daemon=False).start()
 return dict(ok=True)
def run(game):
 try:
  env=dict(os.environ,DOTABYSS_GAME=str(game))
  with (R/'update.log').open('w',encoding='utf8') as log:
   with subprocess.Popen([D/'tools/runtime/python.exe','-B','-X','utf8','-u',D/'tools/library.py'],env=env,cwd=D,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,encoding='utf8',errors='replace',creationflags=subprocess.CREATE_NO_WINDOW) as proc:
    last=''
    for line in proc.stdout:
     log.write(line);log.flush()
     if line.strip():
      last=line.strip()
      with guard:status.update(message=last)
    if proc.wait():raise RuntimeError(last or '初始化失败，请查看 reports/update.log')
  write(CONFIG,dict(game=str(game)))
  with guard:status.update(phase='done',message=last)
 except Exception as exc:
  with guard:status.update(phase='error',message=str(exc))