package org.dotabyss.player;

import android.content.Context;
import android.content.SharedPreferences;

/** Per-scene metadata survives rotation of the two unpacked directories. */
final class WatchLibrary {
    private final SharedPreferences prefs;

    WatchLibrary(Context context){
        // Reuse Player.getPreferences() so existing positions remain available.
        prefs=context.getSharedPreferences(Player.class.getSimpleName(),Context.MODE_PRIVATE);
    }

    boolean starred(String id){return prefs.getBoolean("star."+id,false);}

    boolean toggle(String id){
        boolean add=!starred(id);
        SharedPreferences.Editor edit=prefs.edit();
        if(add)edit.putBoolean("star."+id,true);
        else edit.remove("star."+id);
        edit.apply();
        return add;
    }

    long watched(String id){
        return prefs.getLong("seen."+id,prefs.contains("line."+id)?0L:-1L);
    }

    int position(String id){return prefs.getInt("line."+id,0);}

    void opened(String id,int count,int position){
        prefs.edit().putInt("line."+id,position).putInt("total."+id,count)
            .putLong("seen."+id,System.currentTimeMillis()).putBoolean("narration."+id,true).apply();
    }

    void save(String id,int position){
        prefs.edit().putInt("line."+id,position).apply();
    }

    String progress(String id){
        if(watched(id)<0)return "";
        int at=position(id)+1,total=prefs.getInt("total."+id,0);
        return total>=at?at+"/"+total:"第"+at+"句";
    }
}
