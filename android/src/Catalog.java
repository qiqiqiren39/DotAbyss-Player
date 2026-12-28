package org.dotabyss.player;

import java.io.*;
import java.util.*;

/** Snapshot built on the disk worker. No connection to a game is needed. */
final class Catalog {
    static final class Entry {
        final String id,role,chapter;
        final boolean live,voice,chinese;
        final long added;
        Entry(File home,String id){
            this.id=id;
            role=id.substring(0,6);
            chapter=id.substring(0,10);
            File dir=OfflineStore.folder(home,id);
            live=new File(dir,"model.moc3").length()>0;
            voice=new File(dir,"voice.acb").length()>0;
            chinese=new File(dir,"upstream.json").length()>0||new File(dir,"zh.json").length()>0;
            File info=new File(dir,"info.txt");
            added=info.lastModified();
        }
        String label(){
            String section=live?"Live2D":id.endsWith("1")?"序幕":id.endsWith("3")?"尾声":"剧情";
            return "第 "+Integer.parseInt(id.substring(8,10))+" 章 · "+section;
        }
    }
    final List<Entry> all=new ArrayList<>();
    final Map<String,ArrayList<String>> roles=new LinkedHashMap<>();
    final Map<String,File> covers=new HashMap<>();
    int chinese,live;
    Catalog(File home,List<String> ids){
        for(String id:new TreeSet<>(ids)){
            Entry e=new Entry(home,id);
            all.add(e);
            if(e.chinese)chinese++;
            if(e.live)live++;
            roles.computeIfAbsent(e.role,k->new ArrayList<>()).add(id);
            File dir=OfflineStore.folder(home,id);
            if(new File(dir,"thumb.resS").length()>0){
                covers.put(e.chapter,dir);
                covers.putIfAbsent(e.role,dir);
            }
        }
    }
}
