"""Remove only imported scenes. Commit the smaller index before reclaiming files."""
import re
import shutil
from paths import PLAYER, OFFLINE, RECORDS, ASSETS, STORE, INDEX, VERSIONS, LOCALE, read, write
from shared import requirements, asset_paths, indexes, catalog_assets, describe
from library import load, summarize

DATA = OFFLINE/'data'
ID = re.compile(r'[0-9]{11}')
HASH = re.compile('[0-9a-f]{64}')

def selection(ids, records):
    if not isinstance(ids,list) or not ids or any(
            not isinstance(i,str) or not ID.fullmatch(i) or i not in records for i in ids):
        raise ValueError('请选择从游戏保存的离线剧情。资源包不支持删除。')
    return set(ids)

def check_folder(folder):
    if folder.is_symlink() or folder.is_junction():
        raise ValueError('为防止误删，不能清理链接目录 '+folder.name)

def managed_files(folder):
    """Walk closed, application-owned namespaces without following links."""
    check_folder(folder)
    for p in folder.iterdir():
        check_folder(p)
        if p.is_dir():
            yield from managed_files(p)
        elif p.is_file():
            yield p

def trim_empty(path, root):
    while path != root and path.is_relative_to(root):
        try:path.rmdir()
        except OSError:break
        path=path.parent

def data_file(name):
    return re.fullmatch(
        r'(?:versions/[a-f0-9]{64}/)?(?:'
        r'audio/(?:BGM/bgm[0-9]+\.ogg|se/se[0-9]+\.wav)|'
        r'backgrounds/novel/abg[0-9]+[a-z]?\.png|'
        r'chara/[0-9]{7,9}[gx]?/(?:meta\.json|Body\.png|faces/\w+\.png)|'
        r'emotion/charastand/parts/[a-z]+/(?:meta\.json|[0-9]+\.png))',name,re.I)

def deletion_plan(lib, ids, progress):
    records=lib['records']
    remove=selection(ids,records)
    keep={i:r for i,r in records.items() if i not in remove}
    rows=[r for r in lib['stories'] if r['id'] in keep]
    if {r['id'] for r in rows}!=keep.keys():
        raise ValueError('离线索引不完整，已停止删除')
    needed=set()
    hashes=set()
    for n,row in enumerate(rows):
        if n%50==0:progress(f'检查保留剧情的依赖 {n}/{len(rows)}')
        i=row['id']
        if not ID.fullmatch(i) or not HASH.fullmatch(keep[i]):
            raise ValueError('离线索引异常')
        folder=RECORDS/i/keep[i]
        rec=read(folder/'manifest.json')
        hashes.add(rec['scriptBundle'])
        hashes.update(ref[0] for ref in rec['files'].values())
        needed.update(requirements(rec['story']))
        # v2 chapters may share the middle segment's cover.
        if row.get('thumb'):
            owner=row['thumb'].split('/')[1]
            if owner in remove:
                rev=records[owner]
                if not HASH.fullmatch(rev):raise ValueError('封面路径异常')
                src=RECORDS/owner/rev/'thumb.png'
                if src.is_file():
                    shutil.copyfile(src,folder/'thumb.png')
                    row['thumb']='media/'+i+'/thumb.png'
                else:row['thumb']=''
    shared={k:v for k,v in lib.get('shared',{}).items() if k in needed}
    if needed-shared.keys():
        legacy=read(VERSIONS) if VERSIONS.exists() else {}
        for k,(name,_,rel) in catalog_assets({k:(v,None) for k,v in legacy.items()}).items():
            if k in needed and k not in shared:
                shared[k]=describe(DATA,rel,name)
        if needed-shared.keys():
            raise ValueError('保留剧情的公共素材记录不完整，已停止删除')
    keep_files=set(asset_paths(DATA,shared).values())
    obsolete=[]
    for p in managed_files(ASSETS):
        if p.suffix=='.bundle' and HASH.fullmatch(p.stem) and p.stem not in hashes:
            obsolete.append((p,ASSETS))
    for p in managed_files(RECORDS):
        parts=p.relative_to(RECORDS).parts
        if len(parts)!=3:continue
        i,rev,name=parts
        if ID.fullmatch(i) and HASH.fullmatch(rev) and i in remove and name in ('manifest.json','thumb.png'):
            obsolete.append((p,RECORDS))
    old_indexes=set(indexes({}))
    for p in managed_files(DATA):
        name=p.relative_to(DATA).as_posix()
        if p not in keep_files and (data_file(name) or name in old_indexes):
            obsolete.append((p,DATA))
    for i in remove:
        p=LOCALE/(i+'.json')
        if p.is_file():
            check_folder(p)
            obsolete.append((p,LOCALE))
    actors={i[:6] for i in keep}
    lib.update(records=keep,stories=rows,shared=shared,
               characterNames={k:v for k,v in lib.get('characterNames',{}).items() if k in actors})
    for key in ('missing','failed'):
        lib[key]={i:v for i,v in lib.get(key,{}).items() if i not in remove}
    return summarize(lib),obsolete

def remove_scenes(ids,progress,commit):
    for folder in (PLAYER,OFFLINE,STORE,LOCALE):
        check_folder(folder)
    progress('检查离线资源和共享文件…')
    lib,obsolete=deletion_plan(load(),ids,progress)
    progress('准备提交删除…')
    commit('正在清理离线文件…')
    write(INDEX,lib)
    errors={}
    try:write(VERSIONS,{k:v['bundle'] for k,v in lib['shared'].items()})
    except OSError as exc:errors[VERSIONS.name]=str(exc)
    for n,(p,root) in enumerate(obsolete):
        if n%500==0:commit(f'清理离线文件 {n}/{len(obsolete)}')
        try:
            p.unlink(missing_ok=True)
            trim_empty(p.parent,root)
        except OSError as exc:
            errors[p.relative_to(PLAYER).as_posix()]=str(exc)
    return errors
