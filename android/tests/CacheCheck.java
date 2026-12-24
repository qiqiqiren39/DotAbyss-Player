package org.dotabyss.player;

import java.io.*;
import java.nio.file.Files;
import java.util.Arrays;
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

    public static void main(String[] args)throws IOException{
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
        }finally{
            for(File folder:root.listFiles())Importer.clean(folder);
            Files.delete(root.toPath());
        }
    }
}
