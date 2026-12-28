from collections import Counter
from paths import INDEX,read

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


def load():
    if not INDEX.exists():
        return dict(version=2,records={},stories=[],stats=stats([]),characters={},characterNames={},
                    speakerNames={},missing={},failed={})
    lib=read(INDEX)
    if lib.get('version')!=2:
        raise ValueError('不支持的离线库版本，请先备份原库')
    return lib

def summarize(lib):
    lib['stories'].sort(key=lambda s:s['id'])
    lib.update(stats=stats(lib['stories']),characters=chapters(s['id'] for s in lib['stories']))
    return lib
