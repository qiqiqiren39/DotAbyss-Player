package org.dotabyss.player;

import android.util.Log;
import org.json.JSONObject;
import java.io.*;
import java.net.URL;
import java.security.MessageDigest;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import static java.nio.charset.StandardCharsets.UTF_8;

/** LocaleHub novel dictionaries, using the same version format as tools/character_names.py. */
final class Upstream {
    private static final String MANIFEST="https://yaku.ntr.best/api/projects/dotabyss/manifest/zh-Hans";
    private static final String CDN="https://translation.ntr.best/dotabyss/zh-Hans/";

    static final class Table {
        final String version;
        final JSONObject data;

        Table(String version,JSONObject data)throws Exception{
            if(data.length()==0||!version.equals(digest(data)))throw new IOException("Invalid translation");
            this.version=version;
            this.data=data;
        }
    }

    private static String digest(JSONObject data)throws Exception{
        MessageDigest hash=MessageDigest.getInstance("MD5");
        List<String> keys=new ArrayList<>();
        data.keys().forEachRemaining(keys::add);
        // LocaleHub sorts by Unicode code point, including supplementary characters.
        keys.sort((a,b)->{
            int i=0;
            while(i<a.length()&&i<b.length()){
                int x=a.codePointAt(i),y=b.codePointAt(i);
                if(x!=y)return x-y;
                i+=Character.charCount(x);
            }
            return a.length()-b.length();
        });
        for(String key:keys){
            Object value=data.get(key);
            if(value!=JSONObject.NULL&&!(value instanceof String))throw new IOException("Invalid entry");
            hash.update(key.getBytes(UTF_8));
            hash.update((byte)0);
            if(value!=JSONObject.NULL)hash.update(((String)value).getBytes(UTF_8));
            hash.update((byte)0);
        }
        StringBuilder hex=new StringBuilder();
        for(byte b:hash.digest())hex.append(Integer.toHexString(256+(b&255)).substring(1));
        return hex.toString();
    }

    private static JSONObject fetch(String url)throws Exception{
        HttpsURLConnection conn=(HttpsURLConnection)new URL(url).openConnection();
        try{
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent","DotAbyssPlayer/2.0");
            conn.setRequestProperty("Accept","application/json");
            if(conn.getResponseCode()!=200)throw new IOException("HTTP "+conn.getResponseCode());
            return Subtitles.read(conn.getInputStream());
        }finally{conn.disconnect();}
    }

    static Table cached(File home,String id){
        File file=new File(home,"upstream.json");
        if(file.isFile())try{
            JSONObject saved=Subtitles.read(new FileInputStream(file));
            if(id.equals(saved.getString("id")))return new Table(saved.getString("version"),saved.getJSONObject("data"));
        }catch(Exception e){Log.w("AbyssPlayer","Invalid subtitle cache");}
        return null;
    }

    private static JSONObject manifest;
    private static long checkedAt;

    private static synchronized String version(String key,boolean force)throws Exception{
        if(force||manifest==null||android.os.SystemClock.elapsedRealtime()-checkedAt>=600_000){
            manifest=fetch(MANIFEST);
            checkedAt=android.os.SystemClock.elapsedRealtime();
        }
        return manifest.optString(key,"");
    }

    static Table sync(File home,String id,Table previous,boolean force)throws Exception{
        if(!id.matches("[0-9]{10,11}"))throw new IOException("Invalid scene");
        String key="novels/hmr_"+id;
        String version=version(key,force);
        if(version.isEmpty())return null;
        if(!version.matches("[a-f0-9]{32}"))throw new IOException("Invalid version");
        if(previous!=null&&previous.version.equals(version))return previous;
        if(Thread.interrupted())throw new InterruptedException();
        Table next=new Table(version,fetch(CDN+key+".json"));
        byte[] bytes=new JSONObject().put("id",id).put("version",version).put("data",next.data).toString().getBytes(UTF_8);
        Importer.storeTranslation(home,id,bytes);
        return next;
    }
}
