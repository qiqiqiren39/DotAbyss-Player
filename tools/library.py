"""The sole publication point is the atomic replacement of library.json."""
from collections import Counter
import msvcrt,shutil
from catalog import D,R,scan,read,write
from scenes import extract,RECORDS,intact
from shared import shared,dependencies
from character_names import update

def entry(i,t,thumb,pc):
 s=t['scripts'][0]
 names=Counter(m['speaker'] for m in s['messages'] if m.get('speaker') and m.get('voice') and '<user>' not in m['speaker'].lower())
 name=next(iter(dict(names.most_common(1))),'')
 voices={m['voice'] for m in s['messages'] if m.get('voice')}
 return dict(id=i,path=i+'/story.json',name=name,alias=name,cn=False,jpText='',live=bool(t['live2d'].get('model3')),
             voices=len(voices),pc=pc,thumb='media/'+i+'/thumb.png' if thumb else '',messages=len(s['messages']))

def stats(rows):
 return dict(total=len(rows),live=sum(s['live'] for s in rows),characters=len({s['id'][:6] for s in rows}),
             pc=sum(s['pc'] for s in rows),cn=sum(s['cn'] for s in rows),noThumb=sum(not s['thumb'] for s in rows))

def chapters(ids):
 tree={}
 for i in sorted(ids):tree.setdefault(i[:6],{}).setdefault(i[:10],[]).append(i)
 return tree

def publish(groups,ready,updated,failed,progress=print):
 old=read(D/'library.json') if (D/'library.json').exists() else {}
 previous=old.get('records',{})
 for i,rev in previous.items():
  if i in ready:continue
  try:
   if intact(read(RECORDS/i/rev/'manifest.json')):ready[i]=rev
  except (OSError,KeyError,IndexError,AttributeError,ValueError):pass
 if not ready:raise ValueError('没有完整剧情，保留原库。请检查游戏缓存和 reports/extraction.json')
 shared(dependencies(ready),progress)
 latest=(ready.keys()-previous.keys()) or {x['id'] for x in old.get('stories',[]) if x.get('new')}
 rows=[];scripts={}
 for i,rev in sorted(ready.items()):
  folder=RECORDS/i/rev
  t=read(folder/'manifest.json')['story']
  scripts[i]=t['scripts'][0]['messages']
  thumb=i[:-1]+'2'
  row=entry(i,t,False,True)
  if thumb in ready and (RECORDS/thumb/ready[thumb]/'thumb.png').is_file():row['thumb']='media/'+thumb+'/thumb.png'
  row['new']=i in latest
  rows.append(row)
 missing={i:failed.get(i,'缺少脚本') for i in groups if i not in ready}
 lib=dict(version=2,records=ready,stories=rows,stats=stats(rows),missing=missing,failed=failed,characters=chapters(ready))
 progress('核对本地译文与上游版本…')
 update(lib,scripts,progress)
 for row in rows:
  row['name']=lib['characterNames'][row['id'][:6]]['cn']
  row['title']=row['name']+' · '+row['id']
 write(R/'library.json',dict(stats=lib['stats'],updated=updated,missing=missing,failed=failed,retained=sorted(ready.keys()-groups.keys())))
 write(D/'library.json',lib)
 progress(f"已收录 {len(rows)} 条剧情，{lib['stats']['characters']} 位角色，{lib['stats']['live']} 个 Live2D，未收录 {len(missing)}，更新失败 {len(failed)}")

def main():
 with (R/'update.lock').open('a+b') as lock:
  msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
  print('正在检查游戏目录和下载缓存…',flush=True)
  groups,_=scan()
  if not groups:raise ValueError('未发现可识别的剧情目录，保留原库')
  write(R/'characters.json',chapters(groups))
  if not (D/'library.json').exists() and shutil.disk_usage(D).free<8*2**30:raise ValueError('首次导入请预留至少 8 GiB 可用空间')
  publish(groups,*extract(groups))
if __name__=='__main__':main()
