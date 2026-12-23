package org.dotabyss.player;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Unity SpriteAtlas and RectTransform coordinates use a bottom-left origin. */
final class Portrait {
    static final class Layout {
        final float x,y,w,h,sx,sy;
        Layout(ByteBuffer b){
            int p=b.limit()-24;
            x=b.getFloat(p);y=b.getFloat(p+4);
            w=b.getFloat(p+8);h=b.getFloat(p+12);
            sx=b.getFloat(40);sy=b.getFloat(44);
        }
    }
    static final class Sprite {
        final long texture;
        final int x,y,w,h,dx,dy;
        Sprite(ByteBuffer b,int p){
            texture=b.getLong(p+28);
            x=Math.round(b.getFloat(p+48));y=Math.round(b.getFloat(p+52));
            w=Math.round(b.getFloat(p+56));h=Math.round(b.getFloat(p+60));
            dx=Math.round(b.getFloat(p+64));dy=Math.round(b.getFloat(p+68));
        }
    }
    Layout body,face;
    ByteBuffer texture,stream;
    final Map<String,Sprite> sprites=new HashMap<>();
    private static String name(ByteBuffer b)throws IOException{
        String value=new String(UnityBundle.field(b),StandardCharsets.UTF_8);
        UnityBundle.align(b,4);
        return value;
    }
    private static ByteBuffer key(ByteBuffer b,int p){
        ByteBuffer copy=b.duplicate();
        copy.position(p);copy.limit(p+24);
        return copy.slice();
    }
    Portrait(byte[] bundle)throws IOException{
        Map<Long,String> objects=new HashMap<>();
        Map<Long,Layout> layouts=new HashMap<>();
        Map<Long,ByteBuffer> textures=new HashMap<>();
        Map<ByteBuffer,String> names=new HashMap<>();
        Map<ByteBuffer,Sprite> entries=new HashMap<>();
        UnityBundle.unpack(bundle,(id,type,b)->{
            switch(type){
                case -1:stream=b;break;
                case 28:textures.put(id,b);break;
                case 1:
                    b.position(8+12*b.getInt());
                    objects.put(id,name(b));break;
                case 224:layouts.put(b.getLong(4),new Layout(b));break;
                case 213:
                    String label=name(b);
                    names.put(key(b,b.position()+60),label.toLowerCase(Locale.ROOT));break;
                case 687078895:
                    name(b);
                    int n=b.getInt();
                    UnityBundle.check(n>=0&&n<=512);
                    b.position(b.position()+12*n);
                    UnityBundle.check(b.getInt()==n);
                    for(int i=0;i<n;i++)name(b);
                    UnityBundle.check(b.getInt()==n);
                    for(int i=0;i<n;i++){
                        int p=b.position();
                        entries.put(key(b,p),new Sprite(b,p));
                        UnityBundle.check(b.getInt(p+104)==0);
                        b.position(p+108);
                    }
            }
        });
        for(Long id:layouts.keySet()){
            if("Body".equals(objects.get(id)))body=layouts.get(id);
            if("FaceContent".equals(objects.get(id)))face=layouts.get(id);
        }
        names.forEach((key,label)->{if(entries.containsKey(key))sprites.put(label,entries.get(key));});
        Sprite base=sprites.get("body");
        UnityBundle.check(body!=null && base!=null && stream!=null);
        texture=textures.get(base.texture);
        UnityBundle.check(texture!=null);
    }
}
