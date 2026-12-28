"""Read the game only on explicit scan. No persisted cache paths or scan index."""
import os
from pathlib import Path
from paths import CONFIG,read
import re
from collections import defaultdict

CAT = Path.home()/'AppData/LocalLow/EXNOA LLC_/ドットアビスX/com.unity.addressables'
CACHE_DIR = 'ドットアビスX_Data/Caches'

def selected():
    try:
        return read(CONFIG).get('game','')
    except (ValueError, OSError, AttributeError):
        return ''

def locate(value=None):
    if value is None:value=os.environ.get('DOTABYSS_GAME') or selected()
    chosen = str(value).strip().strip('"')
    if chosen:
        game = Path(chosen)
        if not game.is_absolute() or not re.fullmatch('[a-zA-Z]:', game.drive):
            raise ValueError('请选择本机游戏安装目录')
        if (game/CACHE_DIR).is_dir():
            return game.resolve()
    else:
        for drive in 'CDEFGHIJKLMNOPQRSTUVWXYZAB':
            for base in ('DMM/Games','DMMGamePlayer/Games','Games'):
                game = Path(drive+':/')/base/'dotabyss_x_cl'
                if (game/CACHE_DIR).is_dir():
                    return game
    raise ValueError('未找到游戏缓存，请选择 dotabyss_x_cl 文件夹并先完成批量下载')

def scan(game, progress=print):
    catalog = max(CAT.glob('*.bin'), key=lambda p:p.stat().st_mtime, default=None)
    if not catalog:
        raise ValueError('请先在当前 Windows 用户下启动游戏并完成批量下载')
    progress('读取游戏资源目录…')
    names = {m[1].decode():m[0].decode() for m in re.finditer(
        rb'[\w.-]+_([a-f0-9]{32})\.bundle', catalog.read_bytes())}
    files = {}
    # Match only directories named by the catalog and avoid opening unrelated caches.
    for parent in os.scandir(game/CACHE_DIR):
        if not parent.is_dir():continue
        for child in os.scandir(parent.path):
            if child.name not in names or not child.is_dir():continue
            p=Path(child.path)/'__data'
            try:
                if p.stat().st_size:files[child.name]=p
            except FileNotFoundError:
                continue
            if len(files)%2000 == 0:
                progress(f'已匹配 {len(files)} 个资源包')
    groups = defaultdict(dict)
    covers = {}
    bundles = {}
    for h,n in names.items():
        p = files.get(h)
        bundles[h] = (n,p)
        match = re.search(r'hmr_(\d{11})(?!\d)',n)
        if match:
            groups[match[1]][n] = p
        thumb = re.search(r'story_s_hmr_(\d{10})\.png_',n)
        if thumb:
            covers[thumb[1]] = p
            groups[thumb[1]+'2'][n] = p
    groups = {i:g for i,g in sorted(groups.items()) if any('.txt_' in n for n in g)}
    if not groups:
        raise ValueError('游戏目录中没有可识别的剧情')
    return groups, covers, bundles
