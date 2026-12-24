package org.dotabyss.player;

import java.io.*;
import java.util.*;

final class BatchImport {
    interface Job {
        boolean cancelled();
        long free();
        boolean save(Importer.Scene scene,int number)throws IOException;
    }
    static final long RESERVE=1024L<<20;
    int added,reused;
    final List<String> failed=new ArrayList<>();
    String stop="";

    void run(List<Importer.Scene> scenes,Job job){
        int consecutive=0;
        for(Importer.Scene scene:scenes){
            if(job.cancelled()){stop="已停止";break;}
            if(job.free()<RESERVE){stop="可用空间不足 1 GiB";break;}
            List<String> missing=new ArrayList<>();
            if(scene.missing("model")||scene.missing("prefab")||(scene.id.endsWith("2")&&!scene.live()))
                missing.add("模型");
            if(scene.missing("voice"))missing.add("语音");
            if(scene.missing("bgv"))missing.add("背景语音");
            if(!missing.isEmpty()){
                failed.add(scene.id+"  缺"+String.join("、",missing));
                continue;
            }
            try{
                if(job.save(scene,added+reused+failed.size()+1))added++;
                else reused++;
                consecutive=0;
            }catch(IOException|RuntimeException e){
                if(job.cancelled()){stop="已停止";break;}
                failed.add(scene.id+"  读取或解包失败");
                if(++consecutive>=5){stop="连续失败，请检查连接后重扫";break;}
            }
        }
    }

    String summary(int total){
        int remaining=total-added-reused-failed.size();
        return (stop.isEmpty()?"批量导入结束":stop)+" · 保存 "+added+" · 复用 "+reused+
            " · 失败 "+failed.size()+" · 待处理 "+remaining;
    }
}
