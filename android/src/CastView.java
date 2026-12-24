package org.dotabyss.player;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import android.os.SystemClock;
import org.dotabyss.player.Dialogue.Tween;
import android.util.Log;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.Executor;

final class CastView extends View {
    private final Map<String,Sheet> sheets=new HashMap<>();
    private final Set<String> pending=new HashSet<>();
    private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
    private final ColorFilter dim=new LightingColorFilter(0xff999999,0);
    private long started;
    private int duration;
    private boolean held;
    private Runnable onReady;
    void whenReady(Runnable action){
        onReady=action;
        checkReady();
    }
    private void checkReady(){
        if(onReady==null)return;
        for(String id:pending)if(visible(id))return;
        Runnable action=onReady;
        onReady=null;
        action.run();
    }
    void startClock(){
        started=SystemClock.uptimeMillis();
        held=false;
        invalidate();
    }
    private Collection<Dialogue.Actor> actors=Collections.emptyList();

    CastView(Context context){super(context);}

    private static final String EMO="_prefabs_emo_";
    private boolean visible(String id){
        for(Dialogue.Actor actor:actors)if(needed(actor)){
            if(actor.id.equals(id))return true;
            if(duration>0 && actor.emotion!=null && id.equals(EMO+actor.emotion.kind))return true;
        }
        return false;
    }
    private boolean needed(Dialogue.Actor actor){
        return actor.alpha>0 || (duration>0 && actor.fade!=null && actor.fade.from>0);
    }
    void show(Dialogue.Scene scene,File home,Executor worker,boolean animate){
        onReady=null;
        held=animate;
        duration=0;
        if(animate)for(Dialogue.Actor actor:scene.actors.values())duration=Math.max(duration,actor.end());
        List<Dialogue.Actor> ordered=new ArrayList<>(scene.actors.values());
        ordered.sort(Comparator.comparingInt(a->a.priority));
        actors=ordered;
        sheets.keySet().removeIf(id->!visible(id));
        for(Dialogue.Actor actor:actors){
            if(!needed(actor))continue;
            request(actor.id,home,worker);
            if(duration>0 && actor.emotion!=null)request(EMO+actor.emotion.kind,home,worker);
        }
        invalidate();
    }
    private void request(String id,File home,Executor worker){
        if(sheets.containsKey(id)||!pending.add(id))return;
        worker.execute(()->{
            try{
                Sheet sheet=id.startsWith("abg")?new Sheet(home,id):
                    new Sheet(new File(home,"charastand"+id+".bundle"),id.startsWith(EMO));
                post(()->{
                    pending.remove(id);
                    if(visible(id)){sheets.put(id,sheet);invalidate();}
                    else sheet.images.values().forEach(Bitmap::recycle);
                    checkReady();
                });
            }catch(IOException|RuntimeException e){
                post(()->{pending.remove(id);if(visible(id))sheets.put(id,null);checkReady();});
                Log.w("AbyssPlayer","Portrait unavailable "+id,e);
            }
        });
    }
    private static final class Sheet {
        final Portrait data;
        final Map<Long,Bitmap> images=new HashMap<>();
        Sheet(File home,String id)throws IOException{
            data=null;
            Media.Texture texture=new Media.Texture(new File(home,id+".tex"));
            UnityBundle.check((long)texture.width*texture.height<=8L*1024*1024);
            images.put(0L,texture.bitmap(new File(home,id+".resS")));
            Log.i("AbyssPlayer","Overlay loaded "+id);
        }
        Sheet(File file,boolean effect)throws IOException{
            data=new Portrait(Files.readAllBytes(file.toPath()),effect);
            if(effect)Log.i("AbyssPlayer","Emotion animated nodes "+data.animated);
            long remaining=(effect?1L:8L)*1024*1024;
            for(Portrait.Sprite sprite:data.sprites.values()){
                long id=sprite.texture;
                if(images.containsKey(id)||!data.textures.containsKey(id))continue;
                Media.Texture texture=new Media.Texture(data.textures.get(id));
                remaining-=(long)texture.width*texture.height;
                UnityBundle.check(remaining>=0);
                byte[] raw=new byte[texture.size()];
                data.stream.position(texture.offset);
                data.stream.get(raw);
                images.put(id,texture.decode(raw));
            }
            data.stream=null;
            data.textures.clear();
            Log.i("AbyssPlayer","Portrait loaded: "+images.size()+" textures, "+data.sprites.size()+" sprites");
        }
        void draw(Canvas canvas,Paint paint,Portrait.Sprite sprite,RectF dst){
            Bitmap image=images.get(sprite.texture);
            if(image==null)return;
            int top=image.getHeight()-sprite.y-sprite.h;
            Rect src=new Rect(sprite.x,top,sprite.x+sprite.w,top+sprite.h);
            canvas.drawBitmap(image,src,dst,paint);
        }
    }
    @Override protected void onDraw(Canvas canvas){
        float unit=getHeight()/2048f;
        long t=duration==0?Long.MAX_VALUE:held?0:SystemClock.uptimeMillis()-started;
        for(Dialogue.Actor entry:actors){
            Dialogue.Actor actor=entry.at(t);
            Sheet sheet=sheets.get(actor.id);
            float alpha=Tween.value(actor.fade,actor.alpha,t);
            if(sheet==null||alpha<=0)continue;
            float x=Tween.value(actor.horizontal,actor.x,t);
            float y=Tween.value(actor.vertical,actor.y,t);
            float scale=Tween.value(actor.zoom,actor.scale,t);
            if(actor.jump!=null)y+=actor.jump.jumpOffset(t);
            if(actor.shake!=null){
                float factor=actor.shake.shakeFactor(t);
                x+=actor.shake.x*factor;
                y+=actor.shake.y*factor;
            }
            if(actor.reaction!=null && t<actor.reaction.end()){
                float f=actor.reaction.fraction(t);
                float pulse=(float)Math.sin(Math.PI*f);
                switch(actor.reaction.kind){
                    case "jump":y+=58*scale*pulse;break;
                    case "nod":y-=30*scale*pulse;break;
                    case "shake":x+=24*scale*(float)Math.sin(4*Math.PI*f);break;
                    case "hop":y+=35*scale*Math.abs((float)Math.sin(2*Math.PI*f));break;
                }
            }
            Portrait data=sheet.data;
            int tint=actor.tint(t);
            alpha*=actor.rgba[3].at(t);
            if(tint==0xffffff)paint.setColorFilter(actor.focused?null:dim);
            else{
                if(!actor.focused)tint=(tint&0xfefefe)>>1;
                paint.setColorFilter(new android.graphics.LightingColorFilter(0xff000000|tint,0));
            }
            paint.setAlpha(Math.round(alpha*255));
            if(data==null){
                Bitmap image=sheet.images.get(0L);
                float ratio=Math.max(getWidth()/(float)image.getWidth(),getHeight()/(float)image.getHeight());
                float w=image.getWidth()*ratio*scale/2,h=image.getHeight()*ratio*actor.height.at(t)/2;
                canvas.save();
                canvas.translate(getWidth()/2f+x*unit,getHeight()/2f-y*unit);
                canvas.drawBitmap(image,null,new RectF(-w,-h,w,h),paint);
                canvas.restore();
                continue;
            }
            Portrait.Layout b=data.body,f=data.face;
            Portrait.Sprite body=data.sprites.get("body");
            canvas.save();
            canvas.translate(getWidth()/2f+x*unit,getHeight()/2f-y*unit);
            canvas.scale(unit*scale,unit*scale);
            float maskL=actor.left.at(t),maskR=actor.right.at(t);
            if(maskL>0||maskR>0){
                float half=b.w*Math.abs(b.sx)/2;
                canvas.clipRect(b.x-half+maskL,-8192,b.x+half-maskR,8192);
            }
            canvas.save();
            canvas.translate(b.x,-b.y);
            canvas.scale(b.sx,b.sy);
            sheet.draw(canvas,paint,body,new RectF(-b.w/2,-b.h/2,b.w/2,b.h/2));
            String key=actor.closed && data.sprites.containsKey("closed")?"closed":actor.face;
            Portrait.Sprite face=data.sprites.getOrDefault(key,data.sprites.get("normal"));
            overlay(canvas,sheet,face,f);
            canvas.restore();
            overlay(canvas,sheet,data.sprites.get(actor.pose),data.front);
            Tween cue=actor.emotion;
            if(cue!=null && t>=cue.start && t<cue.end()){
                Sheet effect=sheets.get(EMO+cue.kind);
                if(effect!=null)drawEmotion(canvas,data,effect,(t-cue.start)/1000f,cue.fraction(t));
            }
            canvas.restore();
        }
        if(held)return;
        if(t<duration)postInvalidateOnAnimation();
        else if(duration>0){
            duration=0;
            sheets.keySet().removeIf(id->!visible(id));
        }
    }

    private void drawEmotion(Canvas canvas,Portrait actor,Sheet effect,float seconds,float progress){
        canvas.save();
        if(actor.emotion!=null)canvas.translate(actor.emotion.x,-actor.emotion.y);
        if(actor.zoom!=null)canvas.scale(actor.zoom.sx,actor.zoom.sy);
        int alpha=paint.getAlpha();
        float opacity=effect.data.animated>0?1:Math.min(1,Math.min(progress*10,(1-progress)*6));
        for(Portrait.Part part:effect.data.parts){
            float visibility=opacity;
            canvas.save();
            for(Portrait.Layout node:part.path){
                EmotionClip.Channels c=node.animation;
                if(c==null){
                    canvas.translate(node.x,-node.y);
                    canvas.rotate(-node.angle);
                    canvas.scale(node.sx,node.sy);
                }else{
                    visibility*=c.opacity(seconds);
                    canvas.translate(c.x(seconds,node.x),-c.y(seconds,node.y));
                    canvas.rotate(-c.angle(seconds,node.angle));
                    canvas.scale(c.sx(seconds,node.sx),c.sy(seconds,node.sy));
                }
            }
            paint.setAlpha(Math.round(alpha*Math.max(0,Math.min(1,visibility))));
            Portrait.Layout l=part.path.get(part.path.size()-1);
            float left=-l.w*l.px,top=-l.h*(1-l.py);
            effect.draw(canvas,paint,part.sprite,new RectF(left,top,left+l.w,top+l.h));
            canvas.restore();
        }
        paint.setAlpha(alpha);
        canvas.restore();
    }

    private void overlay(Canvas canvas,Sheet sheet,
            Portrait.Sprite sprite,Portrait.Layout layout){
        if(layout==null||sprite==null)return;
        canvas.save();
        canvas.translate(layout.x,-layout.y);
        canvas.scale(layout.sx,layout.sy);
        float left=-layout.w/2+sprite.dx,bottom=layout.h/2-sprite.dy;
        sheet.draw(canvas,paint,sprite,new RectF(left,bottom-sprite.h,left+sprite.w,bottom));
        canvas.restore();
    }
}
