"""Read-only audit of a Windows v3 portable library, independent of the game."""
from pathlib import Path
import json
import sys

root = Path.cwd()
if not (root / 'tools/server.py').is_file() or not (root / 'PlayerData').is_dir():
    raise SystemExit('请在已有 PlayerData 的 Windows 便携版根目录运行')
sys.path.insert(0, str(root / 'tools'))

from import_scene import digest, intact
from library import load
from media import Media, manifest
from paths import LOCALE, OFFLINE
from shared import asset_paths, requirements
from character_names import digest as locale_digest


def check():
    lib = load()
    media = Media()
    rows = {row['id']: row for row in lib['stories']}
    if len(rows) != len(lib['stories']) or rows.keys() != lib['records'].keys():
        raise ValueError('剧情列表与离线记录不一致')
    shared = lib.get('shared', {})
    for key, item in shared.items():
        for name, path in asset_paths(OFFLINE / 'data', {key: item}).items():
            if digest(path) != item['files'][name]:
                raise ValueError('公共素材损坏 ' + name)
    for scene, rev in lib['records'].items():
        record = manifest(scene, rev)
        if record['story']['id'] != scene or not intact(record):
            raise ValueError('剧情文件损坏 ' + scene)
        if shared:
            missing = requirements(record['story']) - shared.keys()
            if missing:
                raise ValueError(f'{scene} 缺少公共素材 {sorted(missing)}')
        row = rows[scene]
        if row.get('thumb') and not media.get(row['thumb']):
            raise ValueError('无法读取封面 ' + scene)
        if row.get('translation'):
            saved = json.loads((LOCALE / (scene + '.json')).read_text('utf-8-sig'))
            if locale_digest('novels/hmr_' + scene, saved['table']) != row['translation']:
                raise ValueError('字幕与索引版本不符 ' + scene)
    stats = json.loads(media.get('library.json'))['stats']
    print('离线索引', stats)
    print(f'已核对 {len(rows)} 段游戏剧情、{len(shared)} 项公共素材。挂载剧情数 {len(media.packs.ids)}。')


if __name__ == '__main__':
    check()
