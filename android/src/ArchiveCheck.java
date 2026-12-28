package org.dotabyss.player;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Check the import manifest. Only immutable shared outputs may be linked. */
final class ArchiveCheck {
    static Map<String,String> verify(File folder)throws IOException{
        return verify(folder,folder.getName());
    }
    static Map<String,String> verify(File folder,String id)throws IOException{
        Map<String,String> shared=new HashMap<>();
        if(new File(folder,"story.txt").length()==0)throw new IOException("脚本缺失");
        File marker=new File(folder,"manifest.txt");
        if(!marker.isFile())throw new IOException("清单缺失，请重新导入");
        List<String> lines=Files.readAllLines(marker.toPath());
        if(lines.isEmpty()||!lines.get(0).startsWith("v1 ")||!lines.get(0).endsWith(" "+id))
            throw new IOException("清单编号不符");
        boolean script=false;
        for(String line:lines){
            String[] fields=line.split(" ");
            if(fields.length!=3)continue;
            String name=fields[1];
            if(line.startsWith("shared ")&&fields[2].matches("[a-f0-9]{32}")&&name.matches("[a-z0-9_]+"))
                shared.put(name,fields[2]);
            if(line.startsWith("file ")){
                if(!name.matches("[a-zA-Z0-9_.-]+"))throw new IOException("文件名异常");
                if(name.equals("story.txt"))script=true;
                File f=new File(folder,name);
                if(!f.isFile()||!Long.toString(f.length()).equals(fields[2]))throw new IOException("缺失或大小异常 "+name);
            }
        }
        if(!script)throw new IOException("清单不完整");
        return shared;
    }

    private final Map<String,Path> known=new HashMap<>();
    long saved;
    void compact(File home,File dir,Map<String,String> shared)throws IOException{
        File[] files=dir.listFiles();
        if(files==null)throw new IOException("目录不可读");
        for(File file:files){
            String name=file.getName();
            int dot=name.indexOf('.');
            if(dot<1||!shared.containsKey(name.substring(0,dot)))continue;
            Path original=known.putIfAbsent(name+":"+shared.get(name.substring(0,dot)),file.toPath());
            if(original==null||Files.isSameFile(original,file.toPath())||!equal(original,file.toPath()))continue;
            Path temp=new File(home,"link.pending").toPath();
            Files.deleteIfExists(temp);
            try{
                Files.createLink(temp,original);
                Files.move(temp,file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                saved++;
            }finally{Files.deleteIfExists(temp);}
        }
    }
    private static boolean equal(Path a,Path b)throws IOException{
        if(Files.size(a)!=Files.size(b))return false;
        try(InputStream first=Files.newInputStream(a);DataInputStream second=new DataInputStream(Files.newInputStream(b))){
            byte[] x=new byte[65536],y=new byte[x.length];
            for(int n;(n=first.read(x))!=-1;){
                second.readFully(y,0,n);
                for(int i=0;i<n;i++)if(x[i]!=y[i])return false;
            }
            return second.read()==-1;
        }
    }
}
