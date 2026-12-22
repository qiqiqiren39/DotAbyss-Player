package org.dotabyss.player;

import java.io.*;
import java.util.*;
import java.nio.file.Files;

interface CacheAccess {
    String[] PACKAGES={"jp.co.fanzagames.dotabyss_x_a.patcher","jp.co.fanzagames.dotabyss_x_a"};
    byte[] catalog(int source) throws IOException;
    Set<String> hashes(int source) throws IOException;
    byte[] bundle(int source,String hash) throws IOException;

    final class Local implements CacheAccess {
        private final File home;
        private final Map<Integer,Map<String,File>> index=new HashMap<>();
        Local(File home){this.home=home;}
        private byte[] read(File p) throws IOException {
            UnityBundle.check(p.length()>0 && p.length()<=UnityBundle.LIMIT);
            return Files.readAllBytes(p.toPath());
        }
        public byte[] catalog(int source)throws IOException {
            File[] list=new File(home,PACKAGES[source]+"/com.unity.addressables").listFiles();
            File best=null;
            if(list!=null)for(File f:list)if(f.getName().matches("-?\\d+\\.bin") &&
                (best==null || f.lastModified()>best.lastModified()))best=f;
            return best==null?null:read(best);
        }
        public Set<String> hashes(int source){
            Map<String,File> files=new HashMap<>();
            index.put(source,files);
            File[] dirs=new File(home,PACKAGES[source]+"/UnityCache/Shared").listFiles();
            if(dirs!=null)for(File dir:dirs){
                File[] versions=dir.listFiles();
                if(versions!=null)for(File v:versions)if(v.getName().matches("[a-f0-9]{32}"))
                    files.put(v.getName(),new File(v,"__data"));
            }
            return files.keySet();
        }
        public byte[] bundle(int source,String hash)throws IOException{return read(index.get(source).get(hash));}
    }
}
