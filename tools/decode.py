from paths import D
import re
from collections import defaultdict
import sys,struct,subprocess,tempfile,math
sys.path.insert(0,str(D/'tools/lib'))
import UnityPy,imageio_ffmpeg
def hidden(args,**kwargs):
 return subprocess.run(args,creationflags=subprocess.CREATE_NO_WINDOW,**kwargs)
def objects(p):
 return UnityPy.load(str(p)).objects
def raw(p):
 return max((x for x in objects(p) if x.type.name=='MonoBehaviour'),key=lambda x:x.byte_size).get_raw_data()
def fade(b,metadata=False):
 pos=28
 def get(fmt):
  nonlocal pos
  fmt='<'+fmt
  v=struct.unpack_from(fmt,b,pos)
  pos+=struct.calcsize(fmt)
  return v[0] if len(v)==1 else v
 def string():
  nonlocal pos
  n=get('I')
  v=b[pos:pos+n].decode()
  pos=(pos+n+3)&~3
  return v
 name=string().removesuffix('.fade')
 string()
 _,_,fi,fo=get('4f')
 duration=struct.unpack_from('<f',b,len(b)-4)[0]
 group='Scene' if name.lower().startswith('scene') else re.sub(r'\d+$','',name)
 item=dict(name=name,group=group,path=f'motions/{name}.motion3.json',duration=duration,loop=name.lower().endswith('_loop'),fadeInTime=fi,fadeOutTime=fo)
 if metadata:return item
 ids=[string() for _ in range(get('I'))]
 if get('I')!=len(ids):raise ValueError('curve count')
 curves=[]
 segments=0
 for key in ids:
  count=get('I')
  pts=[get('4fI2f')[:2] for _ in range(count)]
  get('3i')
  if not key or not pts:continue
  seq=list(pts[0])
  for t,v in pts[1:]:seq.extend([0,t,v])
  curves.append(dict(Target='Parameter',Id=key,Segments=seq))
  segments+=count-1
 loop=name.lower().endswith('_loop')
 meta=dict(Duration=duration,Fps=30,Loop=loop,AreBeziersRestricted=True,CurveCount=len(curves),TotalSegmentCount=segments,TotalPointCount=segments+len(curves),UserDataCount=0,TotalUserDataSize=0)
 return item,dict(Version=3,Meta=meta,Curves=curves,UserData=[])
def moc(p):
 b=raw(p)
 j=b.index(b'MOC3')
 length=struct.unpack_from('<I',b,j-4)[0]
 if not 0<length<=len(b)-j:raise ValueError('MOC3 length')
 return b[j:j+length]

def script(text,id):
 counts=defaultdict(int)
 commands=[]
 messages=[]
 for line,row in enumerate(text.lstrip('\ufeff').splitlines(),1):
  row=row.strip()
  if not row or row.startswith('//'):continue
  rawcmd,*args=row.split(',')
  cmd=':label' if rawcmd.startswith(':') else rawcmd.lower()
  c=dict(index=len(commands),line=line,command=cmd,rawCommand=rawcmd,args=args,category='unknown',title=cmd)
  if cmd==':label':c.update(label=rawcmd[1:])
  if cmd in ('message','l2dmessage'):
   a=args+['']*4
   c.update(speaker=a[0],message=a[1],voice=a[3],category='text')
   messages.append(c)
  if cmd in ('l2dmotion','asyncl2dmotion'):c.update(motion=args[0])
  if cmd=='l2dshow':c.update(model=args[0])
  if cmd in ('bgmplay','bgvplay','seplay') and len(args)>1:c.update(cue=args[1])
  if cmd.endswith('stop') and args:c.update(tag=args[0])
  counts[cmd]+=1
  commands.append(c)
 return dict(id='hmr_'+id,name='hmr_'+id,text=f'textassets/hmr_{id}.txt',lineCount=len(text.splitlines()),commands=commands,messages=messages,labels=[c['label'] for c in commands if 'label' in c],commandCounts=counts,audioIds=sorted({c['voice'] for c in messages if c['voice']}),motions=sorted({c['motion'] for c in commands if 'motion' in c}))
