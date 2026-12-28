"""Portable state is confined to PLAYER. Scratch and reports are disposable."""
from pathlib import Path
import json, os, tempfile

D = Path(__file__).resolve().parents[1]
PLAYER = D / 'PlayerData'
OFFLINE = PLAYER / 'offline'
INDEX = OFFLINE / 'library.json'
STORE = OFFLINE / 'store'
ASSETS = STORE / 'assets'
RECORDS = STORE / 'records'
VERSIONS = OFFLINE / 'shared-versions.json'
LOCALE = PLAYER / 'locale'
PACKS = PLAYER / 'packs'
USER = PLAYER / 'userdata'
CONFIG = USER / 'game.json'
STATE = USER / 'library.json'
R = D / 'reports'
STAGING = D / 'staging'

def initialize():
    for folder in (USER, LOCALE, PACKS, ASSETS, RECORDS, OFFLINE/'data', STAGING, R):
        folder.mkdir(exist_ok=True, parents=True)

def read(p):
    return json.loads(p.read_text(encoding='utf-8-sig'))

def write(p, data):
    p.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=p.parent, delete=False) as f:
        tmp = Path(f.name)
    try:
        tmp.write_text(json.dumps(data, ensure_ascii=False, separators=(',', ':')), 'utf8')
        os.replace(tmp, p)
    finally:
        tmp.unlink(missing_ok=True)
