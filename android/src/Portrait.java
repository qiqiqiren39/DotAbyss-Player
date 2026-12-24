package org.dotabyss.player;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Unity SpriteAtlas and RectTransform coordinates use a bottom-left origin. */
final class Portrait {
    static final class Layout {
        final float x,y,w,h,sx,sy,px,py,angle;
        final long parent,game;
        EmotionClip.Channels animation;
        Layout(ByteBuffer b){
            int p=b.limit()-24;
            game=b.getLong(4);
            parent=b.getLong(p-24);
            px=b.getFloat(p+16);py=b.getFloat(p+20);
            angle=(float)Math.toDegrees(2*Math.atan2(b.getFloat(20),b.getFloat(24)));
            x=b.getFloat(p);y=b.getFloat(p+4);
            w=b.getFloat(p+8);h=b.getFloat(p+12);
            sx=b.getFloat(40);sy=b.getFloat(44);
        }
    }
    static final class Sprite {
        final long texture;
        final int x,y,w,h,dx,dy;
        // Untagged sprites use the texture PPtr in SpriteRenderData, not an atlas key.
        Sprite(ByteBuffer b){
            int p=b.position();
            texture=b.getLong(p+104);
            x=Math.round(b.getFloat(p));y=Math.round(b.getFloat(p+4));
            w=Math.round(b.getFloat(p+8));h=Math.round(b.getFloat(p+12));
            dx=dy=0;
        }
        Sprite(ByteBuffer b,int p){
            texture=b.getLong(p+28);
            x=Math.round(b.getFloat(p+48));y=Math.round(b.getFloat(p+52));
            w=Math.round(b.getFloat(p+56));h=Math.round(b.getFloat(p+60));
            dx=Math.round(b.getFloat(p+64));dy=Math.round(b.getFloat(p+68));
        }
    }
    static final class Part {
        final Sprite sprite;
        final List<Layout> path=new ArrayList<>();
        Part(Sprite sprite){this.sprite=sprite;}
    }
    final List<Part> parts=new ArrayList<>();
    int animated;
    Layout body,face,front,emotion,zoom;
    ByteBuffer stream;
    final Map<Long,ByteBuffer> textures=new HashMap<>();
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
    Portrait(byte[] bundle,boolean effect)throws IOException{
        List<ByteBuffer> clips=new ArrayList<>();
        Map<Long,Layout> transforms=new HashMap<>();
        Map<Long,Long> images=new LinkedHashMap<>();
        Map<Long,Sprite> byId=new HashMap<>();
        Map<Long,String> objects=new HashMap<>();
        Map<Long,Layout> layouts=new HashMap<>();
        Map<ByteBuffer,String> names=new HashMap<>();
        Map<ByteBuffer,Sprite> entries=new HashMap<>();
        UnityBundle.unpack(bundle,(id,type,b)->{
            switch(type){
                case -1:stream=b;break;
                case 74:
                    if(effect && name(b).toLowerCase(Locale.ROOT).startsWith("emo_"))clips.add(b);
                    break;
                case 28:textures.put(id,b);break;
                case 1:
                    b.position(8+12*b.getInt());
                    objects.put(id,name(b));break;
                case 224:
                    Layout layout=new Layout(b);
                    layouts.put(b.getLong(4),layout);
                    if(effect)transforms.put(id,layout);
                    break;
                case 114:
                    // UI Image: GameObject and Sprite PPtrs.
                    if(effect && b.limit()>=100)images.put(b.getLong(4),b.getLong(92));
                    break;
                case 213:
                    String label=name(b).toLowerCase(Locale.ROOT);
                    if(b.getInt(b.position()+84)==0){
                        Sprite sprite=new Sprite(b);
                        sprites.put(label,sprite);
                        if(effect)byId.put(id,sprite);
                    }
                    names.put(key(b,b.position()+60),label);break;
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
        if(effect){
            EmotionClip clip=null;
            if(!clips.isEmpty())try{clip=new EmotionClip(clips.get(0));}
            catch(IOException|BufferUnderflowException|IndexOutOfBoundsException ignored){/* static fallback */}
            for(Map.Entry<Long,Long> image:images.entrySet()){
                Sprite sprite=byId.get(image.getValue());
                if(sprite==null || !textures.containsKey(sprite.texture))continue;
                Part part=new Part(sprite);
                Layout node=layouts.get(image.getKey());
                while(node!=null){
                    UnityBundle.check(part.path.size()<16);
                    part.path.add(node);
                    node=transforms.get(node.parent);
                }
                Collections.reverse(part.path);
                if(clip!=null){
                    String path="";
                    for(Layout item:part.path){
                        if(item.parent!=0)path+=(path.isEmpty()?"":"/")+objects.get(item.game);
                        item.animation=clip.channels(path);
                        if(item.animation!=null)animated++;
                    }
                }
                if(!part.path.isEmpty())parts.add(part);
            }
            parts.sort(Comparator.comparingInt(part->part.path.size()));
            UnityBundle.check(!parts.isEmpty() && stream!=null);
            return;
        }
        for(Long id:layouts.keySet()){
            if("EmotionPos".equals(objects.get(id)))emotion=layouts.get(id);
            if("StandZoomPos".equals(objects.get(id)))zoom=layouts.get(id);
            if("Body".equals(objects.get(id)))body=layouts.get(id);
            if("FrontContent".equals(objects.get(id)))front=layouts.get(id);
            if("FaceContent".equals(objects.get(id)))face=layouts.get(id);
        }
        names.forEach((key,label)->{if(entries.containsKey(key))sprites.put(label,entries.get(key));});
        Sprite base=sprites.get("body");
        UnityBundle.check(body!=null && base!=null && stream!=null);
        UnityBundle.check(textures.containsKey(base.texture));
    }
}
