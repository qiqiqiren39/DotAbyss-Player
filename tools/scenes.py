import hashlib
from import_scene import RECORDS,convert,intact
from paths import write,read

def revision(g):
 return hashlib.sha256(('v2\n'+'\n'.join(sorted(g))).encode()).hexdigest()

def install(i,g):
 rev=revision(g)
 folder=RECORDS/i/rev
 path=folder/'manifest.json'
 if path.exists():
  try:
   if intact(read(path)):return rev,False
  except (OSError,KeyError,IndexError,AttributeError,ValueError,TypeError):pass
 record,thumb=convert(i,g)
 folder.mkdir(exist_ok=True,parents=True)
 if thumb:
  tmp=folder/'thumb.tmp'
  tmp.write_bytes(thumb);tmp.replace(folder/'thumb.png')
 write(path,record)
 return rev,True
