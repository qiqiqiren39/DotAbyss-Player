package org.dotabyss.player;

import android.graphics.Bitmap;
import android.media.*;
import android.util.Log;
import java.io.*;
import java.nio.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

final class Media {
    static { System.loadLibrary("abyss"); }
    private static native int[] crunched(byte[] data,int w,int h,boolean alpha);
    private static native int[] astc(byte[] data, int w, int h, int block);
    private static native String[] names(String path);
    private static native byte[] pcm(String path, int index);
    private static final Pattern CUE=Pattern.compile("(?:vc|bgv)_\\d+_\\d+_\\d+(?:_[a-zA-Z0-9]+)*");
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Map<String,Integer> index=new HashMap<>();
    private final String bank;
    private volatile int generation;
    private AudioTrack track;
    private float gain=1,base=1;
    private Stage stage;
    void link(Stage stage){this.stage=stage;}
    void level(float value){
        gain=value;
        if(track!=null)track.setVolume(base*gain);
    }

    // Peak-normalized RMS in 50 ms buckets. Only the envelope is sent to the model.
    private static int[] envelope(byte[] data){
        ByteBuffer pcm=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int size=pcm.getInt()*pcm.getInt()/20;
        if(size<=0||size>19200)return new int[0];
        int[] values=new int[(pcm.remaining()/2+size-1)/size];
        int peak=1500;
        for(int i=0;i<values.length;i++){
            long power=0;
            int n=Math.min(size,pcm.remaining()/2);
            for(int j=0;j<n;j++){int v=pcm.getShort();power+=v*v;}
            values[i]=(int)Math.sqrt(power/(double)n);
            peak=Math.max(peak,values[i]);
        }
        for(int i=0;i<values.length;i++)
            values[i]=Math.min(100,Math.max(0,values[i]-100)*160/peak);
        return values;
    }
    private boolean decoding;
    private long voiceEnd;

    long remainingVoiceMs(){
        return decoding ? -1 : Math.max(0,voiceEnd-android.os.SystemClock.uptimeMillis());
    }
    private boolean indexed;
    private String cachedCue;
    private byte[] cachedData;

    Media(File folder,String name) { bank=new File(folder,name+".acb").getPath(); }

    void stop(){
        generation++;
        if(stage!=null&&track!=null)stage.silence();
        decoding=false;
        voiceEnd=0;
        if(track!=null){
            track.release();
            track=null;
        }
    }

    void close(){stop();worker.shutdownNow();}

    private byte[] decode(String cue){
            if(cue.equals(cachedCue))return cachedData;
            if(!indexed){
                String[] ids=names(bank);
                if(ids!=null)for(int i=0;i<ids.length;i++){
                    Matcher m=CUE.matcher(ids[i]);
                    while(m.find())index.put(m.group(),i+1);
                }
                indexed=true;
                Log.i("AbyssPlayer",new File(bank).getName()+" cues: "+index.size());
            }
            Integer id=index.get(cue);
            cachedCue=cue;
            cachedData=id==null?null:pcm(bank,id);
            Log.i("AbyssPlayer","Decoded bytes: "+(cachedData==null?0:cachedData.length-8));
            return cachedData;
    }

    void prepare(String cue){
        worker.execute(()->decode(cue));
    }

    void play(String cue, android.app.Activity activity, float volume, Runnable failed){
        stop();
        if(cue.isEmpty())return;
        base=volume;
        decoding=true;
        Stage linked=stage;
        int token=generation;
        worker.execute(()->{
            if(token!=generation)return;
            byte[] decoded;
            try{decoded=decode(cue);}catch(RuntimeException e){decoded=null;}
            byte[] data=decoded;
            int[] mouth=linked!=null&&data!=null&&data.length>8?envelope(data):null;
            activity.runOnUiThread(()->{
                if(token!=generation)return;
                decoding=false;
                if(data==null){failed.run();return;}
                try {
                    ByteBuffer header=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
                    AudioFormat format=new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(header.getInt()).setChannelMask(header.getInt()==1?
                            AudioFormat.CHANNEL_OUT_MONO:AudioFormat.CHANNEL_OUT_STEREO).build();
                    track=new AudioTrack.Builder().setAudioFormat(format)
                        .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(data.length-8)
                        .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).build();
                    if(track.write(data,8,data.length-8)!=data.length-8)throw new IllegalStateException();
                    track.setVolume(volume*gain);
                    track.play();
                    if(mouth!=null&&linked==stage)linked.speak(cue,mouth);
                    long frames=(data.length-8)/(2L*format.getChannelCount());
                    long duration=frames*1000L/format.getSampleRate();
                    voiceEnd=android.os.SystemClock.uptimeMillis()+duration+350;
                    Log.i("AbyssPlayer",new File(bank).getName()+" playing: "+duration+" ms");
                } catch(RuntimeException e){stop();failed.run();}
            });
        });
    }

    static final class Texture {
        final int width,height,block,offset,format,packed;
        final String name;
        Texture(File file)throws IOException{
            this(ByteBuffer.wrap(Files.readAllBytes(file.toPath())).order(ByteOrder.LITTLE_ENDIAN));
        }
        Texture(ByteBuffer b)throws IOException{
            name=new String(UnityBundle.field(b),java.nio.charset.StandardCharsets.UTF_8);
            UnityBundle.align(b,4);
            int p=b.position();
            width=b.getInt(p+4);height=b.getInt(p+8);
            format=b.getInt(p+20);
            int fmt=format;
            UnityBundle.check(((fmt>=48 && fmt<=53)||fmt==64||fmt==65) && width>0 && height>0 && width<=4096 && height<=4096);
            block=fmt>=64?0:new int[]{4,5,6,8,10,12}[fmt-48];
            packed=b.getInt(p+100);
            UnityBundle.check(packed>0 && packed<=UnityBundle.LIMIT);
            offset=Math.toIntExact(b.getLong(p+92));
        }
        Bitmap decode(byte[] raw)throws IOException{
            int[] pixels=block==0?crunched(raw,width,height,format==65):astc(raw,width,height,block);
            UnityBundle.check(pixels!=null);
            return Bitmap.createBitmap(pixels,(height-1)*width,-width,width,height,Bitmap.Config.ARGB_8888);
        }
        int size(){return block==0?packed:((width+block-1)/block)*((height+block-1)/block)*16;}
        Bitmap bitmap(File file)throws IOException{
            int size=size();
            byte[] raw=new byte[size];
            try(RandomAccessFile f=new RandomAccessFile(file,"r")){
                f.seek(offset);f.readFully(raw);
            }
            return decode(raw);
        }
        synchronized byte[] png(File home)throws IOException{
            Bitmap bitmap=bitmap(new File(home,"prefab.resS"));
            try{
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                UnityBundle.check(bitmap.compress(Bitmap.CompressFormat.PNG,100,out));
                return out.toByteArray();
            }finally{bitmap.recycle();}
        }
    }
}
