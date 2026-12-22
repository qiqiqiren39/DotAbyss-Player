package org.dotabyss.player;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.Color;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import rikka.shizuku.Shizuku;

public final class Main extends Activity implements ServiceConnection {
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    TextView status;
    LinearLayout rows;
    Button scan;
    Shizuku.UserServiceArgs args;
    boolean bound;
    final Shizuku.OnRequestPermissionResultListener permission=(request,result)->{
        if(result==0)bind();else message("未获授权，请在 Shizuku 中允许深渊放映室读取缓存");
    };
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    TextView label(String s,int size){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);
        t.setTextColor(Color.rgb(234,225,207));t.setPadding(0,dp(8),0,dp(8));return t;
    }
    void message(String text){
        android.util.Log.i("AbyssImport",text);
        runOnUiThread(()->{status.setText(text);scan.setEnabled(true);});
    }
    public void onCreate(Bundle b){
        super.onCreate(b);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xff111621);root.setPadding(dp(20),dp(24),dp(20),dp(12));
        root.setOnApplyWindowInsetsListener((v,w)->{
            v.setPadding(dp(20),dp(16)+w.getSystemWindowInsetTop(),dp(20),dp(8)+w.getSystemWindowInsetBottom());return w;
        });
        root.addView(label("深渊放映室",27));
        root.addView(label("本地资源  /  点击剧情解包，保留最近两次结果",14));
        scan=new Button(this);scan.setText("通过 Shizuku 扫描游戏缓存");
        root.addView(scan);
        status=label("请先启动 Shizuku，再授权读取游戏缓存。",14);root.addView(status);
        ScrollView scroll=new ScrollView(this);
        rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
        args=new Shizuku.UserServiceArgs(new ComponentName(this,CacheAccess.class)).daemon(false).processNameSuffix("reader").version(1);
        Shizuku.addRequestPermissionResultListener(permission);
        scan.setOnClickListener(v->{
            try{
                if(!Shizuku.pingBinder()){message("请启动 Shizuku 后重试");return;}
                if(Shizuku.checkSelfPermission()!=0)Shizuku.requestPermission(1);else bind();
            }catch(Exception e){message(e.toString());}
        });
        File input=new File(getExternalFilesDir(null),"input");
        if(input.isDirectory())load(null);
    }
    void bind(){
        if(bound)Shizuku.unbindUserService(args,this,true);
        Shizuku.bindUserService(args,this);bound=true;
    }
    public void onServiceConnected(ComponentName n,IBinder binder){load(binder);}
    public void onServiceDisconnected(ComponentName n){bound=false;message("读取服务断开，请重新扫描");}
    void load(IBinder binder){
        scan.setEnabled(false);rows.removeAllViews();status.setText("正在匹配本机剧情…");
        worker.execute(()->{
            try{
                Importer importer=new Importer(binder,new File(getExternalFilesDir(null),"input"));
                List<Importer.Scene> list=importer.scan();
                runOnUiThread(()->{
                    int live=0;
                    for(Importer.Scene s:list){
                        if(s.live())live++;
                        Button button=new Button(this);
                        button.setText((s.source==0?"补丁版":"原版")+"   "+s.id+"   "+(s.live()?"Live2D":"脚本")+" · "+s.parts.size()+" 包");
                        button.setOnClickListener(v->{
                            if(!scan.isEnabled())return;
                            scan.setEnabled(false);status.setText("正在解包 "+s.id);
                            worker.execute(()->{
                                try{message("解包完成  "+importer.extract(s,getFilesDir()));}
                                catch(Exception e){fail(e);}
                            });
                        });
                        rows.addView(button);
                    }
                    message("已找到 "+list.size()+" 条脚本，含 "+live+" 组模型");
                });
            }catch(Exception e){fail(e);}
        });
    }
    void fail(Exception e){android.util.Log.e("AbyssImport","import",e);message("读取失败："+e);}
    public void onDestroy(){
        Shizuku.removeRequestPermissionResultListener(permission);
        if(bound && Shizuku.pingBinder())Shizuku.unbindUserService(args,this,true);
        worker.shutdown();super.onDestroy();
    }
}
