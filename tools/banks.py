"""CRI metadata at import; decode only the requested subsong."""
import re,struct,tempfile
from pathlib import Path
from decode import hidden,raw,D

def bank(p,folder):
 b=raw(p)
 j=b.index(b'@UTF')
 ac=Path(folder)/'track.acb'
 ac.write_bytes(b[j:j+8+int.from_bytes(b[j+4:j+8],'big')])
 return ac,struct.unpack_from('<I',b,b.index(b'AFS2')+8)[0]

def run(*args):
 return hidden([D/'tools/vgm/vgmstream-cli.exe',*args],capture_output=True,check=True,timeout=45).stdout

def tracks(p):
 with tempfile.TemporaryDirectory(dir=D/'staging') as td:
  ac,count=bank(p,td)
  if not 0<count<1000:raise ValueError('轨道数量异常')
  info=run('-m','-s','1','-S','0',ac).decode(errors='replace')
  names=re.findall(r'^stream name: (.*)$',info,re.M)
  if len(names)!=count:raise ValueError('音轨索引不完整')
  for k,line in enumerate(names,1):
   aliases=re.findall(r'(?:vc|bgv)_\d+_\d+_\d+(?:_[a-zA-Z0-9]+)*',line)
   if not aliases:raise ValueError('未知音轨名')
   yield k,aliases

def wav(p,k):
 (D/'staging').mkdir(exist_ok=True)
 with tempfile.TemporaryDirectory(dir=D/'staging') as td:
  ac,count=bank(p,td)
  if not 1<=k<=count:raise ValueError('轨道越界')
  out=ac.with_suffix('.wav')
  run('-i','-s',str(k),'-o',out,ac)
  return out.read_bytes()
