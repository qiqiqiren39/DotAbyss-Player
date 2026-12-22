package org.dotabyss.player;

import android.os.IBinder;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

final class Importer {
    static final Pattern NAME=Pattern.compile("(?<![\\w.-])[\\w.-]*?hmr_(\\d{10,11})(?!\\d)[\\w.-]*?_([a-f0-9]{32})\\.bundle");
    final IBinder service;
    final File local;
    final Map<Integer,Map<String,File>> sources=new HashMap<>();
    Importer(IBinder service,File local){this.service=service;this.local=local;}
    static class Scene {
        final String id;
        final int source;
        final Map<String,String> parts=new TreeMap<>();
        Scene(String id,int source){this.id=id;this.source=source;}
        boolean live(){return parts.containsKey("prefab") && parts.containsKey("model");}
    }
    static byte[] read(InputStream stream) throws IOException {
        if(stream==null)throw new FileNotFoundException("未缓存");
        try(InputStream in=stream){
            int n=in.available();
            UnityBundle.check(n>0 && n<=UnityBundle.LIMIT);
            byte[] data=new byte[n];new DataInputStream(in).readFully(data);
            return data;
        }
    }
    List<Scene> scan() throws IOException {
        Map<String,Scene> found=new TreeMap<>();
        for(int i=0;i<2;i++) {
            File root=new File(local,CacheAccess.PACKAGES[i]);
            InputStream stream;
            if(service!=null)stream=CacheAccess.open(service,i,null);
            else {
                File cat=CacheAccess.catalog(root);
                if(cat==null)continue;
                stream=new FileInputStream(cat);
            }
            if(stream==null)continue;
            String catalog=new String(read(stream),StandardCharsets.ISO_8859_1);
            Map<String,File> files=new HashMap<>();
            sources.put(i,files);
            if(service==null)CacheAccess.list(root,files);
            Set<String> hashes=service==null?files.keySet():CacheAccess.hashes(service,i);
            Map<String,Scene> scenes=new TreeMap<>();
            Matcher m=NAME.matcher(catalog);
            while(m.find()){
                String hash=m.group(2),id=m.group(1),name=m.group();
                if(!hashes.contains(hash))continue;
                if(id.length()==10)id+="2";
                String key=null;
                if(name.contains(".txt_"))key="script";
                else if(name.contains(".prefab_"))key="prefab";
                else if(name.contains("l2d_"+id+".asset_"))key="model";
                else if(name.contains(".acb_"))key=name.contains("_bgv.")?"bgv":"voice";
                else if(name.contains(".png_"))key="thumb";
                else if(name.contains(".fade.asset_"))key="fade-"+hash;
                if(key==null)continue;
                if(!scenes.containsKey(id))scenes.put(id,new Scene(id,i));
                scenes.get(id).parts.put(key,hash);
            }
            for(Scene s:scenes.values())if(s.parts.containsKey("script"))found.put(i+":"+s.id,s);
        }
        List<Scene> list=new ArrayList<>(found.values());
        list.sort((a,b)->Boolean.compare(b.live(),a.live()));
        return list;
    }
    static int find(ByteBuffer b,String magic) throws IOException {
        byte[] a=b.array();int base=b.arrayOffset();
        outer:for(int i=4;i<=b.limit()-magic.length();i++){
            for(int j=0;j<magic.length();j++)if(a[base+i+j]!=magic.charAt(j))continue outer;
            return i;
        }
        return -1;
    }
    static void save(File dir,String name,ByteBuffer b,int start,int size) throws IOException {
        UnityBundle.check(start>=0 && size>0 && size<=b.limit()-start);
        try(FileOutputStream out=new FileOutputStream(new File(dir,name))){
            out.write(b.array(),b.arrayOffset()+start,size);
        }
    }
    static void clean(File folder) throws IOException {
        File[] entries=folder.listFiles();
        if(entries!=null)for(File f:entries)Files.delete(f.toPath());
        Files.deleteIfExists(folder.toPath());
    }
    String extract(Scene s,File home) throws IOException {
        File dir=new File(home,"pending"),current=new File(home,"current"),old=new File(home,"previous");
        clean(dir);
        if(!current.exists() && old.exists())Files.move(old.toPath(),current.toPath());
        if(home.getUsableSpace()<512L<<20)throw new IOException("空间不足，至少预留 512 MiB");
        if(!dir.mkdir())throw new IOException("无法创建临时目录");
        int[] clips={0}, textures={0};
        try {
            for(Map.Entry<String,String> entry:s.parts.entrySet()){
                String key=entry.getKey(),hash=entry.getValue();
                byte[] bundle=read(service==null?new FileInputStream(sources.get(s.source).get(hash)):CacheAccess.open(service,s.source,hash));
                UnityBundle.unpack(bundle,(type,b)->{
                    if(type==49 && key.equals("script")){
                        UnityBundle.field(b);UnityBundle.align(b,4);
                        Files.write(new File(dir,"story.txt").toPath(),UnityBundle.field(b));
                    }else if(type==114 && key.equals("model")){
                        int pos=find(b,"MOC3");
                        if(pos>=4)save(dir,"model.moc3",b,pos,b.getInt(pos-4));
                    }else if(type==114 && (key.equals("voice")||key.equals("bgv"))){
                        int pos=find(b,"@UTF");
                        if(pos>=4)save(dir,key+".acb",b,pos,8+b.order(ByteOrder.BIG_ENDIAN).getInt(pos+4));
                    }else if(type==74)save(dir,"clip-"+(++clips[0])+".bin",b,0,b.limit());
                    else if(type==114 && key.startsWith("fade-"))save(dir,key+".bin",b,0,b.limit());
                    else if(type==28)save(dir,key+"-"+(++textures[0])+".tex",b,0,b.limit());
                    else if(type==-1)save(dir,key+".resS",b,0,b.limit());
                });
            }
            File script=new File(dir,"story.txt");
            UnityBundle.check(script.length()>0);
            if(s.live())UnityBundle.check(new File(dir,"model.moc3").length()>0 && new File(dir,"prefab.resS").length()>0);
            for(String k:new String[]{"voice","bgv"})if(s.parts.containsKey(k))UnityBundle.check(new File(dir,k+".acb").length()>0);
            String summary=s.id+" · "+s.parts.size()+" 包 · "+clips[0]+" 段内嵌动作 · "+textures[0]+" 张纹理 · "+script.length()+" 字节脚本";
            Files.write(new File(dir,"info.txt").toPath(),summary.getBytes(StandardCharsets.UTF_8));
            clean(old);
            if(current.exists())Files.move(current.toPath(),old.toPath());
            try{Files.move(dir.toPath(),current.toPath());}
            catch(IOException e){if(old.exists())Files.move(old.toPath(),current.toPath());throw e;}
            File prev=new File(old,"info.txt");
            if(prev.isFile() && new String(Files.readAllBytes(prev.toPath()),StandardCharsets.UTF_8).startsWith(s.id+" "))clean(old);
            return summary;
        }finally{clean(dir);}
    }
}
