from import_scene import *
from concurrent.futures import ProcessPoolExecutor, as_completed
import hashlib,os
A=D/'data_r18_all'
PC=A/'pc'
def fingerprint(g):
 return hashlib.sha256('\n'.join(sorted(g)).encode()).hexdigest()
def intact(out):
 try:
  t=read(out/'story.json')
  live=t['live2d']
  paths=[c['path'] for c in t['audio']['cues'].values()]
  if live.get('model3'):
   refs=read(out/live['model3'])['FileReferences']
   paths.extend([refs['Moc'],*refs['Textures'],*(m['path'] for m in live['motions'])])
  return bool(t['scripts'][0]['messages']) and all((out/p).stat().st_size for p in paths)
 except (OSError,KeyError,IndexError,TypeError,ValueError):return False

def install(i,g):
 out=PC/i
 rev=fingerprint(g)
 temp=D/'staging'/i
 backup=D/'staging'/(i+'.previous')
 if backup.exists() and not out.exists():backup.rename(out)
 if (out/'story.json').exists() and (out/'version').exists() and (out/'version').read_text()==rev and intact(out):return False
 if any(not p for p in g.values()):raise ValueError('缓存未齐')
 if backup.exists():raise ValueError('存在待核对备份')
 # A revision can reuse filenames for new content. Do not mix staged outputs.
 marker=temp/'revision'
 if temp.exists() and (not marker.exists() or marker.read_text()!=rev):
  if not temp.resolve().is_relative_to((D/'staging').resolve()):raise ValueError('临时路径异常')
  shutil.rmtree(temp)
 temp.mkdir(exist_ok=True)
 marker.write_text(rev)
 report=convert(i,g)
 if not report['ready'] or not intact(temp):raise ValueError('转换不完整，详见 '+i+'.json')
 (temp/'version').write_text(rev)
 if out.exists():
  try:old=read(out/'story.json')
  except (OSError,ValueError):old={}
  if old.get('localLines'):
   from library import entry
   entry(i,temp,'',validate_only=True)
  out.rename(backup)
 try:temp.rename(out)
 except:
  if backup.exists():backup.rename(out)
  raise
 if backup.exists():shutil.rmtree(backup)
 return True

def extract(groups,progress=print):
 PC.mkdir(parents=True,exist_ok=True)
 (D/'staging').mkdir(exist_ok=True)
 failed={};updated=[]
 with ProcessPoolExecutor(max_workers=min(6,max(1,(os.cpu_count() or 2)//2))) as pool:
  jobs={pool.submit(install,i,g):i for i,g in sorted(groups.items()) if any('.txt_' in n for n in g)}
  for n,job in enumerate(as_completed(jobs),1):
   i=jobs[job]
   try:
    if job.result():updated.append(i)
   except Exception as e:failed[i]=str(e)
   if n%10==0 or n==len(jobs):progress(f'剧情 {n}/{len(jobs)}，更新 {len(updated)}，未完成 {len(failed)}')
 write(R/'extraction.json',dict(updated=updated,failed=failed))
 return updated,failed

if __name__=='__main__':extract(scan()[0])