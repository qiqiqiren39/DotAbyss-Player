package org.dotabyss.player;

import android.app.AlertDialog;
import android.content.*;
import android.net.Uri;
import android.widget.*;
import java.io.*;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

final class Updates {
    private static final String REPO="qiqiqiren39/DotAbyss-Player";
    private static final String PAGE="https://github.com/"+REPO+"/releases";
    private final Main host;
    private final TextView banner;
    private final SharedPreferences prefs;
    private final String installed;
    private boolean checking,manual;
    Updates(Main host,TextView banner){
        this.host=host;this.banner=banner;
        prefs=host.getSharedPreferences("updates",0);
        try{installed=host.getPackageManager().getPackageInfo(host.getPackageName(),0).versionName;}
        catch(android.content.pm.PackageManager.NameNotFoundException e){throw new IllegalStateException(e);}
    }

    private String latest()throws Exception{
        HttpsURLConnection c=(HttpsURLConnection)new URL("https://api.github.com/repos/"+REPO+
            "/releases?per_page=100").openConnection();
        c.setUseCaches(false);
        c.setConnectTimeout(6000);c.setReadTimeout(8000);
        c.setRequestProperty("User-Agent","DotAbyss-Android/"+installed);
        c.setRequestProperty("Accept","application/vnd.github+json");
        try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] block=new byte[8192];
            for(int n;(n=in.read(block))!=-1;){
                if(out.size()+n>4*1024*1024)throw new IOException();
                out.write(block,0,n);
            }
            JSONArray releases=new JSONArray(out.toString("UTF-8"));
            String best="",version="0.0.0";
            for(int i=0;i<releases.length();i++){
                JSONObject release=releases.getJSONObject(i);
                String tag=release.getString("tag_name"),candidate=ReleaseVersion.parse(tag);
                if(release.optBoolean("draft")||release.optBoolean("prerelease")||!ReleaseVersion.newer(candidate,version))continue;
                JSONArray files=release.getJSONArray("assets");
                for(int j=0;j<files.length();j++){
                    String name=files.getJSONObject(j).getString("name");
                    if(name.matches("(?i).*\\.apk")){
                        best=tag;version=candidate;break;
                    }
                }
            }
            return best;
        }finally{c.disconnect();}
    }
    void check(boolean request){
        manual|=request;
        if(request)Toast.makeText(host,"正在检查 GitHub 发布版本…",Toast.LENGTH_SHORT).show();
        if(checking)return;
        checking=true;
        new Thread(()->{
            String tag=null;
            try{
                tag=latest();
            }catch(Exception ignored){}
            String result=tag;
            host.runOnUiThread(()->{checking=false;show(result);manual=false;});
        },"GitHub releases").start();
    }
    private void show(String tag){
        if(host.isDestroyed()||host.isFinishing())return;
        boolean newer=tag!=null&&ReleaseVersion.newer(ReleaseVersion.parse(tag),installed);
        if(manual){
            if(newer)prompt(tag);
            else new AlertDialog.Builder(host).setTitle("已安装 v"+installed)
                .setMessage(tag==null?"暂时无法连接 GitHub，仍可正常使用。":
                    tag.isEmpty()?"仓库暂无 Android 正式安装包。":"未发现更高的 Android 正式版本。")
                .setPositiveButton("知道了",null).setNeutralButton("查看发布页",(d,w)->open(PAGE)).show();
        }
        if(tag!=null)banner.setVisibility(newer&&!ignored(tag)?TextView.VISIBLE:TextView.GONE);
        if(newer){
            banner.setText("发现 Android "+ReleaseVersion.parse(tag)+" · 查看更新  ›");
            banner.setOnClickListener(v->prompt(tag));
        }
    }
    private boolean ignored(String tag){
        return ReleaseVersion.parse(tag).equals(ReleaseVersion.parse(prefs.getString("ignore","")));
    }
    private void prompt(String tag){
        CheckBox skip=new CheckBox(host);
        FrameLayout row=new FrameLayout(host);
        row.setPadding(host.dp(18),0,host.dp(18),0);
        row.addView(skip);
        skip.setText("不再提示此版本（"+ReleaseVersion.parse(tag)+"）");
        skip.setChecked(ignored(tag));
        skip.setOnCheckedChangeListener((button,checked)->{
            prefs.edit().putString("ignore",checked?ReleaseVersion.parse(tag):"").apply();
            banner.setVisibility(checked?TextView.GONE:TextView.VISIBLE);
        });
        new AlertDialog.Builder(host).setTitle("有新版本 "+ReleaseVersion.parse(tag))
            .setMessage("当前 v"+installed+"。可继续使用当前版本，或前往 GitHub 查看说明并下载 APK。")
            .setPositiveButton("前往 GitHub",(d,w)->open(PAGE+"/tag/"+Uri.encode(tag)))
            .setView(row)
            .setNegativeButton("稍后",null).show();
    }
    private void open(String url){
        try{host.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}
        catch(ActivityNotFoundException e){Toast.makeText(host,"没有可用浏览器",Toast.LENGTH_LONG).show();}
    }
}
