"""Run only in a disposable v3 test installation with the game and locale snapshots."""
from pathlib import Path
from unittest.mock import patch
import sys, time
if not Path('test-only.flag').is_file():
    raise SystemExit('Requires a disposable test installation with test-only.flag')
sys.path.insert(0,str(Path.cwd()/'tools'))
from paths import *
from tasks import Tasks
from media import Media,manifest
from import_scene import intact
from shared import asset_paths
from translations import Translations
from character_names import sync

initialize()
i='10010100011'
tasks=Tasks(STAGING/'tests')
def run(kind,**data):
    tasks.start(kind,data)
    while tasks.info()['phase']=='running':time.sleep(.1)
    result=tasks.info()
    assert result['phase']=='done',result
    return result
run('scan',game=read(CONFIG)['game'])
s=tasks.session
def save():
    return run('save',ids=[i],session=s.id)
assert save()['success']==1
lib=read(INDEX)
rev=lib['records'][i]
record=manifest(i,rev)
target=ASSETS/(record['scriptBundle']+'.bundle')
shared=asset_paths(OFFLINE/'data',lib['shared'])['backgrounds/novel/abg18200a.png']
old=target.read_bytes()
image=shared.read_bytes()
stamp=target.stat().st_mtime_ns
assert save()['success']==1 and target.stat().st_mtime_ns==stamp
target.write_bytes(bytes(len(old)))
shared.write_bytes(bytes(len(image)))
assert not intact(record)
assert save()['success']==1
assert target.read_bytes()==old and shared.read_bytes()==image and intact(record)
before=INDEX.read_bytes()
s.rows[i]['missing']='缺少脚本'
assert i in save()['failed'] and INDEX.read_bytes()==before
s.rows[i]['missing']=''
with patch('tasks.write',side_effect=InterruptedError('cancel publication')):
    assert i in save()['failed']
assert INDEX.read_bytes()==before
assert Media().get('media/'+i+'/thumb.png')
assert save()['success']==1
try:tasks.start('save',dict(session='stale',ids=[i]))
except ValueError:pass
else:raise AssertionError('accepted stale session')
with patch('character_names.fetch',side_effect=OSError('offline')):
    assert sync()[1]['source']=='offline'
    row={'id':'99999999999'}
    Translations().annotate(row,record['story'])
    assert not row['cn']
print('OK: reuse, same-size bundle and image repair, missing source, interrupted publication, retry, stale session, translation fallback')
