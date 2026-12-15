"""Read embedded Unity animation curves when a fade list contains null refs."""
import struct,zlib,math,re
from collections import defaultdict
from decode import objects,write

def curves(clip):
 data=clip.m_MuscleClip.m_Clip.data
 stream=data.m_StreamedClip
 buf=struct.pack('<%dI'%len(stream.data),*stream.data)
 pos=0
 points=defaultdict(dict)
 duration=clip.m_MuscleClip.m_StopTime
 while pos<len(buf):
  time,n=struct.unpack_from('<fi',buf,pos)
  pos+=8
  if not 0<=n<=stream.curveCount:raise ValueError('无效动画帧')
  for _ in range(n):
   idx,_,_,_,v=struct.unpack_from('<i4f',buf,pos)
   pos+=20
   if time<=duration+.001 and math.isfinite(v):points[idx][max(0.,time)]=v
 dense=data.m_DenseClip
 for i in range(dense.m_CurveCount):
  for j in range(dense.m_FrameCount):
   points[i+stream.curveCount][dense.m_BeginTime+j/dense.m_SampleRate]=dense.m_SampleArray[j*dense.m_CurveCount+i]
 for i,v in enumerate(data.m_ConstantClip.data):
  points[i+stream.curveCount+dense.m_CurveCount][0.]=v
 return points

def embedded(p,out):
 items=list(objects(p))
 names={zlib.crc32((prefix+o.peek_name()).encode()):(kind,o.peek_name()) for o in items if o.type.name=='GameObject' for prefix,kind in [('Parameters/','Parameter'),('Parts/','PartOpacity')]}
 motions=[]
 for obj in items:
  if obj.type.name!='AnimationClip':continue
  a=obj.read()
  name=a.m_Name
  if not re.fullmatch(r'[a-zA-Z0-9_-]+',name):raise ValueError('无效动作名')
  duration=a.m_MuscleClip.m_StopTime
  points=curves(a)
  rows=[];segments=0
  for i,binding in enumerate(a.m_ClipBindingConstant.genericBindings):
   if binding.path not in names or not points[i]:continue
   kind,key=names[binding.path]
   pts=sorted(points[i].items())
   if pts[-1][0]<duration:pts.append((duration,pts[-1][1]))
   seq=list(pts[0])
   for t,v in pts[1:]:seq.extend([0,t,v])
   rows.append(dict(Id=key,Target=kind,Segments=seq))
   segments+=len(pts)-1
  if not rows:continue
  loop=name.lower().endswith('_loop')
  meta=dict(Duration=duration,Fps=a.m_SampleRate,Loop=loop,AreBeziersRestricted=True,CurveCount=len(rows),TotalSegmentCount=segments,TotalPointCount=segments+len(rows),UserDataCount=0,TotalUserDataSize=0)
  group='Scene' if name.lower().startswith('scene') else re.sub(r'\d+$','',name)
  path=f'motions/{name}.motion3.json'
  write(out/path,dict(Version=3,Meta=meta,Curves=rows,UserData=[]))
  motions.append(dict(name=name,group=group,path=path,duration=duration,loop=loop,fadeInTime=.2,fadeOutTime=.2))
 return sorted(motions,key=lambda m:m['name'])