package org.dotabyss.player;

import android.app.Activity;
import android.app.AlertDialog;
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
    private PlaybackSettings settings;
    private boolean hidden,skipping;
    private final Runnable stepFast=new Runnable(){
        public void run(){
            if(!skipping)return;
            if(position+1<lines.size())show(position+1);
            if(position+1<lines.size())timer.postDelayed(this,180);
            else stopFast();
        }
    };
    private boolean playable(){return lines!=null&&!loading&&resumed&&!isFinishing();}
    private void fast(){
        if(!playable()||skipping||position+1>=lines.size())return;
        pause();media.stop();soundtrack.stop();
        skipping=true;stepFast.run();
    }
    private void stopFast(){
        if(!skipping)return;
        skipping=false;timer.removeCallbacks(stepFast);
        show(position);
    }

    private void applySettings(){
        media.level(settings.gain("speech"));
        soundtrack.levels(settings.gain("music"),settings.gain("effects"),settings.gain("ambient"));
        stage.mosaic(settings.mosaic());
        progress.setVisibility(settings.progress()?View.VISIBLE:View.GONE);
        panel.getBackground().setAlpha(settings.value("opacity",100)*255/100);
        text.setTextSize(settings.value("size",16));
        sizeCaption(panel.getRootView().getHeight());
        if(subtitles!=null){
            subtitles.setPlayer(settings.user());
            if(waitIndex<0)caption(lines.get(position));
        }
    }
    private void sizeCaption(int height){
        if(height<=0)return;
        int area=Math.max(text.getLineHeight(),height*settings.value("height",25)/100);
        text.setHeight(Math.min(area,Math.max(text.getLineHeight(),height-dp(130))));
    }
    private void showTitle(String value){
        title.setText(value);
        title.scrollTo(0,0);
        title.setVisibility(value.isEmpty()?View.GONE:panel.getVisibility());
    }
    private void togglePanel(){
        if(!playable())return;
        panel.setVisibility(panel.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE);
        if(title.length()!=0)title.setVisibility(panel.getVisibility());
    }
    private void toggleCaption(){
        hidden=!hidden;
        caption(lines.get(position));
    }

    private Subtitles subtitles;
    private int language,pace;
    private static final String[] LANG={"日文","中文","双语"};
    private static final int[] SPEED={180,120,250};
    private static final String[] RATE={"标准","快速","慢速"};
    private final Runnable endWait=()->playInterval(waitIndex+1);
    private WatchLibrary library;
    private Stage stage;
    private WebView web;
    private Media media;
    private Soundtrack soundtrack;
    private SceneView sceneView;
    private CastView cast;
    private File home;


    private void present(Dialogue.Pose pose,boolean animate,Runnable readyAction){
        sceneView.show(pose.scene,home,worker,animate);
        web.setVisibility(ready&&!failed&&pose.visible?View.VISIBLE:View.INVISIBLE);
        cast.show(pose.scene,home,worker,animate);
        // New show() calls replace both callbacks, including on skip or seek.
        Runnable start=()->{
            if(isDestroyed()||isFinishing())return;
            sceneView.startClock();
            cast.startClock();
            if(ready&&!failed)stage.show(pose,animate);
            if(audible&&resumed&&!skipping)soundtrack.show(pose.scene,animate);
            else soundtrack.stop();
            if(readyAction!=null)readyAction.run();
        };
        if(animate)sceneView.whenReady(()->cast.whenReady(start));
        else start.run();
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
        progress.setEnabled(true);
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
        library=new WatchLibrary(this);
        String storyId=getIntent().getStringExtra("storyId");
        if(storyId==null){finish();return;}
        home=OfflineStore.folder(getFilesDir(),storyId);
        settings=new PlaybackSettings(this,this::applySettings);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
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
            else togglePanel();
        });
        advance.setOnLongClickListener(v->{
            if(lines==null||loading)return false;
            togglePanel();
            return true;
        });
        frame.addView(advance);
        title=new TextView(this);
        title.setTextSize(22);
        title.setPadding(dp(40),dp(8),dp(40),dp(60));
        title.setMovementMethod(ScrollingMovementMethod.getInstance());
        title.setOnClickListener(v->move(1));
        title.setVisibility(View.GONE);title.setTextColor(0xffffe0a1);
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
        text.setMinLines(1);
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
            sizeCaption(b-t);
        });
        bar=new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        panel.addView(bar);
        button(bar,"返回",this::finish);
        prev=button(bar,"上句",()->move(-1));
        progress=new SeekBar(this);
        progress.setContentDescription("剧情进度");
        progress.setEnabled(false);
        android.content.res.ColorStateList gold=android.content.res.ColorStateList.valueOf(0xffefcc88);
        progress.setProgressTintList(gold);
        progress.setThumbTintList(gold);
        bar.addView(progress,new LinearLayout.LayoutParams(0,dp(48),3));
        notice=label(bar,12,0xffe3dce9);
        notice.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1.7f));
        notice.setGravity(Gravity.CENTER);
        notice.setText("读取中…");
        progress.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar b){stopFast();pause();media.stop();soundtrack.stop();}
            public void onProgressChanged(SeekBar b,int p,boolean user){
                if(user && lines!=null)notice.setText("跳至 "+(p+1)+" / "+lines.size());
            }
            public void onStopTrackingTouch(SeekBar b){if(playable())show(b.getProgress());}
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
            else if(playable()&&!skipping){running=true;auto.setText("暂停");schedule();}
        });
        language=getPreferences(0).getInt("language",1);
        pace=getPreferences(0).getInt("pace",0);
        button(bar,"更多",this::options);
        next=button(bar,"下句",()->move(1));
        next.setOnLongClickListener(v->{fast();return true;});
        next.setOnTouchListener((v,e)->{
            if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL)stopFast();
            return false;
        });
        next.setTooltipText("点按下句，按住快进");
        setContentView(frame);
        stage=new Stage(web,home,()->finishLoading(true),loadTimeout);
        media=new Media(home,"voice");
        soundtrack=new Soundtrack(home,this);
        applySettings();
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
            java.util.Map<String,android.graphics.Bitmap> rules=SceneView.readRules(home);
            Subtitles dictionary=new Subtitles(this,home,id);
            boolean available=model;
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing())return;
                sceneView.setRules(rules);
                subtitles=dictionary;
                subtitles.setPlayer(settings.user());
                lines=script;
                progress.setMax(lines.size()-1);
                ready=available;
                if(ready){
                    framing.setVisibility(View.VISIBLE);
                    stage.setFrameMode(framingMode.mode);
                    loading=true;
                    web.postDelayed(loadTimeout,15000);
                    web.setVisibility(View.VISIBLE);
                    media.link(stage);
                    stage.start();
                }
                Log.i("AbyssPlayer","Lines "+lines.size()+" model "+ready);
                boolean chain=getIntent().hasExtra("chain");
                int start=chain?0:Math.min(lines.size()-1,library.position(id));
                if(chain&&getIntent().getBooleanExtra("advance",true)&&resumed){
                    running=true;auto.setText("暂停");
                }
                if(start>0&&!getPreferences(0).getBoolean("narration."+id,false)){
                    int remaining=start;
                    for(int i=0;i<lines.size();i++)if(!lines.get(i).narration&&remaining--==0){start=i;break;}
                }
                library.opened(id,lines.size(),start);
                if(new File(home,"voice.acb").isFile()){
                    for(int i=start;i<lines.size();i++){
                        String cue=lines.get(i).voice;
                        if(!cue.isEmpty()){media.prepare(cue);break;}
                    }
                }
                position=start;
                if(language!=0)syncChinese(false);
                if(loading)show(start);else{progress.setEnabled(true);begin();}
            });
        }catch(Exception e){runOnUiThread(()->notice.setText("未能读取对白，请返回重新导入"));}
    }

    private void caption(Dialogue line){
        showTitle(line.center&&!hidden?subtitles.text(line,language):"");
        if(hidden||line.center){
            speaker.setVisibility(View.GONE);text.setVisibility(View.GONE);return;
        }
        String name=subtitles.name(line,language);
        speaker.setVisibility(name.isEmpty()?View.GONE:View.VISIBLE);
        speaker.setText(name.isEmpty()?"":"✦  "+name);
        text.setVisibility(View.VISIBLE);
        text.setText(subtitles.text(line,language));
        text.scrollTo(0,0);
    }

    private void options(){
        if(!playable()||skipping)return;
        pause();
        Dialogue line=lines.get(position);
        String[] items={"字幕："+LANG[language],"自动速度："+RATE[pace],"对白记录","重播本句语音",
            "从头播放","分轨音量","对白与界面","主角名",hidden?"显示对白":"隐藏对白","隐藏全部界面",
            "动态马赛克："+(settings.mosaic()?"开":"关"),"同步上游中文","操作提示",
            library.starred(subtitles.id)?"★ 取消收藏":"☆ 收藏本段"};
        GridView grid=new GridView(this);
        grid.setNumColumns(getResources().getConfiguration().screenWidthDp>=680?3:2);
        grid.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,items){
            @Override public View getView(int i,View recycled,ViewGroup parent){
                TextView cell=(TextView)super.getView(i,recycled,parent);
                cell.setTextSize(15);
                cell.setGravity(Gravity.CENTER);
                cell.setSingleLine(false);
                cell.setMaxLines(2);
                return cell;
            }
        });
        AlertDialog menu=new AlertDialog.Builder(this).setView(grid).create();
        grid.setOnItemClickListener((parent,view,index,id)->{
            menu.dismiss();
            switch(index){
                case 0:
                    new AlertDialog.Builder(this).setSingleChoiceItems(LANG,language,(d,k)->{
                        language=k;
                        getPreferences(0).edit().putInt("language",k).apply();
                        caption(line);
                        if(k!=0)syncChinese(false);
                        d.dismiss();
                    }).show();break;
                case 1:
                    new AlertDialog.Builder(this).setSingleChoiceItems(RATE,pace,(d,k)->{
                        pace=k;getPreferences(0).edit().putInt("pace",k).apply();d.dismiss();
                    }).show();break;
                case 2:
                    history=new ArrayAdapter<Dialogue>(this,android.R.layout.simple_list_item_1,lines.subList(0,position+1)){
                        @Override public View getView(int index,View recycled,ViewGroup parent){
                            TextView row=(TextView)super.getView(index,recycled,parent);
                            Dialogue entry=getItem(index);
                            row.setText((index+1)+"  "+subtitles.name(entry,language)+"\n"+subtitles.text(entry,language));
                            row.setSingleLine(false);
                            row.setTextSize(16);
                            row.getLayoutParams().height=ViewGroup.LayoutParams.WRAP_CONTENT;
                            return row;
                        }
                    };
                    AlertDialog log=new AlertDialog.Builder(this).setTitle("对白记录 · 点选跳转")
                        .setAdapter(history,(d,k)->{soundtrack.stop();show(k);})
                        .setOnDismissListener(d->history=null).show();
                    log.getListView().setSelection(position);
                    break;
                case 3:
                    if(!audible)Toast.makeText(this,"请先开启声音",Toast.LENGTH_SHORT).show();
                    else if(line.voice.isEmpty())Toast.makeText(this,"本句没有语音",Toast.LENGTH_SHORT).show();
                    else media.play(line.voice,this,1,()->notice.setText("语音不可用"));
                    break;
                case 4:restart();break;
                case 5:settings.open(true);break;
                case 6:settings.open(false);break;
                case 7:settings.editName();break;
                case 8:toggleCaption();break;
                case 9:togglePanel();break;
                case 10:settings.toggleMosaic();break;
                case 12:
                    new AlertDialog.Builder(this).setTitle("播放操作")
                        .setMessage("按住下句快进，松手停下。长按画面隐藏界面，轻点恢复。\n\n键盘：空格或 → 推进，← 回退，按住 Ctrl 快进，H 隐藏界面，M 切换动态马赛克，F 切换全屏，Esc 返回。")
                        .setPositiveButton("知道了",null).show();break;
                case 11:syncChinese(true);break;
                case 13:
                    Toast.makeText(this,library.toggle(subtitles.id)?"已收藏本段":"已取消收藏",Toast.LENGTH_SHORT).show();
                    break;
            }
        });
        menu.show();
    }

    private final ExecutorService translations=Executors.newSingleThreadExecutor();
    private ArrayAdapter<Dialogue> history;
    private boolean syncing,reportSync;

    private void syncChinese(boolean manual){
        if(manual){
            reportSync=true;
            Toast.makeText(this,"正在同步上游中文",Toast.LENGTH_SHORT).show();
        }
        if(syncing)return;
        syncing=true;
        reportSync=manual;
        Upstream.Table previous=subtitles.table();
        String id=subtitles.id;
        translations.execute(()->{
            try{
                Upstream.Table result=Upstream.sync(home,id,previous,manual);
                runOnUiThread(()->{
                    syncing=false;
                    if(isFinishing()||isDestroyed())return;
                    if(result!=null){
                        Log.i("AbyssPlayer","Chinese "+id+" "+result.data.length()+(result==previous?" cached":" downloaded"));
                        subtitles.update(result);
                        if(result!=previous&&language!=0){
                            if(history!=null)history.notifyDataSetChanged();
                            if(waitIndex<0){
                                caption(lines.get(position));
                                if(running)schedule();
                            }
                        }
                    }
                    if(reportSync||result==null&&previous==null)
                        Toast.makeText(this,result==null?"上游暂无本段中文":"本段中文已同步",Toast.LENGTH_SHORT).show();
                });
            }catch(Exception e){
                Log.w("AbyssPlayer","Chinese sync: "+e.getClass().getSimpleName()+" "+e.getMessage());
                runOnUiThread(()->{
                    syncing=false;
                    if(!isFinishing()&&!isDestroyed()&&(reportSync||previous==null))
                        Toast.makeText(this,"中文同步失败，可在「更多」中重试",Toast.LENGTH_SHORT).show();
                });
            }
        });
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
        media.stop();soundtrack.cancelPending();
        target=index;
        playInterval(0);
    }
    private void move(int delta){
        if(!playable()||skipping)return;
        if(waitIndex>=0){
            if(delta<0){soundtrack.stop();show(position);}
            else if(intervals().get(waitIndex).skippable){soundtrack.cancelPending();endWait.run();}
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
                boolean advance=running;
                waitIndex=-1;pause();soundtrack.stop();
                if(nextStory(advance))return;
                wakeControls();
                next.setEnabled(true);
                showTitle("");
                caption(lines.get(position));
                panel.setVisibility(View.VISIBLE);if(title.length()!=0)title.setVisibility(View.VISIBLE);
                prev.setEnabled(position>0);
                ended=true;notice.setText("本段结束");next.setText("重读");
            }
            return;
        }
        waitIndex=index;
        Dialogue.Wait wait=waits.get(index);
        Dialogue.Scene scene=wait.pose.scene;
        showTitle(hidden?"":subtitles.format(scene.title));
        if(!scene.window||target==0||hidden){
            speaker.setVisibility(View.GONE);text.setVisibility(View.GONE);
        }
        prev.setEnabled(true);
        next.setText(wait.skippable?"跳过":"等待");
        next.setEnabled(wait.skippable);
        notice.setText(wait.skippable?"轻点跳过":"剧情过渡中");
        present(wait.pose,true,()->timer.postDelayed(endWait,wait.ms));
        Log.i("AbyssPlayer","Wait "+wait.ms+" ms before line "+(target+1));
    }

    private void show(int i){show(i,false);}

    private void show(int i,boolean animate){
        waitIndex=-1;
        next.setEnabled(true);
        position=i;
        Dialogue line=lines.get(i);
        ended=false;
        showTitle("");
        caption(line);
        String count=(i+1)+" / "+lines.size();
        notice.setText(count+(failed?"   ·   模型不可用":""));
        if(i+1==lines.size()||failed){panel.setVisibility(View.VISIBLE);if(title.length()!=0)title.setVisibility(View.VISIBLE);}
        progress.setProgress(i);
        prev.setEnabled(i>0);
        next.setText(i+1==lines.size()?"结束":"下句");
        if(!skipping)library.save(subtitles.id,i);
        if(loading){
            notice.setText(count+"   ·   模型加载中");
            return;
        }
        media.stop();
        media.link(ready&&!failed&&line.pose.visible&&line.multi?stage:null);
        present(line.pose,animate,()->{
            if(audible && resumed&&!skipping)media.play(line.voice,this,1,()->notice.setText(count+"   ·   该句语音不可用"));
            schedule();
        });
    }

    private void schedule(){
        if(waitIndex>=0||skipping)return;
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
        if(!focused){stopFast();return;}
        fullscreen();wakeControls();
    }

    private boolean nextStory(boolean advance){
        ArrayList<String> ids=getIntent().getStringArrayListExtra("chain");
        if(ids==null||!resumed||isFinishing())return false;
        int i=ids.indexOf(subtitles.id);
        if(i<0||i+1>=ids.size())return false;
        startActivity(new android.content.Intent(this,Player.class).putExtra("storyId",ids.get(i+1))
            .putStringArrayListExtra("chain",ids).putExtra("advance",advance));
        finish();
        return true;
    }

    private LinearLayout bar;
    private final Runnable idle=()->{
        if(playable()&&!ended&&!skipping&&hasWindowFocus()&&!failed)
            bar.setVisibility(View.INVISIBLE);
    };
    private void wakeControls(){
        if(bar==null)return;
        bar.removeCallbacks(idle);
        bar.setVisibility(View.VISIBLE);
        if(getPreferences(0).getBoolean("idle",true))bar.postDelayed(idle,5500);
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        if(event.getActionMasked()==MotionEvent.ACTION_DOWN&&bar!=null){
            boolean asleep=bar.getVisibility()!=View.VISIBLE&&panel.getVisibility()==View.VISIBLE;
            wakeControls();
            bar.removeCallbacks(idle);
            if(asleep){wakeControls();return true;}
        }
        if(event.getActionMasked()==MotionEvent.ACTION_UP||event.getActionMasked()==MotionEvent.ACTION_CANCEL)
            wakeControls();
        return super.dispatchTouchEvent(event);
    }
    private boolean immersive=true;
    @Override public boolean dispatchKeyEvent(KeyEvent event){
        if(!playable())return super.dispatchKeyEvent(event);
        wakeControls();
        int code=event.getKeyCode();
        boolean down=event.getAction()==KeyEvent.ACTION_DOWN;
        if(code==KeyEvent.KEYCODE_CTRL_LEFT||code==KeyEvent.KEYCODE_CTRL_RIGHT){
            if(!down)stopFast();else if(event.getRepeatCount()==0)fast();
            return true;
        }
        if(!down||event.getRepeatCount()!=0||skipping)return super.dispatchKeyEvent(event);
        switch(code){
            case KeyEvent.KEYCODE_SPACE:case KeyEvent.KEYCODE_DPAD_RIGHT:move(1);break;
            case KeyEvent.KEYCODE_DPAD_LEFT:move(-1);break;
            case KeyEvent.KEYCODE_H:togglePanel();break;
            case KeyEvent.KEYCODE_M:settings.toggleMosaic();break;
            case KeyEvent.KEYCODE_F:immersive=!immersive;fullscreen();break;
            case KeyEvent.KEYCODE_ESCAPE:finish();break;
            default:return super.dispatchKeyEvent(event);
        }
        return true;
    }
    private void fullscreen(){
        if(!immersive){
            if(Build.VERSION.SDK_INT>=30){
                WindowInsetsController bars=getWindow().getInsetsController();
                if(bars!=null)bars.show(WindowInsets.Type.systemBars());
            }else getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
            return;
        }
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
        if(playable()&&audible&&!ended&&waitIndex<0)soundtrack.show(lines.get(position).pose.scene,false);
    }

    @Override public void onPause(){
        resumed=false;stopFast();pause();media.stop();soundtrack.stop();web.onPause();super.onPause();
    }

    @Override public void onDestroy(){
        web.removeCallbacks(loadTimeout);
        bar.removeCallbacks(idle);
        translations.shutdownNow();worker.shutdownNow();media.close();soundtrack.close();
        ((ViewGroup)web.getParent()).removeView(web);web.destroy();super.onDestroy();
    }
}
