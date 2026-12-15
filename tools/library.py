from scenes import *
from collections import Counter
from shared import shared
import msvcrt
def speaker(s):
 return Counter(m['speaker'] for m in s['messages'] if m.get('speaker') and m.get('voice') and '<user>' not in m['speaker'].lower()).most_common(1)
def entry(i,p,thumb,validate_only=False):
 t=read(p/'story.json')
 s=t['scripts'][0]
 if not s['messages']:raise ValueError('缺剧情脚本')
 live=t['live2d'];model=live.get('model3')
 if i.endswith('2') and not model:raise ValueError('缺 Live2D 模型')
 if model:
  refs=read(p/model)['FileReferences']
  for f in [refs['Moc'],*refs['Textures'],*[m['path'] for m in live['motions']]]:
   if not (p/f).is_file():raise ValueError('缺 '+f)
 voices={m['voice'] for m in s['messages'] if m.get('voice')}
 cues=t['audio']['cues']
 bad=[k for k in voices if not (p/cues.get(k,{}).get('path','')).is_file()]
 if bad:raise ValueError('缺语音 '+bad[0])
 if validate_only:return
 name=(speaker(s) or [('',0)])[0][0]
 return dict(id=i,path=(p/'story.json').relative_to(A).as_posix(),name=name,alias=name,cn=False,jpText='',live=bool(model),voices=len(voices),pc=not bool(t.get('localLines')),thumb=thumb,messages=len(s['messages']))

def index(groups,updated,failed,progress=print):
 from character_names import update
 old=read(D/'library.json') if (D/'library.json').is_file() else {}
 previous={s['id'] for s in old.get('stories',[])}
 targets={i for i,g in groups.items() if any('.txt_' in n for n in g)}
 existing={p.name for p in PC.iterdir() if p.is_dir() and re.fullmatch(r'\d{11}',p.name)}
 rows=[];missing={}
 for i in sorted(targets|existing|previous):
  image=PC/(i[:-1]+'2')/'thumb.png'
  try:rows.append(entry(i,PC/i,image.relative_to(D).as_posix() if image.exists() else ''))
  except Exception as exc:missing[i]=failed.get(i,str(exc))
 if not rows:raise ValueError('没有可用剧情，请完成游戏内批量下载后重试。详见 reports/extraction.json')
 current={s['id'] for s in rows}
 added=current-previous
 latest=added or {s['id'] for s in old.get('stories',[]) if s.get('new')}
 for s in rows:s['new']=s['id'] in latest
 info=dict(total=len(rows),live=sum(s['live'] for s in rows),characters=len({s['id'][:6] for s in rows}),pc=sum(s['pc'] for s in rows),noThumb=sum(not s['thumb'] for s in rows))
 library=dict(stories=rows,stats=info,missing=missing,failed=failed)
 progress('核对本地译文与上游版本…')
 update(library,progress)
 for row in rows:
  row['name']=library['characterNames'][row['id'][:6]]['cn']
  row['title']=row['name']+' · '+row['id']
 write(R/'library.json',dict(time=datetime.datetime.now().isoformat(),stats=info,cnPercent=round(100*info['cn']/len(rows),2),updated=sorted(updated),new=sorted(added),retained=sorted(current-targets),missing=missing,failed=failed))
 write(D/'library.json',library)
 progress(f"已收录 {len(rows)} 条剧情，{info['characters']} 位角色，{info['live']} 个 Live2D，未收录 {len(missing)}，更新失败 {len(failed)}")

def main():
 with (R/'update.lock').open('a+b') as lock:
  msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
  print('正在检查游戏目录和下载缓存…',flush=True)
  groups,_=scan()
  ids={i for i,g in groups.items() if any('.txt_' in n for n in g)}
  if not ids:raise ValueError('未发现可识别的剧情目录，请检查游戏版本')
  ready=sum(all(groups[i].values()) for i in ids)
  print(f'缓存齐全 {ready}/{len(ids)}，可用空间 {shutil.disk_usage(D).free/2**30:.1f} GiB')
  if not ready and not (D/'library.json').exists():raise ValueError('请先在游戏内执行批量下载')
  if not (D/'library.json').exists() and shutil.disk_usage(D).free<8*2**30:raise ValueError('首次导入请预留至少 8 GiB 可用空间')
  updated,failed=extract(groups)
  shared({i[:6] for i in ids})
  index(groups,updated,failed)
if __name__=='__main__':main()
