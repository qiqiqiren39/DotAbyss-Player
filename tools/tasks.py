"""Single writer. Only the atomic index replacement makes a saved segment visible."""
import threading, shutil, traceback, msvcrt
from paths import CONFIG, INDEX, R, VERSIONS, RECORDS, read, write
from library import entry, load, summarize
from catalog import locate
from game import Session
from scenes import install
from offline_delete import selection, remove_scenes
from novels import prefetch
from translations import Translations

class Cancelled(Exception):
    pass

class Tasks:
    def __init__(self,scratch):
        self.scratch=scratch
        self.guard=threading.RLock()
        self.cancel=threading.Event()
        self.session=None
        self.translations=Translations()
        self.status=dict(phase='idle',message='')

    def info(self):
        with self.guard:return self.status.copy()

    def progress(self,message,**extra):
        with self.guard:self.status.update(message=message,**extra)
        if self.cancel.is_set():raise Cancelled()

    def current(self,token):
        s=self.session
        if not s or s.id!=token:raise ValueError('扫描已失效，请重新扫描')
        return s

    def start(self,kind,data):
        with self.guard:
            if self.status['phase']=='running':raise ValueError('已有任务运行中')
            if kind=='delete':
                data['ids']=sorted(selection(data.get('ids'),load()['records']))
            if kind=='save':
                s=self.current(data.get('session'))
                ids=data.get('ids')
                if not isinstance(ids,list) or not ids or any(not isinstance(i,str) or i not in s.rows for i in ids):
                    raise ValueError('请从本次扫描结果中选择剧情')
                data['ids']=list(dict.fromkeys(ids))
            self.cancel.clear()
            self.status=dict(phase='running',kind=kind,message='正在准备…',done=0,total=0,success=0,failed={})
            threading.Thread(target=self.run,args=(kind,data),daemon=False).start()
            return self.info()

    def run(self,kind,data):
        try:
            if kind=='scan':
                game=locate(data.get('game'))
                new=Session(game,self.scratch,load(),self.translations,self.progress)
                self.progress('扫描完成')
                write(CONFIG,dict(game=str(game)))
                old=self.session
                self.session=new
                if old:
                    with old.lock:shutil.rmtree(old.root,ignore_errors=True)
                message=f'已扫描 {len(new.rows)} 段剧情，缺件 {len(new.lib["missing"])} 段'
            else:
                with (R/'update.lock').open('a+b') as lock:
                    msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
                    if kind=='save':message=self.save(self.current(data['session']),data['ids'])
                    elif kind=='delete':message=self.delete(data['ids'])
                    else:message=self.sync()
            final=dict(phase='done',message=message)
        except Cancelled:
            final=dict(phase='cancelled',message='已取消，已完成的条目已保留')
        except Exception as exc:
            final=dict(phase='error',message=str(exc) or type(exc).__name__)
            try:(R/'task-error.log').write_text(traceback.format_exc(),'utf8')
            except OSError:pass
        with self.guard:
            self.status.update(final)
            try:write(R/'last-task.json',self.status)
            except OSError:pass

    def delete(self,ids):
        def committing(message):
            with self.guard:self.status.update(message=message,committing=True)
        errors=remove_scenes(ids,self.progress,committing)
        if self.session:
            for i in ids:
                if i in self.session.rows:self.session.rows[i].update(new=True,cn=False,translation=None)
        count=len(ids)
        with self.guard:self.status.update(done=count,total=count,success=count,failed=errors)
        return f'已删除 {count} 段离线剧情'+(f'，{len(errors)} 个文件未清理，请查看明细' if errors else '')

    def save(self,s,ids):
        lib=load()
        legacy=read(VERSIONS) if VERSIONS.exists() else {}
        seen={}
        failed={}
        success=0
        for n,i in enumerate(ids):
            self.progress(f'正在保存 {i}',total=len(ids),done=n)
            try:
                s.check(i)
                rev,_=install(i,s.groups[i])
                folder=RECORDS/i/rev
                story=read(folder/'manifest.json')['story']
                assets={}
                for key in sorted(s.shared.ensure(story)):
                    if key not in seen:
                        with s.lock:
                            seen[key]=s.shared.save(key,lib.get('shared',{}).get(key),legacy)
                    assets[key]=seen[key]
                if s.covers.get(i[:-1]):
                    dest=folder/'thumb.png'
                    cover=s.cover(i)
                    if not dest.exists() or dest.read_bytes()!=cover:
                        tmp=dest.with_suffix('.tmp')
                        tmp.write_bytes(cover)
                        tmp.replace(dest)
                row=entry(i,story,(folder/'thumb.png').exists(),True)
                row['new']=i not in lib['records']
                self.translations.annotate(row,story)
                candidate=dict(lib,records={**lib['records'],i:rev},
                    shared={**lib.get('shared',{}),**assets},
                    stories=[dict(r) for r in lib['stories'] if r['id']!=i]+[row])
                self.translations.names(candidate,lib)
                summarize(candidate)
                write(INDEX,candidate)
                lib=candidate
                s.rows[i].update(cn=row['cn'],translation=row['translation'],new=False)
                success+=1
            except Exception as exc:
                failed[i]=str(exc) or type(exc).__name__
            with self.guard:self.status.update(done=n+1,success=success,failed=failed.copy())
        if success:
            # This compatibility snapshot is derived. The committed index is authoritative.
            try:write(VERSIONS,{**legacy,**{k:v['bundle'] for k,v in lib.get('shared',{}).items()}})
            except OSError:pass
        return f'保存完成，成功 {success} 段，失败 {len(failed)} 段'

    def sync(self):
        self.progress('正在同步中文词库…')
        status=self.translations.refresh()
        if status.get('error'):raise ValueError('同步失败，保留本地译文。'+status['error'])
        lib=load()
        ids=set(lib['records'])
        if self.session:ids.update(self.session.rows)
        versions,errors,_=prefetch(sorted(ids),self.translations.manifest,self.progress)
        for n,row in enumerate(lib['stories']):
            if n%50==0:self.progress(f"核对离线字幕 {n}/{len(lib['stories'])}")
            i=row['id']
            story=read(RECORDS/i/lib['records'][i]/'manifest.json')['story']
            self.translations.annotate(row,story,False)
        self.translations.names(lib,lib)
        write(INDEX,summarize(lib))
        if self.session:
            for i,row in self.session.rows.items():row['cn']=bool(versions.get(i))
            self.translations.names(self.session.lib,lib)
        with self.guard:self.status.update(failed=errors,success=sum(bool(v) for v in versions.values()))
        return f'已有中文 {self.status["success"]} 段，失败 {len(errors)} 段'
