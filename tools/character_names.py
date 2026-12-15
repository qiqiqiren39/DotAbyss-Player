"""Build the offline name index; network is used only by the updater."""
from collections import Counter, defaultdict
from hashlib import md5
import json
import re
from urllib.request import Request, urlopen
from catalog import  D, R, read, write

MANIFEST = 'https://yaku.ntr.best/api/projects/dotabyss/manifest/zh-Hans'
CDN = 'https://translation.ntr.best/dotabyss/zh-Hans/'
SNAPSHOT = D / 'data_r18_all/locale/verified.json'
KEYS = ('static', 'names')
# Verified against the variant scripts. Never infer a form from the ID order.
FORMS = {
    '109201': ('ベリサ', '覚醒', '觉醒'),
    '110901': ('ニナ', '水着', '泳装'),
    '112001': ('クルル', '水着', '泳装'),
    '113501': ('ホノカ', '水着', '泳装'),
    '113601': ('ヘイリー', '水着', '泳装'),
}


def digest(key, data):
    # LocaleHub hashes sorted UTF-8 paths, not the serialized JSON.
    result = md5()
    def visit(obj, depth, path):
        if depth:
            if not isinstance(obj, dict):
                raise ValueError('invalid dictionary: ' + key)
            for k in sorted(obj):
                visit(obj[k], depth - 1, (*path, k))
        else:
            if obj is not None and not isinstance(obj, str):
                raise ValueError('invalid translation: ' + key)
            result.update(('\x01'.join(path) + '\0' + (obj or '') + '\0').encode())
    visit(data, 3 if key == 'static' else 1, ())
    return result.hexdigest()


def fetch(url):
    with urlopen(Request(url, headers={'User-Agent':'DotAbyssPlayer/1.0', 'Accept':'application/json'}), timeout=8) as response:
        return json.loads(response.read())


def validate(tables):
    if not tables['static']['m_characters']['name'] or not tables['names']:
        raise ValueError('缺少角色词条')
    return {key: digest(key, tables[key]) for key in KEYS}


def sync():
    tables = {}
    status = {'downloaded': []}
    verified = False
    if SNAPSHOT.exists():
        try:
            saved = read(SNAPSHOT)
            if validate(saved['tables']) == saved['versions']:
                tables = saved['tables']
                verified = True
        except (ValueError, KeyError, TypeError, OSError):
            pass
    versions = validate(tables) if tables else {}
    manifest = {}
    try:
        manifest = fetch(MANIFEST)
        candidate = tables.copy()
        for key in KEYS:
            if not re.fullmatch('[0-9a-f]{32}', manifest[key]):
                raise ValueError('版本号无效')
            if versions.get(key) != manifest[key]:
                candidate[key] = fetch(CDN + key + '.json')
                status['downloaded'].append(key)
        hashes = validate(candidate)
        if any(hashes[k] != manifest[k] for k in KEYS):
            raise ValueError('词库校验失败')
        if not verified or hashes != versions:
            write(SNAPSHOT, dict(tables=candidate, versions=hashes))
        tables, versions = candidate, hashes
        status['source'] = 'upstream'
    except Exception as error:
        status.update(source='offline' if tables else 'previous index', error=str(error))
        print('角色词库同步失败，使用本地数据:', error)
    status['versions'] = versions
    return tables, status, manifest if isinstance(manifest, dict) else {}


def base(text):
    return re.sub(r'<[^<>]+>$', '', text or '').strip()


def build(rows, previous, tables, status):
    static = tables.get('static', {}).get('m_characters', {}).get('name', {})
    names = tables.get('names', {})
    groups = defaultdict(list)
    for row in rows:
        groups[row['id'][:6]].append(row)
    index, changes, issues, missing = {}, {}, {}, []
    speakers = {k: v for k, v in names.items() if v}
    duplicates = defaultdict(list)
    for key, items in groups.items():
        prior = previous.get(key, {})
        votes = Counter(base(s['alias']) for s in items if base(s['alias']))
        live = Counter(base(s['alias']) for s in items if s['live'] and base(s['alias']))
        winner = votes.most_common(1)[0][0] if votes else ''
        strong = winner and votes[winner] * 2 > sum(votes.values()) and (
            not live or live[winner] * 2 > sum(live.values()))
        ja = prior.get('speakerJa', prior.get('ja')) or (winner if strong else '')
        if not strong or ja != winner or len(live) > 1:
            issues[key] = dict(votes=votes, live=live, chosen=ja)
        if not tables and prior:
            cn, source = prior.get('speakerCn', prior['cn']), prior['source']
        else:
            cn, source = next((v, src) for v, src in (
                (static.get(ja), 'static'), (names.get(ja), 'names'),
                (prior.get('speakerCn') if prior.get('speakerJa')==ja else None, 'saved'), (ja or key, 'fallback')) if v)
        if source == 'fallback':
            missing.append(key)
        speaker_ja, speaker_cn = ja, cn
        if key in FORMS:
            expected, form, label = FORMS[key]
            if ja == expected:
                ja = f'【{form}】{ja}'
                cn = static.get(ja) or f'【{label}】{cn}'
            else:
                issues[key] = dict(expected=expected, chosen=ja)
        old = prior.get('cn') or items[0]['name']
        aliases = sorted(set([ja, cn, speaker_ja, speaker_cn, *prior.get('aliases', [])]) - {''})
        if old != cn:
            changes[key] = dict(before=old, after=cn)
        index[key] = dict(ja=ja, cn=cn, speakerJa=speaker_ja, speakerCn=speaker_cn, aliases=aliases, source=source)
        if ja:
            duplicates[speaker_ja].append(key)
    for ja, ids in duplicates.items():
        values = {index[key]['speakerCn'] for key in ids}
        if len(values) == 1:
            speakers[ja] = values.pop()
    report = dict(sync=status, coverage=Counter(x['source'] for x in index.values()),
                  missing=missing, changes=changes, anomalies=issues,
                  sameName={k:v for k,v in duplicates.items() if len(v)>1}, characters=index)
    return index, speakers, report


def update(library,progress=print):
    previous = read(D/'library.json') if (D/'library.json').exists() else {}
    tables, status, manifest = sync()
    from novels import sync_novels
    sync_novels(library, manifest, progress)
    index, speakers, report = build(library['stories'], previous.get('characterNames', {}), tables, status)
    library.update(characterNames=index, speakerNames=speakers if tables else previous.get('speakerNames', {}))
    path = R/'character-names.json'
    if path.exists():
        old = read(path)
        report['lastChanges'] = {**old.get('lastChanges', {}), **old.get('changes', {}), **report['changes']}
    write(path, report)
    print('角色名:', len(index), dict(report['coverage']), status)


if __name__ == '__main__':
    library = read(D/'library.json')
    update(library)
    write(D/'library.json', library)
