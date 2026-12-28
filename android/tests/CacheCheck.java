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
        OfflineStore.publish(root,id);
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

    private static void reuse(File root)throws IOException{
        File current=OfflineStore.folder(root,"10000000001"),pending=new File(root,"pending");
        Importer importer=new Importer(new CacheAccess.Local(root));
        Importer.Scene scene=new Importer.Scene("10000000001","first.game");
        scene.parts.put("script","version1");
        publish(root,scene.id);
        File story=new File(current,"story.txt");
        Files.write(story.toPath(),"bg,abg01".getBytes(UTF_8));
        File marker=new File(current,"manifest.txt");
        Files.write(marker.toPath(),Importer.manifest(scene,Collections.emptyMap(),current));
        Importer.storeTranslation(current,scene.id,new byte[]{1});
        if(!importer.matches(scene,current))throw new AssertionError("Upstream should be independent");
        Importer.Scene other=new Importer.Scene(scene.id,"other.game");
        other.parts.putAll(scene.parts);
        if(importer.matches(other,current))throw new AssertionError("Wrong source");
        scene.parts.put("script","version2");
        if(importer.matches(scene,current))throw new AssertionError("Outdated script");
        scene.parts.put("script","version1");
        if(Importer.manifest(scene,Map.of("abg01","new"),current).equals(Files.readAllLines(marker.toPath())))
            throw new AssertionError("New shared resource ignored");
        Files.move(current.toPath(),new File(root,"replaced").toPath());
        Files.createDirectory(pending.toPath());
        OfflineStore.recover(root);
        if(pending.exists()||!importer.matches(scene,current))throw new AssertionError("Recovery failed");
        try{
            importer.extract(scene,root,(phase,index,total)->{throw new InterruptedIOException();});
            throw new AssertionError("Cancellation ignored");
        }catch(InterruptedIOException expected){}
        if(pending.exists()||!importer.matches(scene,current))throw new AssertionError("Cancellation changed cache");
        Files.write(story.toPath(),new byte[0]);
        if(importer.matches(scene,current))throw new AssertionError("Truncated script");
        Importer.clean(current);
    }

    private static void batch(){
        List<Importer.Scene> scenes=new ArrayList<>();
        for(int i=0;i<267;i++)for(int segment=1;segment<=3;segment++){
            Importer.Scene scene=new Importer.Scene((1000000000+i)+""+segment,"game");
            if(segment==2){
                scene.parts.put("prefab","p");
                scene.parts.put("model","m");
            }
            scenes.add(scene);
        }
        class Job implements BatchImport.Job {
            final Set<String> saved=new HashSet<>();
            int limit=3;
            long free=BatchImport.RESERVE;
            public boolean cancelled(){return saved.size()>=limit;}
            public long free(){return free;}
            public boolean save(Importer.Scene scene,int number)throws IOException{
                if(number==5)throw new IOException();
                return saved.add(scene.id);
            }
        }
        Job job=new Job();
        BatchImport first=new BatchImport();
        first.run(scenes,job);
        if(first.added!=3||first.stop.isEmpty())throw new AssertionError("Cancellation");
        job.limit=1000;
        scenes.get(3).expected.add("voice");
        BatchImport resume=new BatchImport();
        resume.run(scenes,job);
        if(resume.reused!=3||resume.added!=796||resume.failed.size()!=2||job.saved.size()!=799)
            throw new AssertionError("All segments and resume");
        job.free--;
        BatchImport low=new BatchImport();
        low.run(scenes,job);
        if(low.stop.isEmpty()||low.reused!=0)throw new AssertionError("Low storage");
    }

    public static void main(String[] args)throws IOException{
        scan();
        batch();
        File root=Files.createTempDirectory("player-cache-").toFile();
        String a="10000000001",b="10000000002",c="10000000003";
        File first=OfflineStore.folder(root,a),second=OfflineStore.folder(root,b);
        try{
            OfflineStore.recover(root);
            reuse(root);
            publish(root,a);
            Importer.storeTranslation(first,a,new byte[]{1});
            publish(root,b);
            Importer.storeTranslation(second,b,new byte[]{2});
            Files.move(first.toPath(),new File(root,"previous").toPath());
            Files.move(second.toPath(),new File(root,"current").toPath());
            OfflineStore.recover(root);
            OfflineStore.recover(root);
            Importer.SharedFiles shared=new Importer.SharedFiles();
            Files.write(new File(first,"abg01.tex").toPath(),new byte[]{1});
            Files.write(new File(first,"abg01.resS").toPath(),new byte[]{2});
            shared.remember(first,Map.of("abg01","v1"),Set.of("abg01"));
            if(shared.link(second,"abg01","v2",".tex")||!shared.link(second,"abg01","v1",".tex"))
                throw new AssertionError("Shared resource version");
            publish(root,c);
            publish(root,a);
            if(!OfflineStore.ids(root).equals(Arrays.asList(a,b,c)))throw new AssertionError("Lost story");
            if(new File(second,"abg01.resS").length()!=1||new File(second,"abg01.tex").length()!=1)
                throw new AssertionError("Replacement removed shared files");
            check(first,new byte[]{1});
            check(second,new byte[]{2});
            Catalog catalog=new Catalog(root,Arrays.asList(c,b,a));
            if(!catalog.roles.get("100000").equals(Arrays.asList(a,b,c))||catalog.chinese!=2)
                throw new AssertionError("Offline grouping");
            ArchiveCheck archive=new ArchiveCheck();
            Map<String,String> assets=Map.of("abg01","00000000000000000000000000000001");
            File file=new File(first,"abg01.tex");
            Files.write(file.toPath(),new byte[]{1});
            Files.write(new File(first,"abg01.resS").toPath(),new byte[]{3});
            Files.write(new File(first,"story.txt").toPath(),"bg,abg01".getBytes(UTF_8));
            Files.write(new File(first,"manifest.txt").toPath(),
                Importer.manifest(new Importer.Scene(a,"game"),assets,first));
            if(!ArchiveCheck.verify(first).equals(assets))throw new AssertionError("Missing shared dependency");
            archive.compact(root,first,assets);
            archive.compact(root,second,assets);
            if(archive.saved!=1||!Files.isSameFile(file.toPath(),new File(second,"abg01.tex").toPath())
                ||Files.readAllBytes(new File(second,"abg01.resS").toPath())[0]!=2)
                throw new AssertionError("Unsafe merge");
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            Portable.write(first,bytes,()->{});
            byte[] zip=bytes.toByteArray();
            File target=Files.createTempDirectory("restore-").toFile();
            try{
                try{
                    Portable.restore(target,a,new ByteArrayInputStream(zip,0,zip.length/2),()->{});
                    throw new AssertionError("Truncated package accepted");
                }catch(IOException expected){}
                if(!OfflineStore.ids(target).isEmpty()||new File(target,"pending").exists())
                    throw new AssertionError("Incomplete story was published");
                if(!Portable.restore(target,a,new ByteArrayInputStream(zip),()->{})||
                    Portable.restore(target,a,new ByteArrayInputStream(zip),()->{}))
                    throw new AssertionError("Migration not idempotent");
                ArchiveCheck.verify(OfflineStore.folder(target,a));
                check(OfflineStore.folder(target,a),new byte[]{1});
            }finally{
                OfflineStore.delete(target,OfflineStore.ids(target));
                Importer.clean(new File(target,"offline"));
                Importer.clean(target);
            }
            if(!ReleaseVersion.newer(ReleaseVersion.parse("android-v1.10.0"),"1.9.9")||
                ReleaseVersion.newer(ReleaseVersion.parse("v1.1.0"),"1.1.0")||
                !ReleaseVersion.parse("v1.11.0-beta").isEmpty())throw new AssertionError("Version ordering");
            Files.write(new File(first,"story.txt").toPath(),new byte[]{1});
            try{
                ArchiveCheck.verify(first);
                throw new AssertionError("Damaged file accepted");
            }catch(IOException expected){}
            Files.createDirectory(new File(root,"unrelated").toPath());
            try{
                OfflineStore.delete(root,Arrays.asList(a,"../unrelated"));
                throw new AssertionError("Invalid ID accepted");
            }catch(IllegalArgumentException expected){}
            check(first,new byte[]{1});
            OfflineStore.delete(root,Collections.singletonList(b));
            if(file.length()!=1)throw new AssertionError("Shared file lost after deletion");
            if(!OfflineStore.ids(root).equals(Arrays.asList(a,c)))throw new AssertionError("Wrong deletion");
            try{
                Importer.storeTranslation(second,b,new byte[]{3});
                throw new AssertionError("Accepted late download");
            }catch(InterruptedIOException expected){}
            Files.move(first.toPath(),new File(root,"discard").toPath());
            OfflineStore.recover(root);
            if(!OfflineStore.ids(root).equals(Collections.singletonList(c)))throw new AssertionError("Deleted story returned");
            publish(root,b);
            OfflineStore.delete(root,OfflineStore.ids(root));
            if(!OfflineStore.ids(root).isEmpty()||!new File(root,"unrelated").exists())
                throw new AssertionError("Wrong cleanup scope");
        }finally{
            for(String id:OfflineStore.ids(root))Importer.clean(OfflineStore.folder(root,id));
            for(File folder:root.listFiles())Importer.clean(folder);
            Files.delete(root.toPath());
        }
    }
}
