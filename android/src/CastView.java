package org.dotabyss.player;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import android.util.Log;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.Executor;

final class CastView extends View {
    private final Map<String,Sheet> sheets=new HashMap<>();
    private final Set<String> pending=new HashSet<>();
    private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
    private Collection<Dialogue.Actor> actors=Collections.emptyList();

    CastView(Context context){super(context);}

    private boolean visible(String id){
        for(Dialogue.Actor actor:actors)if(actor.alpha>0 && actor.id.equals(id))return true;
        return false;
    }
    void show(Dialogue.Scene scene,File home,Executor worker){
        actors=scene.actors.values();
        sheets.keySet().removeIf(id->!visible(id));
        for(Dialogue.Actor actor:actors){
            String id=actor.id;
            if(actor.alpha<=0||sheets.containsKey(id)||!pending.add(id))continue;
            worker.execute(()->{
                try{
                    Sheet sheet=new Sheet(new File(home,"charastand"+id+".bundle"));
                    post(()->{
                        pending.remove(id);
                        if(visible(id)){sheets.put(id,sheet);invalidate();}
                        else sheet.image.recycle();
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
        final Bitmap image;
        Sheet(File file)throws IOException{
            data=new Portrait(Files.readAllBytes(file.toPath()));
            Media.Texture texture=new Media.Texture(data.texture);
            byte[] raw=new byte[texture.size()];
            data.stream.position(texture.offset);
            data.stream.get(raw);
            data.stream=data.texture=null;
            image=texture.decode(raw);
        }
        void draw(Canvas canvas,Paint paint,Portrait.Sprite sprite,RectF dst){
            int top=image.getHeight()-sprite.y-sprite.h;
            Rect src=new Rect(sprite.x,top,sprite.x+sprite.w,top+sprite.h);
            canvas.drawBitmap(image,src,dst,paint);
        }
    }
    @Override protected void onDraw(Canvas canvas){
        float unit=getHeight()/2048f;
        for(Dialogue.Actor actor:actors){
            Sheet sheet=sheets.get(actor.id);
            if(sheet==null||actor.alpha<=0)continue;
            Portrait data=sheet.data;
            Portrait.Layout b=data.body,f=data.face;
            Portrait.Sprite body=data.sprites.get("body");
            canvas.save();
            canvas.translate(getWidth()/2f+actor.x*unit,getHeight()/2f-actor.y*unit);
            canvas.scale(unit*actor.scale,unit*actor.scale);
            canvas.translate(b.x,-b.y);
            canvas.scale(b.sx,b.sy);
            paint.setAlpha(Math.round(actor.alpha*255));
            sheet.draw(canvas,paint,body,new RectF(-b.w/2,-b.h/2,b.w/2,b.h/2));
            String key=actor.closed && data.sprites.containsKey("closed")?"closed":actor.face;
            Portrait.Sprite face=data.sprites.getOrDefault(key,data.sprites.get("normal"));
            if(f!=null && face!=null && face.texture==body.texture){
                float x=f.x-f.w/2+face.dx,y=-f.y+f.h/2-face.dy;
                sheet.draw(canvas,paint,face,new RectF(x,y-face.h,x+face.w,y));
            }
            canvas.restore();
            Log.d("AbyssPlayer","Draw "+actor.id+" "+key+" "+body.w+"x"+body.h);
        }
    }
}
