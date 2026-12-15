from catalog import *
import sys,struct,subprocess,tempfile,math
sys.path.insert(0,str(D/'tools/lib'))
import UnityPy,imageio_ffmpeg
def hidden(args,**kwargs):
 return subprocess.run(args,creationflags=subprocess.CREATE_NO_WINDOW,**kwargs)
def objects(p):
 return UnityPy.load(str(p)).objects
def raw(p):
 return max((x for x in objects(p) if x.type.name=='MonoBehaviour'),key=lambda x:x.byte_size).get_raw_data()
def fade(b):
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
 ids=[string() for _ in range(get('I'))]
 if get('I')!=len(ids):raise ValueError('curve count')
 curves=[]
 segments=0
 duration=struct.unpack_from('<f',b,len(b)-4)[0]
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
 group='Scene' if name.lower().startswith('scene') else re.sub(r'\d+$','',name)
 item=dict(name=name,group=group,path=f'motions/{name}.motion3.json',duration=duration,loop=loop,fadeInTime=fi,fadeOutTime=fo)
 return item,dict(Version=3,Meta=meta,Curves=curves,UserData=[])
def model(p,out):
 b=raw(p)
 j=b.index(b'MOC3')
 length=struct.unpack_from('<I',b,j-4)[0]
 if not 0<length<=len(b)-j:raise ValueError('MOC3 length')
 out.parent.mkdir(exist_ok=True,parents=True)
 out.write_bytes(b[j:j+length])
def textures(p,out):
 result=[]
 for t in objects(p):
  if t.type.name!='Texture2D':continue
  x=t.read()
  if not re.fullmatch(r'texture_\d+|GrabMask',x.m_Name):continue
  path=f'textures/{x.m_Name}.png'
  (out/path).parent.mkdir(parents=True,exist_ok=True)
  x.image.save(out/path,compress_level=2)
  result.append(dict(name=x.m_Name,path=path,width=x.m_Width,height=x.m_Height))
 return sorted(result,key=lambda x:x['name'])


def audio(p,out):
 b=raw(p)
 j=b.index(b'@UTF')
 count=struct.unpack_from('<I',b,b.index(b'AFS2')+8)[0]
 if not 0<count<1000:raise ValueError('audio stream count')
 result={}
 with tempfile.TemporaryDirectory() as td:
  ac=Path(td)/'x.acb'
  ac.write_bytes(b[j:j+8+int.from_bytes(b[j+4:j+8],'big')])
  wav=Path(td)/'track.wav'
  for k in range(1,count+1):
   r=hidden([D/'tools/vgm/vgmstream-cli.exe','-i','-s',str(k),'-o',wav,ac],capture_output=True,check=True).stdout.decode(errors='replace')
   names=re.findall(r'(?:vc|bgv)_\d+_\d+_\d+(?:_[a-zA-Z0-9]+)*',r)
   if not names:raise ValueError('unknown audio cue '+r[-160:])
   category='voice' if names[0].startswith('vc') else 'bgv'
   path='audio/decoded/'+category+'/'+names[0]+'.ogg'
   dest=out/path
   dest.parent.mkdir(exist_ok=True,parents=True)
   hidden([imageio_ffmpeg.get_ffmpeg_exe(),'-v','error','-y','-i',wav,'-c:a','libvorbis','-q:a','5',dest],check=True)
   for name in names:
    result[name]=dict(name=name,path=path,category=category,subsong=k,bytes=dest.stat().st_size)
 return result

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
