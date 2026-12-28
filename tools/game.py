"""A scan session owns all temporary game resources and references original bundles."""
from collections import OrderedDict
from threading import RLock
import secrets, re
from catalog import scan,CACHE_DIR
from paths import LOCALE
from import_scene import convert, thumbnail, digest
from decode import objects,script
from library import entry,summarize
from media import encode, scene_data
from shared import SharedAssets,asset_paths,indexes

def script_alias(i,p):
    t=next(t for t in objects(p) if t.type.name=='TextAsset')
    s=script(t.read().m_Script,i)
    return entry(i,dict(scripts=[s],live2d={}),False,True)['alias']

class Session:
    def __init__(self,game,scratch,local,translations,progress):
        self.id=secrets.token_hex(10)
        self.game=game
        self.root=scratch/self.id
        self.lock=RLock()
        self.translations=translations
        self.groups,self.covers,bundles=scan(game,progress)
        self.shared=SharedAssets(game/CACHE_DIR,bundles,self.root)
        self.thumbs=OrderedDict()
        self.prepared=OrderedDict()
        self.files={}
        self.indexes=indexes({})
        self.rows={}
        missing={}
        aliases={}
        progress('整理角色、章节与缺件信息…')
        for count,(i,g) in enumerate(self.groups.items()):
            if count%60==0:progress(f'整理剧情 {count}/{len(self.groups)}')
            actor=i[:6]
            text=next(p for n,p in g.items() if '.txt_' in n)
            live=any('_l2d_' in n for n in g)
            if not text:missing[i]='缺少脚本'
            elif live and not all(any(f'l2d_{i}.{kind}_' in n and p for n,p in g.items()) for kind in ('prefab','asset')):
                missing[i]='缺少模型或预制体'
            elif any(not p for n,p in g.items() if '.acb_' in n or '.fade.asset_' in n):
                missing[i]='缺少音频或动作包'
            aliases[actor]=local.get('characterNames',{}).get(actor,{}).get('speakerJa') or aliases.get(actor,'')
            if not aliases[actor] and text and (live or i.endswith('3')):
                try:aliases[actor]=script_alias(i,text)
                except Exception:pass
            cover='media/'+i[:-1]+'2/thumb.png' if self.covers.get(i[:-1]) else ''
            self.rows[i]=dict(id=i,path=i+'/story.json',live=live,pc=True,thumb=cover,
                voices=int(any('.acb_' in n and p for n,p in g.items())),
                cn=(LOCALE/(i+'.json')).exists(),new=i not in local['records'],
                missing=missing.get(i,''),alias='',name='')
        for i,row in self.rows.items():
            row.update(alias=aliases[i[:6]],name=aliases[i[:6]])
        self.lib=dict(session=self.id,stories=list(self.rows.values()),missing=missing,failed={})
        translations.names(self.lib,local)
        summarize(self.lib)

    def check(self,i):
        if i not in self.rows:raise ValueError('剧情不属于本次扫描')
        if self.rows[i]['missing']:raise ValueError(self.rows[i]['missing'])

    def cover(self,i):
        with self.lock:
            chapter=i[:-1]
            if chapter not in self.thumbs:
                self.thumbs[chapter]=thumbnail(self.covers[chapter])
                if len(self.thumbs)>48:self.thumbs.popitem(last=False)
            return self.thumbs[chapter]

    def prepare(self,i):
        with self.lock:
            self.check(i)
            if i not in self.prepared:
                source={}
                def reference(p):
                    h=digest(p)
                    source[h]=p
                    return h
                record,_=convert(i,{n:p for n,p in self.groups[i].items() if 'story_s_hmr_' not in n},reference)
                for key in sorted(self.shared.ensure(record['story'])):
                    self.shared.prepare(key)
                self.files={name.casefold():p for name,p in asset_paths(self.root,self.shared.ready).items()}
                self.indexes=indexes(self.shared.ready)
                self.prepared[i]=(record,source)
                if len(self.prepared)>8:self.prepared.popitem(last=False)
            self.prepared.move_to_end(i)
            record,_=self.prepared[i]
            old=self.translations.tables
            row=self.translations.annotate(self.rows[i],record['story'])
            if self.translations.tables is not old:
                self.translations.names(self.lib,self.lib)
            return dict(row=row,emotions=[k for k,v in self.shared.ready.items()
                                           if next(iter(v['files'])).startswith('emotion/')])

    def get(self,key):
        if key.startswith('data/'):
            name=key[5:]
            if name in self.indexes:return encode(self.indexes[name])
            return self.files[name.casefold()].read_bytes()
        i,_,name=key.partition('/')
        if name=='thumb.png' and re.fullmatch(r'\d{11}',i):
            return self.cover(i)
        record,source=self.prepared[i]
        return scene_data(record,name,source)
