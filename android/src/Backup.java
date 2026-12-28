package org.dotabyss.player;

import android.app.AlertDialog;
import android.content.*;
import android.net.Uri;
import android.widget.Toast;
import java.io.*;
import java.util.*;
import org.json.JSONObject;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Backup {
    private static final int EXPORT=71,RESTORE=72;
    static void pick(Main host,boolean export){
        Intent intent=new Intent(export?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType(export?"application/json":"*/*");
        if(export)intent.putExtra(Intent.EXTRA_TITLE,"DotAbyss-save.json");
        try{host.startActivityForResult(intent,export?EXPORT:RESTORE);}
        catch(ActivityNotFoundException e){notice(host,"未找到系统文件选择器");}
    }
    private static void notice(Main host,String text){
        host.runOnUiThread(()->Toast.makeText(host,text,Toast.LENGTH_LONG).show());
    }
    private static void set(SharedPreferences.Editor edit,String key,Object value)throws IOException{
        if(key.matches("star[.][0-9]{11}|narration[.][0-9]{11}|voice|mosaic|progress|idle")&&value instanceof Boolean)
            edit.putBoolean(key,(Boolean)value);
        else if(key.matches("seen[.][0-9]{11}")&&(value instanceof Long||value instanceof Integer))
            edit.putLong(key,((Number)value).longValue());
        else if(key.matches("user|framing")&&value instanceof String&&value.toString().length()<=128)
            edit.putString(key,value.toString());
        else if(value instanceof Integer){
            int n=(Integer)value;
            boolean valid=key.matches("(line|total)[.][0-9]{11}")&&n<=1000000||
                key.matches("language|pace")&&n<=2||key.matches("music|effects|speech|ambient|opacity")&&n<=100||
                key.equals("height")&&n>=15&&n<=45||key.equals("size")&&n>=12&&n<=30;
            if(!valid||n<0)throw new IOException();
            edit.putInt(key,n);
        }else throw new IOException();
    }
    static void handle(Main host,int code,Uri uri){
        if(code!=EXPORT&&code!=RESTORE)return;
        SharedPreferences prefs=host.getSharedPreferences("Player",0);
        host.worker.execute(()->{
            try{
                if(code==EXPORT){
                    byte[] bytes=encode(prefs);
                    try(OutputStream out=host.getContentResolver().openOutputStream(uri,"wt")){out.write(bytes);}
                    notice(host,"已导出收藏、进度和设置，不含剧情文件");
                }else{
                    JSONObject file=Subtitles.read(host.getContentResolver().openInputStream(uri));
                    SharedPreferences.Editor edit=decode(prefs,file);
                    host.runOnUiThread(()->{
                        if(host.isFinishing()||host.isDestroyed())return;
                        new AlertDialog.Builder(host).setTitle("合并存档？")
                            .setMessage("备份中的收藏、进度和设置将覆盖同名记录，保留其他记录和本地剧情。")
                            .setPositiveButton("恢复",(d,w)->{edit.apply();host.refreshRecent();notice(host,"已恢复存档");})
                            .setNegativeButton("取消",null).show();
                    });
                }
            }catch(Exception e){notice(host,code==EXPORT?"存档导出失败":"文件无效，未修改存档");}
        });
    }

    static byte[] encode(SharedPreferences prefs)throws Exception{
        JSONObject data=new JSONObject();
        for(Map.Entry<String,?> pair:prefs.getAll().entrySet()){
            try{set(prefs.edit(),pair.getKey(),pair.getValue());}
            catch(IOException ignored){continue;}
            data.put(pair.getKey(),pair.getValue());
        }
        byte[] bytes=new JSONObject().put("dotabyss",1).put("player",data).toString().getBytes(UTF_8);
        if(bytes.length>1024*1024)throw new IOException();
        return bytes;
    }
    static SharedPreferences.Editor decode(SharedPreferences prefs,JSONObject file)throws Exception{
        if(file.getInt("dotabyss")!=1)throw new IOException();
        JSONObject data=file.getJSONObject("player");
        SharedPreferences.Editor edit=prefs.edit();
        for(Iterator<String> it=data.keys();it.hasNext();){
            String key=it.next();set(edit,key,data.get(key));
        }
        return edit;
    }
}
