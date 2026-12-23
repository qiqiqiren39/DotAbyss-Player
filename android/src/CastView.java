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
    private long started;
    private int duration;
    private Collection<Dialogue.Actor> actors=Collections.emptyList();

    CastView(Context context){super(context);}

    private boolean visible(String id){
        for(Dialogue.Actor actor:actors)if(needed(actor) && actor.id.equals(id))return true;
        return false;
    }
    private boolean needed(Dialogue.Actor actor){
        return actor.alpha>0 || (duration>0 && actor.fade!=null && actor.fade.from>0);
    }
    void show(Dialogue.Scene scene,File home,Executor worker,boolean animate){
        started=SystemClock.uptimeMillis();
        duration=0;
        if(animate)for(Dialogue.Actor actor:scene.actors.values())duration=Math.max(duration,actor.end());
        actors=scene.actors.values();
        sheets.keySet().removeIf(id->!visible(id));
        for(Dialogue.Actor actor:actors){
            String id=actor.id;
            if(!needed(actor)||sheets.containsKey(id)||!pending.add(id))continue;
            worker.execute(()->{
                try{
                    Sheet sheet=new Sheet(new File(home,"charastand"+id+".bundle"));
                    post(()->{
                        pending.remove(id);
                        if(visible(id)){sheets.put(id,sheet);invalidate();}
                        else sheet.images.values().forEach(Bitmap::recycle);
                    });
                }catch(IOException|RuntimeException e){
                    post(()->{pending.remove(id);sheets.put(id,null);});
                    Log.w("AbyssPlayer","Portrait unavailable "+id,e);
                }
            });
        }
        invalidate();
    }
    private static final class Sheet {
        final Portrait data;
        final Map<Long,Bitmap> images=new HashMap<>();
        Sheet(File file)throws IOException{
            data=new Portrait(Files.readAllBytes(file.toPath()));
            long remaining=8L*1024*1024;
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
        long t=duration==0?Long.MAX_VALUE:SystemClock.uptimeMillis()-started;
        for(Dialogue.Actor actor:actors){
            Sheet sheet=sheets.get(actor.id);
            float alpha=Tween.value(actor.fade,actor.alpha,t);
            if(sheet==null||alpha<=0)continue;
            float x=Tween.value(actor.horizontal,actor.x,t);
            float y=Tween.value(actor.vertical,actor.y,t);
            float scale=Tween.value(actor.zoom,actor.scale,t);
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
            Portrait.Layout b=data.body,f=data.face;
            Portrait.Sprite body=data.sprites.get("body");
            canvas.save();
            canvas.translate(getWidth()/2f+x*unit,getHeight()/2f-y*unit);
            canvas.scale(unit*scale,unit*scale);
            canvas.save();
            canvas.translate(b.x,-b.y);
            canvas.scale(b.sx,b.sy);
            paint.setAlpha(Math.round(alpha*255));
            sheet.draw(canvas,paint,body,new RectF(-b.w/2,-b.h/2,b.w/2,b.h/2));
            String key=actor.closed && data.sprites.containsKey("closed")?"closed":actor.face;
            Portrait.Sprite face=data.sprites.getOrDefault(key,data.sprites.get("normal"));
            overlay(canvas,sheet,face,f);
            canvas.restore();
            overlay(canvas,sheet,data.sprites.get(actor.pose),data.front);
            canvas.restore();
        }
        if(t<duration)postInvalidateOnAnimation();
        else if(duration>0){
            duration=0;
            sheets.keySet().removeIf(id->!visible(id));
        }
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
