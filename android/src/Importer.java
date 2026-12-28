package org.dotabyss.player;


import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

final class Importer {
    static final Pattern NAME=Pattern.compile("hmr_(\\d{10,11})(?!\\d)[\\w.-]*?_([a-f0-9]{32})\\.bundle");
    private static final Pattern SHARED=Pattern.compile(
        "(?:_novel_(?:se_|transition_textures_)?((?:tra[0-9]{2}\\.png|abg[a-z0-9_]+\\.png|se[0-9]+\\.acb))|(bgm[0-9]+\\.awb|charastand(?:[0-9]{7,9}[gx]?|_prefabs_emo_[a-z]+)\\.prefab))_([a-f0-9]{32})");
    private final Map<String,Map<String,String>> extras=new HashMap<>();
    final Map<String,Report> reports=new TreeMap<>();
    static final class Report {
        int indexed,local,models,missingModel,missingVoice,missingBgv;
        final List<String> gaps=new ArrayList<>();
        void add(Scene scene){
            if(!scene.expected.contains("script"))return;
            indexed++;
            List<String> missing=new ArrayList<>();
            if(scene.parts.containsKey("script"))local++;
            else missing.add("脚本");
            if(scene.live())models++;
            else if(scene.expected.contains("prefab")||scene.expected.contains("model")){
                missingModel++;
                missing.add("模型");
            }
            if(scene.missing("voice")){missingVoice++;missing.add("语音");}
            if(scene.missing("bgv")){missingBgv++;missing.add("背景语音");}
            if(!missing.isEmpty())gaps.add(scene.id+"   缺 "+String.join("、",missing));
        }
    }
    private final CacheAccess source;
    Importer(CacheAccess source){this.source=source;}
    static class Scene {
        final String id;
        final String source;
        final Set<String> expected=new HashSet<>();
        boolean missing(String key){return expected.contains(key)&&!parts.containsKey(key);}
        final Map<String,String> parts=new TreeMap<>();
        Scene(String id,String source){this.id=id;this.source=source;}
        boolean live(){return parts.containsKey("prefab") && parts.containsKey("model");}
    }
    private static boolean filenameChar(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' ||
            c >= '0' && c <= '9' || c == '_' || c == '.' || c == '-';
    }
    List<Scene> scan() throws IOException {
        extras.clear();
        reports.clear();
        Map<String,Scene> found=new TreeMap<>();
        for(String i:source.sources()) {
            byte[] bytes=source.catalog(i);
            if(bytes==null)continue;
            String catalog=new String(bytes,StandardCharsets.ISO_8859_1);
            Set<String> hashes=null;
            Map<String,Scene> scenes=new TreeMap<>();
            Matcher m=NAME.matcher("");
            // Avoid running a regex over every byte of the binary catalog.
            for(int at=catalog.indexOf("hmr_");at>=0;at=catalog.indexOf("hmr_",at+4)){
                int end=at+4;
                while(end<catalog.length() && filenameChar(catalog.charAt(end)))end++;
                if(!m.reset(catalog.substring(at,end)).lookingAt())continue;
                String hash=m.group(2),id=m.group(1);
                if(hashes==null)hashes=source.hashes(i);
                int start=at;
                while(start>0 && filenameChar(catalog.charAt(start-1)))start--;
                String name=catalog.substring(start,at+m.end());
                if(id.length()==10)id+="2";
                String key=null;
                if(name.contains(".txt_"))key="script";
                else if(name.contains("l2d_"+id+".prefab_"))key="prefab";
                else if(name.contains("l2d_"+id+".asset_"))key="model";
                else if(name.contains(".acb_"))key=name.contains("_bgv.")?"bgv":"voice";
                else if(name.contains(".png_"))key="thumb";
                else if(name.contains(".fade.asset_"))key="fade-"+hash;
                if(key==null)continue;
                if(!scenes.containsKey(id))scenes.put(id,new Scene(id,i));
                Scene scene=scenes.get(id);
                scene.expected.add(key);
                if(hashes.contains(hash))scene.parts.put(key,hash);
            }
            if(hashes!=null){
                Map<String,String> shared=new HashMap<>();
                Matcher match=SHARED.matcher(catalog);
                while(match.find())if(hashes.contains(match.group(3))){
                    String file=match.group(1)!=null?match.group(1):match.group(2);
                    shared.put(file.substring(0,file.indexOf('.')),match.group(3));
                }
                extras.put(i,shared);
            }
            Report report=new Report();
            for(Scene s:scenes.values()){
                report.add(s);
                if(s.parts.containsKey("script"))found.put(i+":"+s.id,s);
            }
            if(report.indexed>0)reports.put(i,report);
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
    private static Set<String> dependencies(File script)throws IOException{
        Set<String> requested=new LinkedHashSet<>();
        for(String row:Files.readAllLines(script.toPath())){
            String[] fields=row.trim().split(",",7);
            if(fields.length>=3 && fields[0].equalsIgnoreCase("charaload"))
                requested.add("charastand"+fields[2].toLowerCase(Locale.ROOT));
            if(fields.length>=3 && fields[0].toLowerCase(Locale.ROOT).matches("(?:async)?charaemo"))
                requested.add("charastand_prefabs_emo_"+fields[2].toLowerCase(Locale.ROOT));
            if(fields.length>=2 && fields[0].toLowerCase(Locale.ROOT).matches("(?:async)?transition(?:cross)?fade"))
                requested.add(fields[1].trim().toLowerCase(Locale.ROOT));
            if(fields.length>=2 && fields[0].equalsIgnoreCase("subimage")){
                String file=fields[1].substring(fields[1].lastIndexOf('/')+1).toLowerCase(Locale.ROOT);
                if(file.matches("abg[a-z0-9_]+"))requested.add(file);
            }
            if(fields.length>=2 && fields[0].equalsIgnoreCase("bg"))requested.add(fields[1]);
            if(fields.length>=3 && fields[0].toLowerCase(Locale.ROOT).matches("(?:async)?(?:bgmplay|seplay)"))
                requested.add(fields[2]);
            if(fields.length>=5 && fields[0].toLowerCase(Locale.ROOT).matches("(?:async)?bgmplayworkunit"))
                requested.add(fields[4]);
            if(fields.length>=4 && fields[0].toLowerCase(Locale.ROOT).matches("(?:async)?seplayingame"))
                requested.add(fields[3].isEmpty()?fields[2]:fields[3]);
        }
        return requested;
    }

    // Shared outputs are immutable. Keep only references to committed directories.
    static final class SharedFiles {
        private final Map<String,File> sources=new HashMap<>();

        void index(File home)throws IOException{
            for(String id:OfflineStore.ids(home)){
                File dir=OfflineStore.folder(home,id);
                try{
                    Map<String,String> verified=ArchiveCheck.verify(dir);
                    verified.forEach((key,hash)->sources.putIfAbsent(key+":"+hash,dir));
                }catch(IOException ignored){ /* Incomplete imports cannot supply shared files. */ }
            }
        }

        void remember(File folder,Map<String,String> available,Set<String> requested){
            sources.values().removeIf(folder::equals);
            for(String key:requested)if(available.containsKey(key))
                sources.put(key+":"+available.get(key),folder);
        }

        boolean link(File dir,String key,String hash,String suffix)throws IOException{
            File source=sources.get(key+":"+hash);
            if(source==null)return false;
            File main=new File(source,key+suffix),extra=new File(source,key+".resS");
            if(main.length()==0)return false;
            Path target=new File(dir,main.getName()).toPath();
            boolean linked=false;
            try{
                Files.createLink(target,main.toPath());
                linked=true;
                if(extra.isFile())Files.createLink(new File(dir,extra.getName()).toPath(),extra.toPath());
                return true;
            }catch(IOException|UnsupportedOperationException e){
                if(linked)Files.delete(target);
                return false;
            }
        }
    }

    interface Progress {
        default SharedFiles sharedFiles(){return null;}
        void update(String phase,int completed,int total)throws InterruptedIOException;
        default void beforePublish()throws InterruptedIOException{}
    }

    private int optional(Scene scene,File dir,Set<String> requested,Progress progress)throws IOException{
        Map<String,String> shared=extras.getOrDefault(scene.source,Collections.emptyMap());
        int imported=0,index=0;
        for(String key:requested){
            progress.update("公共资源",index++,requested.size());
            String hash=shared.get(key);
            if(hash==null || dir.getUsableSpace()<(256L<<20))continue;
            try{
                String suffix=key.startsWith("charastand")?".bundle":key.startsWith("bgm")?".awb":
                    key.startsWith("se")?".acb":".tex";
                SharedFiles files=progress.sharedFiles();
                if(files!=null&&files.link(dir,key,hash,suffix)){
                    imported++;
                    continue;
                }
                byte[] bundle=source.bundle(scene.source,hash);
                if(key.startsWith("charastand")){
                    Files.write(new File(dir,key+".bundle").toPath(),bundle);
                }else if(key.startsWith("bgm")){
                    if(bundle.length>16 && ByteBuffer.wrap(bundle).getInt()==0x41465332)
                        Files.write(new File(dir,key+".awb").toPath(),bundle);
                }else UnityBundle.unpack(bundle,(type,b)->{
                    if(type==114 && key.startsWith("se")){
                        int pos=find(b,"@UTF");
                        if(pos>=4)save(dir,key+".acb",b,pos,8+b.order(ByteOrder.BIG_ENDIAN).getInt(pos+4));
                    }else if(key.startsWith("abg")||key.startsWith("tra")){
                        if(type==28)save(dir,key+".tex",b,0,b.limit());
                        if(type==-1)save(dir,key+".resS",b,0,b.limit());
                    }
                });
                if(new File(dir,key+suffix).length()>0)imported++;
            }catch(IOException|RuntimeException e){
                for(String suffix:new String[]{".bundle",".awb",".acb",".tex",".resS"})
                    Files.deleteIfExists(new File(dir,key+suffix).toPath());
            }
        }
        return imported;
    }

    // Only record dependencies used by this script. A new unrelated download
    // should not invalidate this story.
    static List<String> manifest(Scene scene,Map<String,String> shared,File dir)throws IOException{
        List<String> lines=new ArrayList<>();
        lines.add("v1 "+scene.source+" "+scene.id);
        scene.parts.forEach((key,value)->lines.add(key+" "+value));
        for(String key:dependencies(new File(dir,"story.txt")))
            lines.add("shared "+key+" "+shared.get(key));
        File[] files=dir.listFiles();
        if(files==null)throw new IOException("无法读取解包目录");
        Arrays.sort(files);
        for(File file:files){
            String name=file.getName();
            if(name.equals("manifest.txt")||name.equals("upstream.json")||name.equals("upstream.tmp"))continue;
            lines.add("file "+name+" "+file.length());
        }
        return lines;
    }

    boolean matches(Scene scene,File dir){
        File marker=new File(dir,"manifest.txt");
        try{
            if(!marker.isFile()||!contains(dir,scene.id))return false;
            Map<String,String> shared=extras.getOrDefault(scene.source,Collections.emptyMap());
            if(!Files.readAllLines(marker.toPath()).equals(manifest(scene,shared,dir)))return false;
            byte[] translation=source.translation(scene.source,scene.id);
            File local=new File(dir,"zh.json");
            return translation==null?!local.exists():local.length()==translation.length&&
                local.isFile()&&Arrays.equals(translation,Files.readAllBytes(local.toPath()));
        }catch(IOException e){return false;}
    }

    // Activity recreation can briefly leave two workers alive.
    static final Object importLock=new Object();

    String extract(Scene s,File home)throws IOException{
        return extract(s,home,(phase,index,total)->{});
    }

    String extract(Scene s,File home,Progress progress)throws IOException{
        synchronized(importLock){return extractLocked(s,home,progress);}
    }

    private String extractLocked(Scene s,File home,Progress progress)throws IOException{
        OfflineStore.recover(home);
        File dir=new File(home,"pending");
        if(home.getUsableSpace()<512L<<20)throw new IOException("空间不足，至少预留 512 MiB");
        if(!dir.mkdir())throw new IOException("无法创建临时目录");
        int[] clips={0}, textures={0};
        try {
            int index=0;
            for(Map.Entry<String,String> entry:s.parts.entrySet()){
                progress.update("剧情包",index++,s.parts.size());
                String key=entry.getKey(),hash=entry.getValue();
                byte[] bundle=source.bundle(s.source,hash);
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
            Set<String> requested=dependencies(script);
            int shared=optional(s,dir,requested,progress);
            progress.update("核对字幕",0,0);
            byte[] translation=null;
            try{translation=source.translation(s.source,s.id);}catch(IOException ignored){}
            if(translation!=null)Files.write(new File(dir,"zh.json").toPath(),translation);
            String summary=s.id+" · "+s.parts.size()+" 个剧情包 · "+shared+" 个公共资源"+(translation!=null?" · 中文":"")
                +(s.live()?" · "+clips[0]+" 段内嵌动作 · "+textures[0]+" 张纹理":"");
            Files.write(new File(dir,"info.txt").toPath(),(summary+"\n"+s.source).getBytes(StandardCharsets.UTF_8));
            Map<String,String> available=extras.getOrDefault(s.source,Collections.emptyMap());
            // A partially failed optional import should be retried next time.
            boolean complete=shared==requested.stream().filter(available::containsKey).count();
            if(!complete&&progress.sharedFiles()!=null)throw new IOException("公共资源读取失败");
            if(complete)
                Files.write(new File(dir,"manifest.txt").toPath(),manifest(s,available,dir));
            progress.beforePublish();
            OfflineStore.publish(home,s.id);
            if(progress.sharedFiles()!=null)
                progress.sharedFiles().remember(OfflineStore.folder(home,s.id),available,requested);
            return summary;
        }finally{clean(dir);}
    }

    private static boolean contains(File folder,String id)throws IOException{
        File info=new File(folder,"info.txt");
        return info.isFile()&&new String(Files.readAllBytes(info.toPath()),StandardCharsets.UTF_8).startsWith(id+" ");
    }

    static synchronized void storeTranslation(File folder,String id,byte[] bytes)throws IOException{
        if(Thread.currentThread().isInterrupted()||!contains(folder,id))throw new InterruptedIOException();
        if(bytes.length>1024*1024)throw new IOException("Oversized subtitle cache");
        Path tmp=new File(folder,"upstream.tmp").toPath();
        try{
            Files.write(tmp,bytes);
            Files.move(tmp,new File(folder,"upstream.json").toPath(),StandardCopyOption.ATOMIC_MOVE);
        }finally{Files.deleteIfExists(tmp);}
    }
}
