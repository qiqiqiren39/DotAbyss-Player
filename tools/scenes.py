from import_scene import *
from catalog import R,write,read,scan
from concurrent.futures import ProcessPoolExecutor,as_completed

def install(i,g):
 rev=hashlib.sha256(('v2\n'+'\n'.join(sorted(g))).encode()).hexdigest()
 folder=RECORDS/i/rev
 path=folder/'manifest.json'
 if path.exists():
  try:
   if intact(read(path)):return rev,False
  except (OSError,KeyError,IndexError,AttributeError,ValueError,TypeError):pass
 record,thumb=convert(i,g)
 folder.mkdir(exist_ok=True,parents=True)
 if thumb:
  tmp=folder/'thumb.tmp'
  tmp.write_bytes(thumb);tmp.replace(folder/'thumb.png')
 write(path,record)
 return rev,True

def extract(groups,progress=print):
 for p in (ASSETS,RECORDS,D/'staging'):p.mkdir(parents=True,exist_ok=True)
 failed={};updated=[];ready={}
 with ProcessPoolExecutor(max_workers=min(6,max(1,(os.cpu_count() or 2)//2))) as pool:
  jobs={pool.submit(install,i,g):i for i,g in sorted(groups.items()) if any('.txt_' in n for n in g)}
  for n,job in enumerate(as_completed(jobs),1):
   i=jobs[job]
   try:
    rev,changed=job.result()
    ready[i]=rev
    if changed:updated.append(i)
   except Exception as e:failed[i]=str(e)
   if n%20==0 or n==len(jobs):progress(f'剧情 {n}/{len(jobs)}，更新 {len(updated)}，未完成 {len(failed)}')
 write(R/'extraction.json',dict(updated=updated,failed=failed))
 return ready,updated,failed

if __name__=='__main__':extract(scan()[0])
