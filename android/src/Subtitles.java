package org.dotabyss.player;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.util.Log;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Look up exact original lines; never join by line number across releases. */
final class Subtitles {
    private JSONObject names=new JSONObject(),local=new JSONObject(),external=new JSONObject();

    private static JSONObject read(InputStream input)throws Exception{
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

    Subtitles(Context context,File home,String id,String folder){
        try{names=read(context.getAssets().open("speakers.json"));}catch(Exception ignored){}
        File file=new File(home,"zh.json");
        if(file.isFile())try{local=read(new FileInputStream(file));}
        catch(Exception e){Log.w("AbyssPlayer","Invalid local dictionary");}
        if(folder.isEmpty())return;
        try{
            ContentResolver resolver=context.getContentResolver();
            Uri tree=Uri.parse(folder);
            Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree));
            String[] fields={Document.COLUMN_DISPLAY_NAME,Document.COLUMN_DOCUMENT_ID};
            try(Cursor rows=resolver.query(children,fields,null,null,null)){
                while(rows!=null&&rows.moveToNext()){
                    if(!(id+".json").equals(rows.getString(0)))continue;
                    Uri uri=DocumentsContract.buildDocumentUriUsingTree(tree,rows.getString(1));
                    external=read(resolver.openInputStream(uri));
                    break;
                }
            }
        }catch(Exception e){Log.w("AbyssPlayer","External dictionary unavailable");}
    }

    String translated(Dialogue line){
        String value=local.optString(line.original,"");
        if(value.trim().isEmpty())value=external.optString(line.original,"");
        return value.trim().isEmpty()?line.text:value.replace("\\n","\n").replace("<br>","\n");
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
