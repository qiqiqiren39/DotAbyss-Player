package org.dotabyss.player;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.util.Log;
import android.widget.FrameLayout;
import java.io.*;
import java.util.concurrent.Executor;

/** Only scene layers live here. Text and controls never enter a transition snapshot. */
final class SceneView extends FrameLayout {
    private static final int SNAPSHOT_PIXELS=2*1024*1024;
    private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Matrix matrix=new Matrix();
    private final RectF bounds=new RectF();
    private Scenery state=new Scenery();
    private long started;
    private int duration;
    private Bitmap previous;
    private Background image;
    private volatile String requested="";
    private boolean loading;
    private Runnable onReady;

    SceneView(Context context){super(context);}

    private static final class Background {
        final Bitmap sharp,soft;
        final BitmapShader detail,blur;
        Background(Bitmap bitmap){
            sharp=bitmap;
            // Two filtered reductions keep the blur available on Android 10 and 11.
            int w=bitmap.getWidth(),h=bitmap.getHeight();
            Bitmap half=Bitmap.createScaledBitmap(bitmap,Math.max(1,w/4),Math.max(1,h/4),true);
            soft=Bitmap.createScaledBitmap(half,Math.max(1,w/14),Math.max(1,h/14),true);
            if(half!=bitmap && half!=soft)half.recycle();
            detail=new BitmapShader(sharp,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
            blur=new BitmapShader(soft,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
        }
    }

    void show(Dialogue.Scene scene,File home,Executor worker,boolean animate){
        Scenery next=scene.scenery;
        if(!animate || next.mix.at(0)>=1)previous=null;
        else if(next.capture!=state.capture)previous=capture();
        state=next;
        started=SystemClock.uptimeMillis();
        duration=animate?state.end():0;
        onReady=null;
        invalidate();
        String name=scene.background;
        if(name.equals(requested))return;
        requested=name;
        loading=!name.isEmpty();
        image=null;
        if(!loading)return;
        worker.execute(()->{
            if(!name.equals(requested))return;
            Background result=null;
            try{
                Media.Texture texture=new Media.Texture(new File(home,name+".tex"));
                result=new Background(texture.bitmap(new File(home,name+".resS")));
                Log.i("AbyssPlayer","Background "+texture.width+"x"+texture.height);
            }catch(IOException|RuntimeException e){Log.w("AbyssPlayer","Background unavailable");}
            Background loaded=result;
            post(()->{
                if(!name.equals(requested) || !loading)return;
                image=loaded;
                loading=false;
                if(onReady!=null){
                    started=SystemClock.uptimeMillis();
                    Runnable action=onReady;
                    onReady=null;
                    action.run();
                }
                invalidate();
            });
        });
    }
    void whenReady(Runnable action){
        if(loading)onReady=action;else action.run();
    }
    private Bitmap capture(){
        int w=getWidth(),h=getHeight();
        if(w==0||h==0)return null;
        float ratio=Math.min(1,(float)Math.sqrt(SNAPSHOT_PIXELS/((double)w*h)));
        Bitmap shot=Bitmap.createBitmap(Math.max(1,Math.round(w*ratio)),
            Math.max(1,Math.round(h*ratio)),Bitmap.Config.ARGB_8888);
        Canvas target=new Canvas(shot);
        target.scale(ratio,ratio);
        draw(target);
        return shot;
    }

    private void layer(Canvas canvas,Bitmap bitmap,BitmapShader shader,float w,float h,
            float x,float y,float alpha){
        matrix.setScale(w/bitmap.getWidth(),h/bitmap.getHeight());
        matrix.postTranslate(x-w/2,y-h/2);
        shader.setLocalMatrix(matrix);
        paint.setShader(shader);
        paint.setAlpha(Math.round(255*alpha));
        canvas.drawRect(0,0,getWidth(),getHeight(),paint);
        paint.setShader(null);
        paint.setAlpha(255);
    }
    private void backdrop(Canvas canvas,long t,float unit,float zoom,float cx,float cy){
        canvas.drawColor(state.fillAt(t));
        if(image==null)return;
        float blur=state.blur.at(t);
        float base=Math.max(getWidth()/(float)image.sharp.getWidth(),
            getHeight()/(float)image.sharp.getHeight())*zoom*(1+.035f*blur);
        float w=image.sharp.getWidth()*base*state.sx.at(t);
        float h=image.sharp.getHeight()*base*state.sy.at(t);
        float x=cx+state.x.at(t)*unit*zoom,y=cy+state.y.at(t)*unit*zoom;
        if(blur<1)layer(canvas,image.sharp,image.detail,w,h,x,y,1);
        if(blur>0)layer(canvas,image.soft,image.blur,w,h,x,y,blur);
    }

    private final Path rays=new Path();
    private void linework(Canvas canvas){
        if(state.rayCount==0)return;
        rays.rewind();
        for(int i=0;i<state.rayCount;i++){
            double angle=i*2*Math.PI/state.rayCount;
            float x=(float)Math.cos(angle)*getWidth(),y=(float)Math.sin(angle)*getHeight();
            float length=.31f+(i*37%19)*.009f;
            rays.moveTo(x-y*.008f,y+x*.008f);
            rays.lineTo(x*length,y*length);
            rays.lineTo(x+y*.008f,y-x*.008f);
            rays.close();
        }
        canvas.save();
        canvas.translate(getWidth()/2f,getHeight()/2f);
        paint.setColor(state.lineColor);
        canvas.drawPath(rays,paint);
        paint.setColor(Color.WHITE);
        canvas.restore();
    }

    @Override protected void dispatchDraw(Canvas canvas){
        long t=duration==0?Long.MAX_VALUE:onReady!=null?0:SystemClock.uptimeMillis()-started;
        float unit=getHeight()/2048f,zoom=state.zoom.at(t);
        float cx=getWidth()/2f-state.cameraX.at(t)*unit;
        float cy=getHeight()/2f+state.cameraY.at(t)*unit;
        if(state.shake!=null){
            float f=state.shake.shakeFactor(t)*unit;
            cx+=state.shake.x*f;cy-=state.shake.y*f;
        }
        backdrop(canvas,t,unit,zoom,cx,cy);
        canvas.save();
        canvas.translate(cx,cy);
        canvas.scale(zoom,zoom);
        canvas.translate(-getWidth()/2f,-getHeight()/2f);
        super.dispatchDraw(canvas);
        canvas.restore();
        linework(canvas);
        float mix=state.mix.at(t);
        if(mix>=1)previous=null;
        if(previous!=null){
            canvas.save();
            canvas.translate(state.dx*unit*mix,state.dy*unit*mix);
            canvas.scale(1+(state.scaleX-1)*mix,1+(state.scaleY-1)*mix,getWidth()/2f,getHeight()/2f);
            paint.setAlpha(Math.round(255*(1-mix)));
            bounds.set(0,0,getWidth(),getHeight());
            canvas.drawBitmap(previous,null,bounds,paint);
            paint.setAlpha(255);
            canvas.restore();
        }
        int alpha=Math.round(255*state.cover.at(t));
        if(alpha>0)canvas.drawColor((alpha<<24)|(state.color&0xffffff));
        if(t<duration && onReady==null)postInvalidateOnAnimation();
    }
}
