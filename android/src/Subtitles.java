package org.dotabyss.player;

import android.content.Context;
import android.util.Log;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Look up exact original lines; never join by line number across releases. */
final class Subtitles {
    private JSONObject names=new JSONObject(),local=new JSONObject();
    private Upstream.Table online;
    final String id;

    static JSONObject read(InputStream input)throws Exception{
        try(InputStream in=input;ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buffer=new byte[8192];
            for(int n;(n=in.read(buffer))!=-1;){
                if(out.size()+n>1024*1024)throw new IOException();
                out.write(buffer,0,n);
            }
            JSONObject data=new JSONObject(out.toString(StandardCharsets.UTF_8.name()));
            return data.optJSONObject("table")==null?data:data.getJSONObject("table");
        }
    }

    Subtitles(Context context,File home,String id){
        this.id=id;
        try{names=read(context.getAssets().open("speakers.json"));}catch(Exception ignored){}
        File file=new File(home,"zh.json");
        if(file.isFile())try{local=read(new FileInputStream(file));}
        catch(Exception e){Log.w("AbyssPlayer","Invalid local dictionary");}
        online=Upstream.cached(home,id);
    }

    Upstream.Table table(){return online;}
    void update(Upstream.Table table){online=table;}

    private static String lookup(JSONObject table,Dialogue line){
        Object value=table.opt(line.original);
        if(!(value instanceof String))return "";
        String translation=(String)value;
        return translation.trim().isEmpty()||translation.equals(line.original)?"":translation;
    }

    String translated(Dialogue line){
        String value=online==null?"":lookup(online.data,line);
        if(value.isEmpty())value=lookup(local,line);
        return value.isEmpty()?line.text:value.replace("\\n","\n").replace("<br>","\n");
    }
    private String player="";
    void setPlayer(String value){player=value;}
    String format(String value){
        return player.isEmpty()?value:value.replaceAll("(?i)<user>",java.util.regex.Matcher.quoteReplacement(player));
    }
    String name(Dialogue line,int mode){
        return format(mode==0?line.speaker:names.optString(line.speaker,line.speaker));
    }
    String text(Dialogue line,int mode){
        if(mode==0)return format(line.text);
        String zh=translated(line);
        return format(mode==2&&!zh.equals(line.text)?zh+"\n"+line.text:zh);
    }
}
