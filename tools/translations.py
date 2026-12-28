"""Verified snapshots are shared across sources. Network failures are nonfatal."""
from threading import RLock
from paths import LOCALE, read
from character_names import SNAPSHOT, sync, build, validate, digest
from novels import prefetch

class Translations:
    def __init__(self):
        self.lock=RLock()
        self.tables={}
        self.manifest=None
        try:
            snap=read(SNAPSHOT)
            if validate(snap['tables'])==snap['versions']:
                self.tables=snap['tables']
        except (ValueError,TypeError,KeyError,AttributeError,OSError):
            pass

    def refresh(self):
        with self.lock:
            tables,status,self.manifest=sync()
            if tables:self.tables=tables
            return status

    def names(self,lib,previous):
        names,speakers,_=build(lib['stories'],previous.get('characterNames',{}),self.tables,{})
        lib.update(characterNames=names,speakerNames={**previous.get('speakerNames',{}),**speakers})
        for row in lib['stories']:
            row['name']=names[row['id'][:6]]['cn']
            row['title']=row['name']+' · '+row['id']

    def annotate(self,row,story,fetch=True):
        with self.lock:
            i=row['id']
            def local():
                try:
                    saved=read(LOCALE/(i+'.json'))
                    if digest('novels/hmr_'+i,saved['table'])==saved['version']:
                        return saved
                except (ValueError,TypeError,KeyError,AttributeError,OSError):
                    pass
                return {}
            saved=local()
            if not saved and fetch:
                if self.manifest is None:self.refresh()
                prefetch([i],self.manifest or {},lambda x:None)
                saved=local()
            msgs=[m['message'] for m in story['scripts'][0]['messages'] if m['message']]
            count=sum(bool((saved.get('table',{}).get(m) or '').strip()) for m in msgs)
            row.update(translation=saved.get('version'),cn=bool(count),partial=0<count<len(msgs))
            return row
