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
        private volatile float level=1,userGain=1;
        private volatile Scenery.Track envelope=new Scenery.Track(1);
        private volatile long envelopeStart;
        private volatile long stopping;
        private volatile int fade;
        private String tag="";

        void play(File file,Dialogue.Sound sound,boolean repeat){
            int token=++generation;
            tag=sound.tag;stopping=0;
            envelope=new Scenery.Track(repeat?1:sound.volume);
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
                    track.setVolume(sound.fade==0?envelope.target*level*userGain:0);
                    long started=SystemClock.uptimeMillis();
                    track.play();
                    byte[] chunk=new byte[8192];
                    long bytes=0;
                    while(token==generation){
                        long now=SystemClock.uptimeMillis(),stop=stopping;
                        float gain=sound.fade==0?1:Math.min(1,(now-started)/(float)sound.fade);
                        if(stop!=0){
                            if(now-stop>=fade)return;
                            gain*=1-(now-stop)/(float)fade;
                        }
                        track.setVolume(envelope.at(now-envelopeStart)*gain*level*userGain);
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
        void fadeTo(float value,int ms){
            long now=SystemClock.uptimeMillis();
            float from=envelope.at(now-envelopeStart);
            envelopeStart=now;
            envelope=new Scenery.Track(from).to(value,ms,0,"linear");
        }
        void stop(int ms){
            if(ms<=0)stop();
            else{fade=ms;stopping=SystemClock.uptimeMillis();}
        }
        void stop(){generation++;tag="";}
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
    private float ambientGain=1,ambientVolume=1;

    Soundtrack(File home,Activity activity){
        this.home=home;
        this.activity=activity;
        ambient=new Media(home,"bgv");
    }

    private final Map<String,Object> tags=new HashMap<>();
    private final Object volumeToken=new Object();

    void levels(float bg,float se,float bgvGain){
        music.userGain=bg;
        for(Channel channel:effects)channel.userGain=se;
        ambientGain=bgvGain;
        ambient.level(ambientGain*ambientVolume);
    }
    void cancelPending(){
        for(Object token:tags.values())timer.removeCallbacksAndMessages(token);
        tags.clear();
    }

    private void adjust(Dialogue.Scene scene,long start){
        long elapsed=start==0?Long.MAX_VALUE:SystemClock.uptimeMillis()-start;
        music.level=scene.musicLevel.at(elapsed);
        ambientVolume=scene.ambientLevel.at(elapsed);
        ambient.level(ambientGain*ambientVolume);
        for(Channel channel:effects)channel.level=scene.effectLevel.at(elapsed);
        int end=Math.max(scene.musicLevel.end(),Math.max(scene.ambientLevel.end(),scene.effectLevel.end()));
        if(elapsed<end)timer.postDelayed(()->adjust(scene,start),volumeToken,40);
    }
    void show(Dialogue.Scene scene,boolean animate){
        timer.removeCallbacksAndMessages(volumeToken);
        adjust(scene,animate?SystemClock.uptimeMillis():0);
        if(bgm!=scene.music){
            bgm=scene.music;
            if(bgm==null)music.stop(animate?scene.musicFade:0);
            else music.play(new File(home,bgm.cue+".awb"),bgm,true);
        }
        if(bgv!=scene.ambient){
            bgv=scene.ambient;
            if(bgv==null)ambient.stop();
            else ambient.play(bgv.cue,activity,1,()->Log.w("AbyssPlayer","BGV unavailable"));
        }
        if(!animate)return;
        for(Dialogue.Sound sound:scene.effects){
            if(sound.cue.isEmpty()){
                if(sound.volume>=0){
                    Object token=tags.computeIfAbsent(sound.tag,k->new Object());
                    timer.postDelayed(()->{
                        for(Channel effect:effects)if(Dialogue.Scene.matches(sound.tag,effect.tag))
                            effect.fadeTo(sound.volume,sound.fade);
                    },token,sound.delay);
                    continue;
                }
                if(sound.tag.isEmpty()||sound.tag.equalsIgnoreCase("all")){
                    cancelPending();
                }else{
                    Object token=tags.remove(sound.tag);
                    if(token!=null)timer.removeCallbacksAndMessages(token);
                }
                for(Channel effect:effects)
                    if(Dialogue.Scene.matches(sound.tag,effect.tag))effect.stop(sound.fade);
                continue;
            }
            Object token=tags.computeIfAbsent(sound.tag,k->new Object());
            timer.postDelayed(()->{
                Channel channel=effects[cursor];
                cursor=(cursor+1)%effects.length;
                channel.play(new File(home,sound.cue+".acb"),sound,false);
            },token,sound.delay);
        }
    }

    void stop(){
        timer.removeCallbacksAndMessages(null);
        tags.clear();bgm=bgv=null;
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
