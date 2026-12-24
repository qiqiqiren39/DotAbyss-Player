package org.dotabyss.player;

import java.util.Locale;
import org.dotabyss.player.Dialogue.Tween;

/** Script coordinates, independent of Android pixels and the playback clock. */
final class Scenery {
    static final class Track {
        final float target;
        final Tween tween;
        Track(float value){this(value,null);}
        private Track(float target,Tween tween){this.target=target;this.tween=tween;}
        Track to(float value,int ms,int delay,String curve){
            return new Track(value,ms+delay==0?null:new Tween(at(0),delay,ms,curve));
        }
        Track freeze(){return new Track(at(0));}
        Track after(int ms){return tween==null?this:new Track(target,tween.after(ms));}
        float at(long t){return Tween.value(tween,target,t);}
        int end(){return tween==null?0:tween.end();}
    }

    Track x=new Track(0),y=new Track(0),sx=new Track(1),sy=new Track(1),blur=new Track(0);
    Track cameraX=new Track(0),cameraY=new Track(0),zoom=new Track(1);
    Track cover=new Track(0),mix=new Track(1);
    int color=0xff000000,fill=0xff111621,fromFill=fill;
    Track tint=new Track(1);
    int fillAt(long t){
        float f=tint.at(t);
        if(f>=1)return fill;
        int result=0;
        for(int shift=0;shift<=24;shift+=8){
            int from=(fromFill>>>shift)&255,to=(fill>>>shift)&255;
            result|=Math.round(from+(to-from)*f)<<shift;
        }
        return result;
    }
    String coverRule="",mixRule="";
    int capture,lineColor,rayCount;
    Dialogue.Motion shake;
    float dx,dy,scaleX=1,scaleY=1;
    Scenery(){}
    private Scenery(Scenery s,int ms){
        x=s.x.after(ms);y=s.y.after(ms);sx=s.sx.after(ms);sy=s.sy.after(ms);
        blur=s.blur.after(ms);
        cameraX=s.cameraX.after(ms);cameraY=s.cameraY.after(ms);zoom=s.zoom.after(ms);
        coverRule=s.coverRule;mixRule=s.mixRule;
        cover=s.cover.after(ms);color=s.color;fill=s.fill;fromFill=s.fromFill;tint=s.tint.after(ms);
        lineColor=s.lineColor;rayCount=s.rayCount;
        shake=s.shake==null?null:s.shake.after(ms);
        mix=s.mix.after(ms);capture=s.capture;
        dx=s.dx;dy=s.dy;scaleX=s.scaleX;scaleY=s.scaleY;
    }
    int end(){
        int end=shake==null?0:shake.end;
        for(Track track:new Track[]{x,y,sx,sy,blur,cameraX,cameraY,zoom,cover,mix,tint})
            end=Math.max(end,track.end());
        return end;
    }
    Scenery freeze(){
        Scenery s=new Scenery(this,0);
        s.x=x.freeze();s.y=y.freeze();s.sx=sx.freeze();s.sy=sy.freeze();
        s.cameraX=cameraX.freeze();s.cameraY=cameraY.freeze();s.zoom=zoom.freeze();
        s.tint=tint.freeze();s.blur=blur.freeze();s.cover=cover.freeze();s.mix=mix.freeze();
        s.shake=null;
        return s;
    }
    Scenery after(int ms){return new Scenery(this,ms);}

    private static String ruleName(String arg){
        String key=arg.trim().toLowerCase(Locale.ROOT);
        return key.matches("tra[0-9]{2}")?key:"";
    }
    private static int time(String[] a,int i){return Math.min(60000,Dialogue.millis(a,i));}
    private static float number(String[] a,int i){
        return Math.max(-16384,Math.min(16384,Dialogue.Actor.number(a[i])));
    }
    private static float scale(float v){return Math.max(.05f,Math.min(8,v));}
    private static int channel(String[] a,int i){return Math.max(0,Math.min(255,(int)number(a,i)));}
    private static int rgb(String[] a,int i){
        return 0xff000000 | channel(a,i)<<16 | channel(a,i+1)<<8 | channel(a,i+2);
    }
    private static boolean relative(String curve){return curve.equals("add");}

    // Synchronous effects split the interval; asynchronous ones continue into the next wait.
    int update(String command,String[] a){
        boolean async=command.startsWith("async");
        String cmd=async?command.substring(5):command;
        int ms=0;
        switch(cmd){
            case "linework":
                rayCount=a.length<4||!a[1].equalsIgnoreCase("on")?0:
                    a[3].equalsIgnoreCase("light")?700:a[3].equalsIgnoreCase("middle")?500:600;
                lineColor=a.length>2&&a[2].equalsIgnoreCase("white")?0xccffffff:0xcc000000;
                break;
            case "shakeallstop":shake=null;break;
            case "shakeall":{
                if(a.length<6)break;
                ms=time(a,5);
                int count=Math.max(1,Math.min(100,(int)number(a,4)));
                int delay=time(a,10);
                shake=ms==0?null:new Dialogue.Motion(number(a,1),number(a,2),delay,Math.max(1,ms/count),delay+ms);
                break;
            }
            case "move":case "scale":{
                if(a.length<7 || !a[1].equalsIgnoreCase("back"))break;
                ms=time(a,3);
                int delay=time(a,8);
                String curve=a[6].toLowerCase(Locale.ROOT);
                if(cmd.equals("move")){
                    x=x.to(-number(a,4),ms,delay,curve);
                    y=y.to(-number(a,5),ms,delay,curve);
                }else{
                    sx=sx.to(scale(number(a,4)),ms,delay,curve);
                    sy=sy.to(scale(number(a,5)),ms,delay,curve);
                }
                break;
            }
            case "blur":
                if(a.length<4 || !a[2].equalsIgnoreCase("back"))break;
                ms=time(a,3);
                blur=blur.to(a[1].trim().equalsIgnoreCase("on")?1:0,ms,time(a,5),"linear");
                break;
            case "cameramove":{
                if(a.length<5)break;
                String curve=a[1].toLowerCase(Locale.ROOT);
                ms=time(a,4);
                boolean horizontal=a[2].equalsIgnoreCase("x");
                Track axis=horizontal?cameraX:cameraY;
                float value=number(a,3)+(relative(curve)?axis.target:0);
                axis=axis.to(value,ms,time(a,6),curve);
                if(horizontal)cameraX=axis;else cameraY=axis;
                break;
            }
            case "camerazoom":{
                if(a.length<4)break;
                String curve=a[3].toLowerCase(Locale.ROOT);
                ms=time(a,2);
                float value=number(a,1)+(relative(curve)?zoom.target:0);
                zoom=zoom.to(scale(value),ms,time(a,5),curve);
                break;
            }
            case "fade":case "transitionfade":{
                int i=cmd.equals("fade")?1:2;
                if(a.length<=i+2)break;
                coverRule=i==1?"":ruleName(a[1]);
                boolean out=a[i].equalsIgnoreCase("out");
                color=a[i+1].equalsIgnoreCase("white")?0xffffffff:0xff000000;
                ms=time(a,i+2);
                cover=new Track(out?0:1).to(out?1:0,ms,time(a,i+4),"linear");
                break;
            }
            case "bgcolor":
                if(a.length<5)break;
                ms=time(a,5);
                fromFill=fillAt(0);
                fill=(rgb(a,1)&0xffffff)|(channel(a,4)<<24);
                tint=new Track(0).to(1,ms,time(a,7),"linear");
                break;
            case "colorfade":
                if(a.length<7)break;
                ms=time(a,1);
                coverRule="";
                color=rgb(a,2);
                cover=new Track(channel(a,5)/255f).to(channel(a,6)/255f,ms,time(a,8),"linear");
                break;
            case "crossfadeready":case "transitioncrossfadeready":
                mixRule="";
                capture++;
                mix=new Track(0);
                break;
            case "crossfade":case "transitioncrossfade":{
                boolean rule=cmd.equals("transitioncrossfade");
                if(a.length<=(rule?2:1))break;
                mixRule=rule?ruleName(a[1]):"";
                if(mix.target!=0)capture++;
                ms=time(a,rule?2:1);
                mix=new Track(0).to(1,ms,time(a,rule?4:7),"linear");
                dx=dy=0;scaleX=scaleY=1;
                if(!rule && a.length>=6){
                    dx=number(a,2);dy=-number(a,3);
                    scaleX=scale(number(a,4));scaleY=scale(number(a,5));
                }
                break;
            }
        }
        return async?0:ms;
    }
}
