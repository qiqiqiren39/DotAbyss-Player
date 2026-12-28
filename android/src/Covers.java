package org.dotabyss.player;

import android.graphics.Bitmap;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.*;
import java.util.concurrent.*;

final class Covers {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final LruCache<File,Bitmap> cache=new LruCache<>(32);
    void invalidate(){cache.evictAll();}
    void close(){worker.shutdownNow();cache.evictAll();}
    void bind(ImageView image,File dir){
        image.setTag(dir);
        Bitmap found=dir==null?null:cache.get(dir);
        image.setImageBitmap(found);
        if(dir==null||found!=null)return;
        image.postDelayed(()->{
            if(worker.isShutdown()||!image.isAttachedToWindow()||image.getTag()!=dir)return;
            worker.execute(()->{
                try{
                    Bitmap bitmap=cache.get(dir);
                    if(bitmap==null){
                        File[] files=dir.listFiles((f,n)->n.startsWith("thumb-")&&n.endsWith(".tex"));
                        if(files==null||files.length==0)return;
                        Media.Texture texture=new Media.Texture(files[0]);
                        if(texture.width>2048||texture.height>2048)return;
                        Bitmap raw=texture.bitmap(new File(dir,"thumb.resS"));
                        int w=Math.min(384,raw.getWidth());
                        bitmap=Bitmap.createScaledBitmap(raw,w,Math.max(1,w*raw.getHeight()/raw.getWidth()),true);
                        if(raw!=bitmap)raw.recycle();
                        cache.put(dir,bitmap);
                        android.util.Log.d("AbyssThumb","Local cover "+bitmap.getWidth()+"x"+bitmap.getHeight());
                    }
                    Bitmap ready=bitmap;
                    image.post(()->{if(image.getTag()==dir)image.setImageBitmap(ready);});
                }catch(IOException|RuntimeException e){android.util.Log.w("AbyssThumb","Cannot read local cover");}
            });
        },100);
    }
}
