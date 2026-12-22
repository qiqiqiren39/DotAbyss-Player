package org.dotabyss.player;

import android.app.Activity;
import android.os.*;
import android.view.*;
import android.widget.*;
import android.webkit.WebView;
import android.util.Log;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;

public final class Player extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler timer=new Handler(Looper.getMainLooper());
    private List<Dialogue> lines;
    private int position;
    private String key;
    private Stage stage;
    private WebView web;
    private Media media;
    private TextView speaker,text,notice;
    private Button prev,next,auto,sound;
    private SeekBar progress;
    private LinearLayout panel;
    private boolean running,audible,resumed,ready,failed;
    private int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}

    private TextView label(LinearLayout parent,int size,int color){
        TextView v=new TextView(this);
        v.setTextSize(size);v.setTextColor(color);
        parent.addView(v,new LinearLayout.LayoutParams(-1,-2));
        return v;
    }

    private Button button(LinearLayout parent,String name,Runnable action){
        Button b=new Button(this);
        b.setText(name);b.setTextSize(14);b.setPadding(0,0,0,0);
        b.setOnClickListener(v->action.run());
        parent.addView(b,new LinearLayout.LayoutParams(0,dp(48),1));
        return b;
    }

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        File home=new File(getFilesDir(),getIntent().getBooleanExtra("previous",false)?"previous":"current");
        FrameLayout frame=new FrameLayout(this);
        frame.setBackgroundColor(0xff111621);
        frame.setOnApplyWindowInsetsListener((v,w)->{
            v.setPadding(w.getSystemWindowInsetLeft(),w.getSystemWindowInsetTop(),
                w.getSystemWindowInsetRight(),w.getSystemWindowInsetBottom());return w;
        });
        web=new WebView(this);
        frame.addView(web);
        View advance=new View(this);
        advance.setContentDescription("继续阅读");
        advance.setOnClickListener(v->{
            if(panel.getVisibility()==View.VISIBLE)move(1);
            else panel.setVisibility(View.VISIBLE);
        });
        advance.setOnLongClickListener(v->{
            if(lines==null||!ready||failed||!web.isShown())return false;
            panel.setVisibility(panel.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE);
            return true;
        });
        frame.addView(advance);
        panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(16),dp(8),dp(16),dp(6));
        panel.setBackgroundColor(0xd9111621);
        panel.setOnClickListener(v->move(1));
        frame.addView(panel,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        notice=label(panel,12,0xffa7becb);
        notice.setText("正在读取剧情…");
        speaker=label(panel,16,0xffedc68c);
        text=label(panel,18,0xfff4efe7);
        text.setMinLines(2);
        text.setLineSpacing(dp(3),1);
        progress=new SeekBar(this);
        panel.addView(progress,new LinearLayout.LayoutParams(-1,dp(36)));
        progress.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar b){pause();}
            public void onProgressChanged(SeekBar b,int p,boolean user){
                if(user && lines!=null)notice.setText("跳至 "+(p+1)+" / "+lines.size());
            }
            public void onStopTrackingTouch(SeekBar b){if(lines!=null)show(b.getProgress());}
        });
        LinearLayout bar=new LinearLayout(this);panel.addView(bar);
        button(bar,"返回",this::finish);
        prev=button(bar,"上句",()->move(-1));
        audible=getPreferences(0).getBoolean("voice",false);
        sound=button(bar,audible?"有声":"静音",()->{
            audible=!audible;
            getPreferences(0).edit().putBoolean("voice",audible).apply();
            sound.setText(audible?"有声":"静音");
            if(lines!=null)show(position);
        });
        auto=button(bar,"自动",()->{
            if(running)pause();
            else if(lines!=null){running=true;auto.setText("暂停");schedule();}
        });
        next=button(bar,"下句",()->move(1));
        setContentView(frame);
        stage=new Stage(web,home,()->{
            panel.setVisibility(View.VISIBLE);
            failed=true;web.setVisibility(View.INVISIBLE);
            notice.setText("模型暂不可用 · 文字模式");
        });
        media=new Media(home);
        worker.execute(()->read(home));
    }

    private void read(File home){
        try{
            String id=new String(Files.readAllBytes(new File(home,"info.txt").toPath()),"UTF-8").split(" ")[0];
            List<Dialogue> script=Dialogue.parse(new String(Files.readAllBytes(new File(home,"story.txt").toPath()),"UTF-8"));
            if(script.isEmpty())throw new IOException();
            boolean model=new File(home,"model.moc3").exists();
            if(model)try{stage.prepare();}catch(Exception e){
                model=false;Log.w("AbyssPlayer","Model: "+e.getClass().getSimpleName());
            }
            boolean available=model;
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing())return;
                lines=script;key="line."+id;
                progress.setMax(lines.size()-1);
                ready=available;
                if(ready)stage.start();
                Log.i("AbyssPlayer","Lines "+lines.size()+" model "+ready);
                int start=Math.min(lines.size()-1,getPreferences(0).getInt(key,0));
                if(new File(home,"voice.acb").isFile()){
                    for(int i=start;i<lines.size();i++){
                        String cue=lines.get(i).voice;
                        if(!cue.isEmpty()){media.prepare(cue);break;}
                    }
                }
                show(start);
            });
        }catch(Exception e){runOnUiThread(()->notice.setText("未能读取对白，请返回重新导入"));}
    }

    private void move(int delta){
        if(lines==null)return;
        if(position+delta>=lines.size()){pause();show(0);}
        else if(position+delta>=0)show(position+delta);
    }

    private void show(int i){
        position=i;
        Dialogue line=lines.get(i);
        speaker.setText(line.speaker);
        text.setText(line.text);
        String count=(i+1)+" / "+lines.size();
        notice.setText(count+(!ready || failed?"   ·   文字模式":line.visible?"   ·   长按画面隐藏对白，轻点恢复":""));
        if(!ready||failed||!line.visible||i+1==lines.size())panel.setVisibility(View.VISIBLE);
        progress.setProgress(i);
        prev.setEnabled(i>0);
        next.setText(i+1==lines.size()?"重读":"下句");
        getPreferences(0).edit().putInt(key,i).apply();
        web.setVisibility(ready&&!failed&&line.visible?View.VISIBLE:View.INVISIBLE);
        if(ready&&!failed)stage.show(line);
        if(audible && resumed)media.play(line.voice,this,()->notice.setText(count+"   ·   该句语音不可用"));
        else media.stop();
        schedule();
    }

    private void schedule(){
        timer.removeCallbacksAndMessages(null);
        if(!running)return;
        if(position+1==lines.size()){pause();return;}
        timer.postDelayed(this::advanceWhenReady,Math.max(3000,lines.get(position).text.length()*180L));
    }

    private void advanceWhenReady(){
        if(!running||!resumed)return;
        long wait=media.remainingVoiceMs();
        if(wait==0)move(1);
        else timer.postDelayed(this::advanceWhenReady,wait<0?150:wait);
    }

    private void pause(){
        running=false;auto.setText("自动");
        timer.removeCallbacksAndMessages(null);
    }

    @Override public void onResume(){
        super.onResume();resumed=true;web.onResume();
    }

    @Override public void onPause(){
        resumed=false;pause();media.stop();web.onPause();super.onPause();
    }

    @Override public void onDestroy(){
        worker.shutdownNow();media.close();
        ((ViewGroup)web.getParent()).removeView(web);web.destroy();super.onDestroy();
    }
}
