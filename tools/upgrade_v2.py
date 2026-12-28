"""Create a portable PlayerData from a v2 installation without reading the game."""
import argparse
from pathlib import Path
import shutil
from paths import read, write
from shared import catalog_assets, describe

def inventory(offline):
    lib=read(offline/'library.json')
    versions=read(offline/'shared-versions.json')
    assets=catalog_assets({k:(v,None) for k,v in versions.items()})
    lib['shared']={k:describe(offline/'data',rel,name) for k,(name,_,rel) in assets.items()}
    missing=versions.keys()-lib['shared'].keys()
    if missing:raise ValueError('无法定位公共资源 '+str(sorted(missing)))
    write(offline/'library.json',lib)
    print(len(lib['records']),'segments,',len(lib['shared']),'shared resources')

def migrate(old,new):
    if old==new or new.is_relative_to(old):raise ValueError('请使用独立的新目录')
    dest=new/'PlayerData'
    pending=new/'PlayerData.upgrading'
    if dest.exists() or pending.exists():
        raise FileExistsError('目标已有数据，未覆盖')
    if read(old/'library.json').get('version')!=2:raise ValueError('需要 v2 资源库')
    offline=pending/'offline'
    offline.mkdir(parents=True)
    for folder in ('data','store'):
        shutil.copytree(old/folder,offline/folder)
    shutil.copy2(old/'library.json',offline)
    shutil.copy2(old/'reports/shared-versions.json',offline)
    shutil.copytree(old/'locale',pending/'locale')
    shutil.copytree(old/'userdata',pending/'userdata',ignore=shutil.ignore_patterns('packs.json'))
    config=old/'userdata/packs.json'
    packs=pending/'packs'
    packs.mkdir()
    if config.exists():
        src=old/read(config)['folder']
        if not src.is_dir():raise FileNotFoundError(src)
        for p in src.glob('*.dapack'):shutil.copy2(p,packs)
    inventory(offline)
    pending.rename(dest)

if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('old',type=Path)
    parser.add_argument('new',type=Path)
    args=parser.parse_args()
    migrate(args.old.resolve(),args.new.resolve())
