package org.dotabyss.player;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Flat, bounded story archives. Only commit after a complete, verified entry list. */
final class Portable {
    interface Progress { void check()throws IOException; }
    private static final long MAX_FILE=64L<<20,MAX_STORY=512L<<20;
    private static long copy(InputStream in,OutputStream out,long size,Progress progress)throws IOException{
        long limit=size;
        byte[] buffer=new byte[65536];
        for(int n;(n=in.read(buffer))!=-1;){
            progress.check();
            if((size-=n)<0)throw new IOException("文件超出清单大小");
            out.write(buffer,0,n);
        }
        return limit-size;
    }
    private static void validate(String name,long bytes)throws IOException{
        if(!name.matches("[a-zA-Z0-9_-]{1,140}[.][a-zA-Z0-9]{1,10}")||bytes<0||bytes>MAX_FILE)
            throw new IOException("文件名或大小异常");
    }
    static void write(File dir,OutputStream output,Progress progress)throws IOException{
        try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(output,65536))){
            zip.setLevel(1);
            File[] files=dir.listFiles(f->!f.getName().endsWith(".tmp"));
            if(files==null||files.length>2048)throw new IOException("无法读取剧情");
            long total=0;
            Arrays.sort(files);
            for(File f:files){
                long size=f.length();
                validate(f.getName(),size);
                if((total+=size)>MAX_STORY)throw new IOException("剧情过大");
                zip.putNextEntry(new ZipEntry(f.getName()));
                try(InputStream in=Files.newInputStream(f.toPath())){
                    if(copy(in,zip,size,progress)!=size)throw new IOException("文件不完整");
                }
                zip.closeEntry();
            }
            zip.putNextEntry(new ZipEntry("done-"+dir.getName()));
            zip.closeEntry();
        }
    }

    static boolean restore(File home,String id,InputStream input,Progress progress)throws IOException{
        try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(input,65536))){
            synchronized(Importer.importLock){
                File target=OfflineStore.folder(home,id);
                if(target.exists())return false;
                OfflineStore.recover(home);
                if(target.exists())return false;
                File pending=new File(home,"pending");
                Files.createDirectory(pending.toPath());
                try{
                    long total=0;
                    Set<String> names=new HashSet<>();
                    for(;;){
                        progress.check();
                        ZipEntry entry=zip.getNextEntry();
                        if(entry==null)throw new IOException("剧情包不完整");
                        if(entry.getName().equals("done-"+id)){
                            if(zip.read()!=-1||zip.getNextEntry()!=null)throw new IOException("剧情包尾部异常");
                            break;
                        }
                        String name=entry.getName();
                        validate(name,0);
                        if(!names.add(name)||names.size()>2048)throw new IOException("目录异常");
                        long available=home.getUsableSpace()-(512L<<20);
                        if(available<=0)throw new IOException("可用空间不足");
                        try(OutputStream out=Files.newOutputStream(new File(pending,name).toPath(),StandardOpenOption.CREATE_NEW)){
                            total+=copy(zip,out,Math.min(available,Math.min(MAX_FILE,MAX_STORY-total)),progress);
                        }
                    }
                    File info=new File(pending,"info.txt");
                    if(info.length()>65536||!new String(Files.readAllBytes(info.toPath()),java.nio.charset.StandardCharsets.UTF_8).startsWith(id+" ")||
                        new File(pending,"story.txt").length()==0)throw new IOException("剧情编号或脚本异常");
                    if(names.contains("manifest.txt"))ArchiveCheck.verify(pending,id);
                    progress.check();
                    OfflineStore.publish(home,id);
                    return true;
                }finally{Importer.clean(pending);}
            }
        }
    }
}
