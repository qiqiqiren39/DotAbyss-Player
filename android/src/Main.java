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
import android.text.InputType;

public final class Main extends Activity {
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    TextView status;
    LinearLayout rows;
    Button scan;
    Wireless adb;
    Button pair;
    EditText port;
    String hint="无线调试首页的连接端口";
    EditText number(String title,boolean secret){
        EditText field=new EditText(this);
        field.setHint(title);
        field.setInputType(InputType.TYPE_CLASS_NUMBER|(secret?InputType.TYPE_NUMBER_VARIATION_PASSWORD:0));
        field.setSaveEnabled(false);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        return field;
    }
    int parse(String text){
        if(!text.matches("[0-9]{4,5}"))return 0;
        int n=Integer.parseInt(text);
        return n>1023 && n<65536?n:0;
    }
    void pairing(){
        LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20),0,dp(20),0);
        EditText pairingPort=number("配对弹窗内的端口",false),code=number("六位配对码",true);
        form.addView(pairingPort);form.addView(code);
        new AlertDialog.Builder(this).setTitle("配对此手机")
            .setMessage("与系统设置分屏，打开无线调试 → 使用配对码配对设备，保持弹窗开启。")
            .setView(form).setNegativeButton("取消",null).setPositiveButton("配对",(dialog,which)->{
                int n=parse(pairingPort.getText().toString());
                String pin=code.getText().toString();code.setText("");
                if(n==0 || !pin.matches("[0-9]{6}")){message("请输入配对端口和六位数字");return;}
                busy("正在与本机配对…");
                worker.execute(()->{
                    try{
                        if(adb==null)adb=new Wireless();
                        if(adb.isConnected())adb.disconnect();
                        if(!adb.pair("127.0.0.1",n,pin))throw new java.io.IOException();
                        message("配对成功，请输入无线调试首页的连接端口");
                    }catch(Exception|LinkageError e){error("配对失败，请重新打开系统配对弹窗",e);}
                });
            }).show();
    }
    void error(String msg,Throwable e){
        String reason=e.getClass().getSimpleName();
        android.util.Log.w("AbyssImport",reason+" "+Arrays.toString(e.getStackTrace()));
        message(msg+"（"+reason+"）");
    }
    void busy(String msg){scan.setEnabled(false);pair.setEnabled(false);status.setText(msg);}
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    TextView label(String s,int size){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);
        t.setTextColor(Color.rgb(234,225,207));t.setPadding(0,dp(8),0,dp(8));return t;
    }
    void message(String text){
        android.util.Log.i("AbyssImport",text);
        runOnUiThread(()->{status.setText(text);scan.setEnabled(true);pair.setEnabled(true);});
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
        pair=new Button(this);pair.setText("首次配对");pair.setOnClickListener(v->pairing());
        root.addView(pair);
        port=number(hint,false);
        port.setText(getPreferences(0).getString("port",""));
        root.addView(port);
        scan=new Button(this);scan.setText("连接本机并扫描游戏缓存");
        root.addView(scan);
        status=label("开启无线调试，首次使用请配对。只连接本机。",14);root.addView(status);
        ScrollView scroll=new ScrollView(this);
        rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
        if(Build.VERSION.SDK_INT<30){busy("无线调试需要 Android 11 或更高版本");return;}
        worker.execute(()->{
            try{adb=new Wireless();android.util.Log.i("AbyssImport","Local key ready");}
            catch(Exception|LinkageError e){error("无法初始化无线配对",e);}
        });
        scan.setOnClickListener(v->{
            int n=parse(port.getText().toString());
            if(n==0){message("请输入无线调试首页的端口，而非配对端口");return;}
            load(n);
        });
    }
    void load(int n){
        busy("正在连接本机并匹配剧情…");rows.removeAllViews();
        worker.execute(()->{
            try{
                if(adb==null)adb=new Wireless();
                if(adb.isConnected())adb.disconnect();
                if(!adb.connect("127.0.0.1",n))throw new java.io.IOException();
                getPreferences(0).edit().putString("port",String.valueOf(n)).apply();
                Importer importer=new Importer(adb);
                List<Importer.Scene> list=importer.scan();
                runOnUiThread(()->{
                    int live=0;
                    for(Importer.Scene s:list){
                        if(s.live())live++;
                        Button button=new Button(this);
                        button.setText((s.source==0?"补丁版":"原版")+"   "+s.id+"   "+(s.live()?"Live2D":"脚本")+" · "+s.parts.size()+" 包");
                        button.setOnClickListener(v->{
                            if(!scan.isEnabled())return;
                            busy("正在解包 "+s.id);
                            worker.execute(()->{
                                try{message("解包完成  "+importer.extract(s,getFilesDir()));}
                                catch(Exception e){error("解包失败，请重新扫描",e);}
                            });
                        });
                        rows.addView(button);
                    }
                    message("已找到 "+list.size()+" 条脚本，含 "+live+" 组模型");
                });
            }catch(Exception|LinkageError e){error("连接或扫描失败，请核对端口和配对状态",e);}
        });
    }
    public void onDestroy(){
        worker.execute(()->{try{if(adb!=null)adb.close();}catch(Exception ignored){}});
        worker.shutdown();super.onDestroy();
    }
}
