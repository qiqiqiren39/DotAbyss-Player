package org.dotabyss.player;

import java.io.*;
import java.util.*;
import java.nio.file.Files;

interface CacheAccess {
    static boolean validPackage(String name){
        return name.matches("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+");
    }
    List<String> sources() throws IOException;
    byte[] catalog(String source) throws IOException;
    Set<String> hashes(String source) throws IOException;
    byte[] bundle(String source,String hash) throws IOException;

    default byte[] translation(String source,String id)throws IOException{return null;}

    final class Local implements CacheAccess {
        private final File home;
        private final Map<String,Map<String,File>> index=new HashMap<>();
        Local(File home){this.home=home;}
        public List<String> sources(){
            index.clear();
            List<String> result=new ArrayList<>();
            File[] dirs=home.listFiles();
            if(dirs!=null)for(File dir:dirs)if(validPackage(dir.getName()) &&
                new File(dir,"UnityCache/Shared").isDirectory())result.add(dir.getName());
            Collections.sort(result);
            return result;
        }
        private byte[] read(File p) throws IOException {
            UnityBundle.check(p.length()>0 && p.length()<=UnityBundle.LIMIT);
            return Files.readAllBytes(p.toPath());
        }
        public byte[] catalog(String source)throws IOException {
            File[] list=new File(home,source+"/com.unity.addressables").listFiles();
            File best=null;
            if(list!=null)for(File f:list)if(f.getName().matches("-?\\d+\\.bin") &&
                (best==null || f.lastModified()>best.lastModified()))best=f;
            return best==null?null:read(best);
        }
        public Set<String> hashes(String source){
            Map<String,File> files=new HashMap<>();
            index.put(source,files);
            File[] dirs=new File(home,source+"/UnityCache/Shared").listFiles();
            if(dirs!=null)for(File dir:dirs){
                File[] versions=dir.listFiles();
                if(versions!=null)for(File v:versions)if(v.getName().matches("[a-f0-9]{32}")){
                    File data=new File(v,"__data");
                    if(data.isFile())files.put(v.getName(),data);
                    else{
                        File[] music=v.listFiles(f->f.getName().matches("bgm[0-9]+\\.awb_"+v.getName()));
                        if(music!=null && music.length==1)files.put(v.getName(),music[0]);
                    }
                }
            }
            return files.keySet();
        }
        public byte[] bundle(String source,String hash)throws IOException{return read(index.get(source).get(hash));}
    }
}
