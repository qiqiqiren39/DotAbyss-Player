package org.dotabyss.player;

import java.io.*;
import java.nio.file.Files;
import java.util.*;

/** One flat directory per story. Publication and deletion share the subtitle writer's lock. */
final class OfflineStore {
    private static final String ID="[0-9]{11}";

    static File folder(File home,String id){
        if(id==null||!id.matches(ID))throw new IllegalArgumentException("Invalid story ID");
        return new File(new File(home,"offline"),id);
    }

    static List<String> ids(File home)throws IOException{
        File root=new File(home,"offline");
        if(!root.exists())return new ArrayList<>();
        File[] folders=root.listFiles();
        if(folders==null)throw new IOException("无法读取离线库");
        List<String> result=new ArrayList<>();
        for(File f:folders)if(f.getName().matches(ID)&&f.isDirectory())result.add(f.getName());
        Collections.sort(result);
        return result;
    }

    static void recover(File home)throws IOException{
        synchronized(Importer.importLock){
            synchronized(Importer.class){
                Files.createDirectories(new File(home,"offline").toPath());
                Files.deleteIfExists(new File(home,"link.pending").toPath());
                Importer.clean(new File(home,"pending"));
                Importer.clean(new File(home,"discard"));
                // Newer committed directories win over an interrupted replacement.
                for(String slot:new String[]{"current","previous","replaced"}){
                    File dir=new File(home,slot);
                    if(!dir.isDirectory())continue;
                    File info=new File(dir,"info.txt");
                    if(!info.isFile())continue;
                    List<String> lines=Files.readAllLines(info.toPath());
                    if(lines.isEmpty())continue;
                    String id=lines.get(0).split(" ")[0];
                    if(!id.matches(ID))continue;
                    File target=folder(home,id);
                    if(target.exists())Importer.clean(dir);
                    else Files.move(dir.toPath(),target.toPath());
                }
            }
        }
    }

    static void publish(File home,String id)throws IOException{
        synchronized(Importer.class){
            File dir=new File(home,"pending"),target=folder(home,id),backup=new File(home,"replaced");
            File cache=new File(target,"upstream.json");
            if(cache.isFile()&&cache.length()<=1024*1024)
                Files.copy(cache.toPath(),new File(dir,"upstream.json").toPath());
            if(target.exists())Files.move(target.toPath(),backup.toPath());
            try{Files.move(dir.toPath(),target.toPath());}
            catch(IOException e){
                if(backup.exists())Files.move(backup.toPath(),target.toPath());
                throw e;
            }
            discard(home,backup);
        }
    }

    // Move out of the library before removing files; interrupted deletes never reappear.
    private static void discard(File home,File dir)throws IOException{
        if(!dir.exists())return;
        File trash=new File(home,"discard");
        Files.move(dir.toPath(),trash.toPath());
        Importer.clean(trash);
    }

    static void delete(File home,Collection<String> ids)throws IOException{
        synchronized(Importer.importLock){
            synchronized(Importer.class){
                for(String id:ids)folder(home,id);
                recover(home);
                for(String id:ids)discard(home,folder(home,id));
            }
        }
    }
}
