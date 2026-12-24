package org.dotabyss.player;

import java.io.*;
import java.nio.file.Files;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

public final class CacheCheck {
    private static void publish(File root,String id)throws IOException{
        File dir=new File(root,"pending");
        Files.createDirectory(dir.toPath());
        Files.write(new File(dir,"info.txt").toPath(),(id+" · test").getBytes(UTF_8));
        Importer.publish(dir,new File(root,"current"),new File(root,"previous"),id);
    }

    private static void check(File folder,byte[] expected)throws IOException{
        if(!Arrays.equals(expected,Files.readAllBytes(new File(folder,"upstream.json").toPath())))
            throw new AssertionError("Wrong subtitles in "+folder);
    }

    private static void scan()throws IOException{
        String a="00000000000000000000000000000001",b="00000000000000000000000000000002";
        String catalog="hmr_10000000001.txt_"+a+".bundle hmr_10000000002.txt_"+b+".bundle "+
            "hmr_10000000001.acb_"+b+".bundle hmr_10000000001_l2d_10000000001.asset_"+a+".bundle "+
            "hmr_10000000001_l2d_10000000001.prefab_"+b+".bundle hmr_10000000003.png_"+a+".bundle";
        Importer importer=new Importer(new CacheAccess(){
            public List<String> sources(){return Arrays.asList("full.game","partial.game","empty.game");}
            public byte[] catalog(String name){return catalog.getBytes(UTF_8);}
            public Set<String> hashes(String name){
                if(name.equals("full.game"))return Set.of(a,b);
                return name.equals("partial.game")?Set.of(a):Collections.emptySet();
            }
            public byte[] bundle(String name,String hash){throw new AssertionError("Scan read a bundle");}
        });
        List<Importer.Scene> list=importer.scan();
        Importer.Report full=importer.reports.get("full.game"),partial=importer.reports.get("partial.game");
        if(list.size()!=3||!list.get(0).live()||full.indexed!=2||full.models!=1||!full.gaps.isEmpty()||
            partial.local!=1||partial.missingVoice!=1||partial.missingModel!=1||partial.gaps.size()!=2||
            importer.reports.get("empty.game").local!=0)throw new AssertionError("Source counts");
    }

    public static void main(String[] args)throws IOException{
        scan();
        File root=Files.createTempDirectory("player-cache-").toFile();
        File current=new File(root,"current"), previous=new File(root,"previous");
        String a="10000000001",b="10000000002";
        byte[] first={1},second={2};
        try{
            publish(root,a);
            Importer.storeTranslation(current,a,first);
            publish(root,b);
            Importer.storeTranslation(current,b,second);
            publish(root,b);
            check(current,second);
            check(previous,first);
            publish(root,a);
            try{
                Importer.storeTranslation(current,b,second);
                throw new AssertionError("Accepted late download");
            }catch(InterruptedIOException expected){}
            check(current,first);
            check(previous,second);
            publish(root,"10000000003");
            if(new File(current,"upstream.json").exists()||root.list().length!=2)
                throw new AssertionError("Unexpected leftover cache");
            check(previous,first);
            Importer.clearOffline(root,false);
            if(previous.exists()||!current.isDirectory())throw new AssertionError("History cleanup");
            publish(root,a);
            Files.createDirectory(new File(root,"pending").toPath());
            Files.createDirectory(new File(root,"replaced").toPath());
            Files.createDirectory(new File(root,"unrelated").toPath());
            Importer.clearOffline(root,true);
            if(!Arrays.equals(root.list(),new String[]{"unrelated"}))throw new AssertionError("Cleanup scope");
        }finally{
            for(File folder:root.listFiles())Importer.clean(folder);
            Files.delete(root.toPath());
        }
    }
}
