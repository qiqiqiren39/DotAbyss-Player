package org.dotabyss.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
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
    private int waitIndex=-1,target;
    private boolean ended;
    private TextView title;
    private Subtitles subtitles;
    private int language,pace;
    private static final String[] LANG={"日文","中文","双语"};
    private static final int[] SPEED={180,120,250};
    private static final String[] RATE={"标准","快速","慢速"};
    private final Runnable endWait=()->playInterval(waitIndex+1);
    private String key;
    private Stage stage;
    private WebView web;
    private Media media;
    private Soundtrack soundtrack;
    private SceneView sceneView;
    private CastView cast;
    private File home;


    private void present(Dialogue.Pose pose,boolean animate){
        sceneView.show(pose.scene,home,worker,animate);
        web.setVisibility(ready&&!failed&&pose.visible?View.VISIBLE:View.INVISIBLE);
        if(ready&&!failed)stage.show(pose,animate);
        if(audible&&resumed)soundtrack.show(pose.scene,animate);
        else soundtrack.stop();
        cast.show(pose.scene,home,worker,animate);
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
        begin();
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
        sceneView=new SceneView(this);
        frame.addView(sceneView);
        cast=new CastView(this);
        sceneView.addView(cast);
        web=new WebView(this);
        sceneView.addView(web);
        web.setVisibility(View.INVISIBLE);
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
        title=new TextView(this);
        title.setTextSize(24);title.setTextColor(0xffffe0a1);
        title.setShadowLayer(dp(5),0,1,0xff080711);
        title.setGravity(Gravity.CENTER);
        frame.addView(title,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER));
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
            if(!audible){media.stop();soundtrack.stop();}
            else if(lines!=null&&!loading&&!ended){
                Dialogue line=lines.get(position);
                soundtrack.show(waitIndex<0?line.pose.scene:intervals().get(waitIndex).pose.scene,false);
                if(waitIndex<0)media.play(line.voice,this,1,()->notice.setText("语音不可用"));
            }
        });
        auto=button(bar,"自动",()->{
            if(running)pause();
            else if(lines!=null){running=true;auto.setText("暂停");schedule();}
        });
        language=getPreferences(0).getInt("language",1);
        pace=getPreferences(0).getInt("pace",0);
        button(bar,"更多",this::options);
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
            Subtitles dictionary=new Subtitles(this,home,id,getPreferences(0).getString("folder",""));
            boolean available=model;
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing())return;
                subtitles=dictionary;
                lines=script;key="line."+id;
                progress.setMax(lines.size()-1);
                ready=available;
                if(ready){
                    framing.setVisibility(View.VISIBLE);
                    stage.setFrameMode(framingMode.mode);
                    loading=true;
                    web.postDelayed(loadTimeout,15000);
                    web.setVisibility(View.VISIBLE);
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
                position=start;
                if(loading)show(start);else begin();
            });
        }catch(Exception e){runOnUiThread(()->notice.setText("未能读取对白，请返回重新导入"));}
    }

    private void caption(Dialogue line){
        String name=subtitles.name(line,language);
        speaker.setVisibility(name.isEmpty()?View.GONE:View.VISIBLE);
        speaker.setText(name.isEmpty()?"":"✦  "+name);
        text.setVisibility(View.VISIBLE);
        text.setText(subtitles.text(line,language));
        text.scrollTo(0,0);
    }

    private void options(){
        if(lines==null||loading)return;
        pause();
        Dialogue line=lines.get(position);
        String[] items={"字幕："+LANG[language],"自动速度："+RATE[pace],"对白记录","重播本句语音",
            "从头播放","选择 PC 词库文件夹（locale）"};
        new AlertDialog.Builder(this).setItems(items,(dialog,index)->{
            switch(index){
                case 0:
                    new AlertDialog.Builder(this).setSingleChoiceItems(LANG,language,(d,k)->{
                        language=k;
                        getPreferences(0).edit().putInt("language",k).apply();
                        caption(line);
                        if(k!=0&&subtitles.translated(line).equals(line.text))
                            Toast.makeText(this,"本句暂无译文，显示原文",Toast.LENGTH_SHORT).show();
                        d.dismiss();
                    }).show();break;
                case 1:
                    new AlertDialog.Builder(this).setSingleChoiceItems(RATE,pace,(d,k)->{
                        pace=k;getPreferences(0).edit().putInt("pace",k).apply();d.dismiss();
                    }).show();break;
                case 2:
                    String[] history=new String[position+1];
                    for(int i=0;i<history.length;i++){
                        Dialogue entry=lines.get(i);
                        history[i]=(i+1)+"  "+subtitles.name(entry,language)+"\n"+subtitles.text(entry,language);
                    }
                    AlertDialog log=new AlertDialog.Builder(this).setTitle("对白记录 · 点选跳转")
                        .setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,history){
                            @Override public View getView(int index,View recycled,ViewGroup parent){
                                TextView row=(TextView)super.getView(index,recycled,parent);
                                row.setSingleLine(false);
                                row.setTextSize(16);
                                row.getLayoutParams().height=ViewGroup.LayoutParams.WRAP_CONTENT;
                                return row;
                            }
                        },(d,k)->{soundtrack.stop();show(k);}).show();
                    log.getListView().setSelection(position);
                    break;
                case 3:
                    if(line.voice.isEmpty())Toast.makeText(this,"本句没有语音",Toast.LENGTH_SHORT).show();
                    else media.play(line.voice,this,1,()->notice.setText("语音不可用"));
                    break;
                case 4:restart();break;
                case 5:
                    try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),1);}
                    catch(android.content.ActivityNotFoundException e){notice.setText("未找到文件选择器");}
                    break;
            }
        }).show();
    }

    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=1||result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri folder=data.getData();
        String old=getPreferences(0).getString("folder","");
        try{getContentResolver().takePersistableUriPermission(folder,Intent.FLAG_GRANT_READ_URI_PERMISSION);}
        catch(SecurityException e){notice.setText("无法读取词库");return;}
        getPreferences(0).edit().putString("folder",folder.toString()).apply();
        if(!old.isEmpty()&&!old.equals(folder.toString()))try{
            getContentResolver().releasePersistableUriPermission(Uri.parse(old),Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }catch(SecurityException ignored){}
        recreate();
    }

    private void restart(){
        pause();media.stop();soundtrack.stop();
        position=0;begin();
    }
    private void begin(){
        if(position==0&&!lines.get(0).before.isEmpty())transition(0);
        else show(position,position==0);
    }
    private List<Dialogue.Wait> intervals(){
        return target==lines.size()?lines.get(position).ending:lines.get(target).before;
    }
    private void transition(int index){
        media.stop();
        target=index;
        playInterval(0);
    }
    private void move(int delta){
        if(lines==null||loading)return;
        if(waitIndex>=0){
            if(delta<0){soundtrack.stop();show(position);}
            else if(intervals().get(waitIndex).skippable)endWait.run();
            return;
        }
        if(delta<0){
            if(position>0){soundtrack.stop();show(position-1);}
        }else if(ended)restart();
        else transition(position+1);
    }

    private void playInterval(int index){
        timer.removeCallbacksAndMessages(null);
        List<Dialogue.Wait> waits=intervals();
        if(index>=waits.size()){
            if(target<lines.size())show(target,true);
            else{
                waitIndex=-1;pause();soundtrack.stop();
                next.setEnabled(true);
                title.setText("");
                caption(lines.get(position));
                panel.setVisibility(View.VISIBLE);
                prev.setEnabled(position>0);
                ended=true;notice.setText("本段结束");next.setText("重读");
            }
            return;
        }
        waitIndex=index;
        Dialogue.Wait wait=waits.get(index);
        Dialogue.Scene scene=wait.pose.scene;
        title.setText(scene.title);
        if(!scene.window||target==0){
            speaker.setVisibility(View.GONE);text.setVisibility(View.GONE);
        }
        prev.setEnabled(true);
        next.setText(wait.skippable?"跳过":"等待");
        next.setEnabled(wait.skippable);
        notice.setText(wait.skippable?"轻点跳过":"剧情过渡中");
        present(wait.pose,true);
        Log.i("AbyssPlayer","Wait "+wait.ms+" ms before line "+(target+1));
        sceneView.whenReady(()->timer.postDelayed(endWait,wait.ms));
    }

    private void show(int i){show(i,false);}

    private void show(int i,boolean animate){
        waitIndex=-1;
        next.setEnabled(true);
        position=i;
        Dialogue line=lines.get(i);
        ended=false;
        title.setText("");
        caption(line);
        String count=(i+1)+" / "+lines.size();
        notice.setText(count+(failed?"   ·   模型不可用":""));
        if(i+1==lines.size()||failed)panel.setVisibility(View.VISIBLE);
        progress.setProgress(i);
        prev.setEnabled(i>0);
        next.setText(i+1==lines.size()?"结束":"下句");
        getPreferences(0).edit().putInt(key,i).apply();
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
        if(ended){pause();return;}
        Dialogue line=lines.get(position);
        long reading=Math.max(3000,(long)subtitles.text(line,language).length()*SPEED[pace]);
        reading=Math.max(reading,line.pose.scene.end()+500L);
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
        if(waitIndex>=0){soundtrack.stop();show(position);}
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
