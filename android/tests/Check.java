package org.dotabyss.player;

import java.io.File;
import java.util.List;

public class Check {
    public static void main(String[] args) throws Exception {
        File home=new File(args[0]);
        Importer importer=new Importer(new CacheAccess.Local(home));
        List<Importer.Scene> scenes=importer.scan();
        if(scenes.isEmpty())throw new AssertionError("No scripts");
        for(Importer.Scene s:scenes){
            System.out.println(importer.extract(s,home));
            if(s.live() && !new File(OfflineStore.folder(home,s.id),"clip-1.bin").isFile() &&
                s.parts.keySet().stream().noneMatch(k->k.startsWith("fade-")))
                throw new AssertionError("No motions");
        }
    }
}
