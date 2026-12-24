package org.dotabyss.player;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.CRC32;

/** Unity runtime StreamedClip. Each key stores cubic coefficients in local seconds. */
final class EmotionClip {
    private static final class Key {
        final float time,a,b,c,d;
        Key(float time,ByteBuffer data){
            this.time=time;
            a=data.getFloat();b=data.getFloat();c=data.getFloat();d=data.getFloat();
        }
        float at(float t){
            float x=t-time;
            return ((a*x+b)*x+c)*x+d;
        }
    }
    private static final class Curve {
        final List<Key> keys=new ArrayList<>();
        float at(float t){
            int lo=0,hi=keys.size();
            while(lo+1<hi){
                int mid=(lo+hi)/2;
                if(keys.get(mid).time<=t)lo=mid;else hi=mid;
            }
            return keys.get(lo).at(t);
        }
    }
    static final class Channels {
        private Curve x,y,sx,sy,z,w,active,alpha,group;
        float x(float t,float base){return x==null?base:x.at(t);}
        float y(float t,float base){return y==null?base:y.at(t);}
        float sx(float t,float base){return sx==null?base:sx.at(t);}
        float sy(float t,float base){return sy==null?base:sy.at(t);}
        float angle(float t,float base){
            return z==null?base:(float)Math.toDegrees(2*Math.atan2(z.at(t),w.at(t)));
        }
        float opacity(float t){
            if(active!=null && active.at(t)<.5f)return 0;
            return (group==null?1:group.at(t))*(alpha==null?1:alpha.at(t));
        }
    }
    private final Map<Integer,Channels> paths=new HashMap<>();
    static int hash(String name){
        CRC32 crc=new CRC32();
        crc.update(name.getBytes(StandardCharsets.UTF_8));
        return (int)crc.getValue();
    }
    Channels channels(String path){return paths.get(hash(path));}

    // Input positioned immediately after the aligned Unity object name.
    EmotionClip(ByteBuffer data)throws IOException{
        int start=data.position()+1328;
        UnityBundle.check(start<=data.limit()-36);
        int words=data.getInt(start);
        UnityBundle.check(words>0 && words<=Math.min(262144,(data.limit()-start-36)/4));
        int end=start+4+4*words;
        int count=data.getInt(end);
        UnityBundle.check(count>0 && count<=512 && data.getInt(end+8)==0);
        Curve[] curves=new Curve[count];
        for(int i=0;i<count;i++)curves[i]=new Curve();
        data.position(start+4);
        while(data.position()<end){
            float time=data.getFloat();
            int n=data.getInt();
            UnityBundle.check(n>=0 && n<=count && n<=(end-data.position())/20);
            for(int i=0;i<n;i++){
                int index=data.getInt();
                UnityBundle.check(index>=0 && index<count);
                curves[index].keys.add(new Key(time,data));
            }
        }
        UnityBundle.check(data.position()==end);
        for(Curve curve:curves)UnityBundle.check(!curve.keys.isEmpty());
        int constants=data.getInt(end+24);
        UnityBundle.check(constants>=0 && constants<=512);
        curves=Arrays.copyOf(curves,count+constants);
        for(int i=count;i<curves.length;i++){
            curves[i]=new Curve();
            ByteBuffer value=ByteBuffer.allocate(16);
            value.putFloat(12,data.getFloat(end+28+(i-count)*4));
            curves[i].keys.add(new Key(0,value));
        }
        // Stream data is followed by muscle metadata, then 28-byte generic bindings.
        int pos=end+32+852+8*(count-1)+12*constants;
        UnityBundle.check(pos<=data.limit()-16);
        int bindings=data.getInt(pos);
        UnityBundle.check(bindings>0 && bindings<=curves.length && pos+16+bindings*28==data.limit());
        int index=0;
        for(int i=0;i<bindings;i++){
            pos+=i==0?4:28;
            Channels ch=paths.computeIfAbsent(data.getInt(pos),key->new Channels());
            int attr=data.getInt(pos+4),type=data.getInt(pos+20);
            int width=type==4?(attr==2?4:3):1;
            UnityBundle.check(index+width<=curves.length);
            if(type==4 && attr==2){ch.z=curves[index+2];ch.w=curves[index+3];}
            if(type==4 && attr==3){ch.sx=curves[index];ch.sy=curves[index+1];}
            if(type==224 && attr==1460864421)ch.x=curves[index];
            if(type==224 && attr==538195251)ch.y=curves[index];
            if(type==1 && attr==2086281974)ch.active=curves[index];
            if(type==114 && attr==304273561)ch.alpha=curves[index];
            if(type==225 && attr==1574349066)ch.group=curves[index];
            index+=width;
        }
        UnityBundle.check(index==curves.length);
    }
}
