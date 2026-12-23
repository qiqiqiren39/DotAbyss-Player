package org.dotabyss.player;

import android.app.Activity;
import android.media.*;
import android.os.*;
import android.util.Log;
import java.io.File;
import java.util.*;
import java.util.concurrent.*;

/** Background channels persist between lines. One-shot effects have bounded polyphony. */
final class Soundtrack {
    static { System.loadLibrary("abyss"); }
    private static native long open(String path,int[] format,boolean repeat);
    private static native int read(long handle,byte[] chunk);
    private static native void release(long handle);

    private static final class Channel {
        private final ExecutorService worker=Executors.newSingleThreadExecutor();
        private volatile int generation;

        void play(File file,Dialogue.Sound sound,boolean repeat){
            int token=++generation;
            worker.execute(()->{
                if(token!=generation||!file.isFile())return;
                int[] format=new int[2];
                long handle=open(file.getPath(),format,repeat);
                if(handle==0){Log.w("AbyssPlayer","Unavailable "+file.getName());return;}
                AudioTrack track=null;
                try{
                    int mask=format[1]==1?AudioFormat.CHANNEL_OUT_MONO:AudioFormat.CHANNEL_OUT_STEREO;
                    int min=AudioTrack.getMinBufferSize(format[0],mask,AudioFormat.ENCODING_PCM_16BIT);
                    if(min<0)return;
                    track=new AudioTrack.Builder().setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(format[0]).setChannelMask(mask).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                        .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                        .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(Math.max(min,8192)).build();
                    track.setVolume(sound.volume);
                    track.play();
                    byte[] chunk=new byte[8192];
                    long bytes=0;
                    while(token==generation){
                        int size=read(handle,chunk);
                        if(size<=0)break;
                        if(token!=generation || track.write(chunk,0,size)!=size)return;
                        if(bytes==0)Log.i("AbyssPlayer","Streaming "+file.getName());
                        bytes+=size;
                    }
                    long deadline=SystemClock.elapsedRealtime()+2000;
                    while(token==generation && SystemClock.elapsedRealtime()<deadline
                            && track.getPlaybackHeadPosition()<bytes/(2*format[1]))
                        SystemClock.sleep(10);
                }catch(RuntimeException e){Log.w("AbyssPlayer","Stream unavailable");}
                finally{
                    if(track!=null)track.release();
                    release(handle);
                }
            });
        }
        void stop(){generation++;}
        void close(){stop();worker.shutdownNow();}
    }

    private final File home;
    private final Activity activity;
    private final Media ambient;
    private final Channel music=new Channel();
    private final Channel[] effects={new Channel(),new Channel(),new Channel()};
    private final Handler timer=new Handler(Looper.getMainLooper());
    private Dialogue.Sound bgm,bgv;
    private int cursor;

    Soundtrack(File home,Activity activity){
        this.home=home;
        this.activity=activity;
        ambient=new Media(home,"bgv");
    }

    void show(Dialogue.Scene scene){
        if(bgm!=scene.music){
            bgm=scene.music;
            if(bgm==null)music.stop();
            else music.play(new File(home,bgm.cue+".awb"),bgm,true);
        }
        if(bgv!=scene.ambient){
            bgv=scene.ambient;
            if(bgv==null)ambient.stop();
            else ambient.play(bgv.cue,activity,bgv.volume,()->Log.w("AbyssPlayer","BGV unavailable"));
        }
        for(Dialogue.Sound sound:scene.effects){
            timer.postDelayed(()->{
                Channel channel=effects[cursor];
                cursor=(cursor+1)%effects.length;
                channel.play(new File(home,sound.cue+".acb"),sound,false);
            },sound.delay);
        }
    }

    void stop(){
        timer.removeCallbacksAndMessages(null);
        bgm=bgv=null;
        ambient.stop();
        music.stop();
        for(Channel effect:effects)effect.stop();
    }

    void close(){
        stop();
        music.close();
        ambient.close();
        for(Channel effect:effects)effect.close();
    }
}
