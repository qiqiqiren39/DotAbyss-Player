"""Build an adaptive launcher from a local 111901000g portrait export."""
import json
from pathlib import Path
import sys
from PIL import Image,ImageDraw,ImageFilter


def face(folder,expression):
    m=json.loads((folder/'meta.json').read_text())
    f=m['faceContentRect']
    body=Image.open(folder/'Body.png').convert('RGBA')
    size=m['bodyRect']['sizeDelta']
    body=body.resize((round(size['x']),round(size['y'])),Image.Resampling.LANCZOS)
    face=Image.open(folder/'faces'/(expression+'.png')).convert('RGBA')
    pos=f['anchoredPosition']
    x,y=round(body.width/2+pos['x']),round(body.height/2-pos['y'])
    body.alpha_composite(face,(round(x-face.width/2),round(y-face.height/2)))
    return body,x,y


def make(folder,out):
    body,x,y=face(folder,'happy')
    size=864
    crop=body.crop((x-432,y-439,x+432,y+425)).rotate(11,Image.Resampling.BICUBIC)
    alpha=crop.getchannel('A')
    outline=alpha.filter(ImageFilter.MaxFilter(13))
    fg=Image.new('RGBA',(size,size),(17,16,22,0))
    fg.putalpha(outline)
    fg.alpha_composite(crop)
    bg=Image.new('RGB',(size,size),'#ffce0a')
    draw=ImageDraw.Draw(bg)
    for start,end in [(-600,7),(24,41),(66,78),(346,366),(392,900)]:
        draw.polygon([(start,0),(end,0),(end+540,864),(start+540,864)],fill='#131315')
    for start in [-250,-185,260]:
        draw.line((start,0,start+540,864),fill='#ffe662',width=8)
    out.mkdir(parents=True,exist_ok=True)
    for layer,name in [(bg,'aqua_bg'),(fg,'aqua_fg')]:
        layer.resize((432,432),Image.Resampling.LANCZOS).save(out/(name+'.png'))


if __name__=='__main__':
    make(Path(sys.argv[1]),Path(sys.argv[2]))
    (Path(sys.argv[2]).parent/'drawable/launcher.xml').write_text(
        '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">'
        '<background android:drawable="@drawable/aqua_bg"/>'
        '<foreground android:drawable="@drawable/aqua_fg"/>'
        '</adaptive-icon>', encoding='utf-8')
