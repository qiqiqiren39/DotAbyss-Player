package org.dotabyss.player;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.text.method.ScrollingMovementMethod;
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
    private int waitIndex=-1;
    private final Runnable endWait=()->playInterval(waitIndex+1);
    private String key;
    private Stage stage;
    private WebView web;
    private Media media;
    private Soundtrack soundtrack;
    private ImageView backdrop;
    private CastView cast;
    private File home;
    private volatile String background="";

    private void present(Dialogue.Pose pose,boolean animate){
        if(ready&&!failed)stage.show(pose);
        if(audible&&resumed)soundtrack.show(pose.scene);
        else soundtrack.stop();
        cast.show(pose.scene,home,worker,animate);
        String name=pose.scene.background;
        if(name.equals(background))return;
        background=name;
        backdrop.setImageDrawable(null);
        if(name.isEmpty())return;
        worker.execute(()->{
            if(!name.equals(background))return;
            try{
                Media.Texture texture=new Media.Texture(new File(home,name+".tex"));
                android.graphics.Bitmap bitmap=texture.bitmap(new File(home,name+".resS"));
                runOnUiThread(()->{
                    if(isDestroyed()||!name.equals(background)){bitmap.recycle();return;}
                    backdrop.setImageBitmap(bitmap);
                    Log.i("AbyssPlayer","Background "+texture.width+"x"+texture.height);
                });
            }catch(IOException|RuntimeException e){Log.w("AbyssPlayer","Background unavailable");}
        });
    }
    private TextView speaker,text,notice;
    private Button prev,next,auto,sound,framing;
    private enum Framing {
        NATIVE("原生","native"), FIT("完整","fit");
        final String label,mode;
        Framing(String label,String mode){this.label=label;this.mode=mode;}
    }
    private Framing framingMode=Framing.NATIVE;
    private SeekBar progress;
    private LinearLayout panel;
    private boolean running,audible,resumed,ready,failed,loading;
    private final Runnable loadTimeout=()->finishLoading(false);

    private void finishLoading(boolean success){
        if(!loading || isDestroyed() || isFinishing())return;
        web.removeCallbacks(loadTimeout);
        loading=false;
        failed=!success;
        if(failed)framing.setVisibility(View.GONE);
        show(position);
    }

    private int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}

    private TextView label(LinearLayout parent,int size,int color){
        TextView v=new TextView(this);
        v.setTextSize(size);v.setTextColor(color);
        parent.addView(v,new LinearLayout.LayoutParams(-1,-2));
        return v;
    }

    private Button button(LinearLayout parent,String name,Runnable action){
        Button b=new Button(this,null,android.R.attr.borderlessButtonStyle);
        b.setText(name);b.setTextSize(14);b.setPadding(0,0,0,0);
        b.setTextColor(0xffffe0a1);
        b.setMinWidth(0);b.setMinimumWidth(0);
        b.setOnClickListener(v->action.run());
        parent.addView(b,new LinearLayout.LayoutParams(0,dp(48),1));
        return b;
    }

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        home=new File(getFilesDir(),getIntent().getBooleanExtra("previous",false)?"previous":"current");
        FrameLayout frame=new FrameLayout(this);
        frame.setBackgroundColor(0xff111621);
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        backdrop=new ImageView(this);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        frame.addView(backdrop);
        cast=new CastView(this);
        frame.addView(cast);
        web=new WebView(this);
        frame.addView(web);
        View advance=new View(this);
        advance.setContentDescription("继续阅读");
        advance.setOnClickListener(v->{
            if(panel.getVisibility()==View.VISIBLE)move(1);
            else panel.setVisibility(View.VISIBLE);
        });
        advance.setOnLongClickListener(v->{
            if(lines==null||loading)return false;
            panel.setVisibility(panel.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE);
            return true;
        });
        frame.addView(advance);
        panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0x00150d25,0x99150d25,0xe6100b20,0xff080711}));
        panel.setOnClickListener(v->move(1));
        frame.addView(panel,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        speaker=label(panel,15,0xffffe0a1);
        speaker.setLetterSpacing(.08f);
        speaker.setShadowLayer(dp(4),0,1,0xff090514);
        text=label(panel,16,0xfffffaf3);
        text.setMinLines(2);
        text.setLineSpacing(dp(3),1);
        text.setShadowLayer(dp(4),0,1,0xff090514);
        text.setMovementMethod(ScrollingMovementMethod.getInstance());
        text.setVerticalScrollBarEnabled(true);
        text.setOnClickListener(v->move(1));
        frame.setOnApplyWindowInsetsListener((v,w)->{
            // Keep the canvas edge to edge; only controls avoid cutouts and gestures.
            int side=dp(12),bottom=0;
            if(w.getDisplayCutout()!=null){
                DisplayCutout cut=w.getDisplayCutout();
                side=Math.max(side,Math.max(cut.getSafeInsetLeft(),cut.getSafeInsetRight()));
                bottom=cut.getSafeInsetBottom();
            }
            panel.setPadding(side,dp(24),side,Math.max(bottom,w.getMandatorySystemGestureInsets().bottom));
            return w;
        });
        frame.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(r-l==or-ol&&b-t==ob-ot)return;
            float unit=Math.min((r-l)/1920f,(b-t)/1080f);
            int gutter=Math.max(dp(8),Math.round(((r-l)-Math.min(dp(840),1728*unit))/2)-panel.getPaddingLeft());
            speaker.setPadding(gutter,0,gutter,0);
            text.setPadding(gutter,0,gutter,0);
            text.setMaxHeight(Math.max(2*text.getLineHeight(),(b-t)/3));
        });
        LinearLayout bar=new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        panel.addView(bar);
        button(bar,"返回",this::finish);
        prev=button(bar,"上句",()->move(-1));
        progress=new SeekBar(this);
        progress.setContentDescription("剧情进度");
        android.content.res.ColorStateList gold=android.content.res.ColorStateList.valueOf(0xffefcc88);
        progress.setProgressTintList(gold);
        progress.setThumbTintList(gold);
        bar.addView(progress,new LinearLayout.LayoutParams(0,dp(48),3));
        notice=label(bar,12,0xffe3dce9);
        notice.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1.7f));
        notice.setGravity(Gravity.CENTER);
        notice.setText("读取中…");
        progress.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar b){pause();soundtrack.stop();}
            public void onProgressChanged(SeekBar b,int p,boolean user){
                if(user && lines!=null)notice.setText("跳至 "+(p+1)+" / "+lines.size());
            }
            public void onStopTrackingTouch(SeekBar b){if(lines!=null)show(b.getProgress());}
        });
        String savedMode=getPreferences(0).getString("framing","native");
        for(Framing value:Framing.values())if(value.mode.equals(savedMode))framingMode=value;
        framing=button(bar,framingMode.label,()->{
            Framing[] choices=Framing.values();
            framingMode=choices[(framingMode.ordinal()+1)%choices.length];
            framing.setText(framingMode.label);
            stage.setFrameMode(framingMode.mode);
            getPreferences(0).edit().putString("framing",framingMode.mode).apply();
        });
        framing.setVisibility(View.GONE);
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
        stage=new Stage(web,home,()->finishLoading(true),loadTimeout);
        media=new Media(home,"voice");
        soundtrack=new Soundtrack(home,this);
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
                if(ready){
                    framing.setVisibility(View.VISIBLE);
                    stage.setFrameMode(framingMode.mode);
                    loading=true;
                    web.postDelayed(loadTimeout,15000);
                    stage.start();
                }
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
        if(delta<0 || position+delta>=lines.size())soundtrack.stop();
        if(waitIndex>=0){
            if(delta<0)show(position);
            else if(lines.get(position+1).before.get(waitIndex).skippable)endWait.run();
            return;
        }
        if(position+delta>=lines.size()){pause();show(0);}
        else if(delta==1&&!loading&&!lines.get(position+1).before.isEmpty()){
            media.stop();
            playInterval(0);
        }
        else if(position+delta>=0)show(position+delta,delta==1);
    }

    private void playInterval(int index){
        timer.removeCallbacksAndMessages(null);
        List<Dialogue.Wait> waits=lines.get(position+1).before;
        if(index>=waits.size()){show(position+1,true);return;}
        waitIndex=index;
        Dialogue.Wait wait=waits.get(index);
        prev.setEnabled(true);
        next.setText(wait.skippable?"跳过":"等待");
        next.setEnabled(wait.skippable);
        notice.setText(wait.skippable?"轻点跳过":"剧情过渡中");
        if(ready&&!failed){
            web.setVisibility(wait.pose.visible?View.VISIBLE:View.INVISIBLE);
        }
        present(wait.pose,true);
        Log.i("AbyssPlayer","Wait "+wait.ms+" ms before line "+(position+2));
        timer.postDelayed(endWait,wait.ms);
    }

    private void show(int i){show(i,false);}

    private void show(int i,boolean animate){
        waitIndex=-1;
        next.setEnabled(true);
        position=i;
        Dialogue line=lines.get(i);
        speaker.setVisibility(line.speaker.isEmpty()?View.GONE:View.VISIBLE);
        speaker.setText(line.speaker.isEmpty()?"":"✦  "+line.speaker);
        text.setText(line.text);
        text.scrollTo(0,0);
        String count=(i+1)+" / "+lines.size();
        notice.setText(count+(failed?"   ·   模型不可用":""));
        if(!ready||failed||!line.pose.visible||i+1==lines.size())panel.setVisibility(View.VISIBLE);
        progress.setProgress(i);
        prev.setEnabled(i>0);
        next.setText(i+1==lines.size()?"重读":"下句");
        getPreferences(0).edit().putInt(key,i).apply();
        web.setVisibility(ready&&!failed&&line.pose.visible?View.VISIBLE:View.INVISIBLE);
        if(loading){
            notice.setText(count+"   ·   模型加载中");
            return;
        }
        present(line.pose,animate);
        if(audible && resumed)media.play(line.voice,this,1,()->notice.setText(count+"   ·   该句语音不可用"));
        else media.stop();
        schedule();
    }

    private void schedule(){
        if(waitIndex>=0)return;
        timer.removeCallbacksAndMessages(null);
        if(!running||loading)return;
        if(position+1==lines.size()){pause();return;}
        Dialogue line=lines.get(position);
        long reading=Math.max(3000,line.text.length()*180L);
        for(Dialogue.Actor actor:line.pose.scene.actors.values())reading=Math.max(reading,actor.end()+500L);
        if(!line.pose.steps.isEmpty())reading=Math.max(reading,line.pose.steps.lastKey()+500L);
        timer.postDelayed(this::advanceWhenReady,reading);
    }

    private void advanceWhenReady(){
        if(!running||!resumed)return;
        long wait=media.remainingVoiceMs();
        if(wait==0)move(1);
        else timer.postDelayed(this::advanceWhenReady,wait<0?150:wait);
    }

    private void pause(){
        running=false;auto.setText("自动");
        if(waitIndex>=0)show(position);
        timer.removeCallbacksAndMessages(null);
    }

    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(!focused)return;
        if(Build.VERSION.SDK_INT>=30){
            WindowInsetsController bars=getWindow().getInsetsController();
            if(bars!=null){
                bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                bars.hide(WindowInsets.Type.systemBars());
            }
        }else{
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                |View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                |View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                |View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }

    @Override public void onResume(){
        super.onResume();resumed=true;web.onResume();
    }

    @Override public void onPause(){
        resumed=false;pause();media.stop();soundtrack.stop();web.onPause();super.onPause();
    }

    @Override public void onDestroy(){
        web.removeCallbacks(loadTimeout);
        worker.shutdownNow();media.close();soundtrack.close();
        ((ViewGroup)web.getParent()).removeView(web);web.destroy();super.onDestroy();
    }
}
