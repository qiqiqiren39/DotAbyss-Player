package org.dotabyss.player;

import android.app.AlertDialog;
import android.text.format.Formatter;
import android.widget.Toast;
import java.io.*;
import java.nio.file.Files;
import java.util.*;

final class ResourcesDialog {
    private final Main main;
    private final Map<String,Importer.Report> reports;
    private final List<String> names;
    private final List<String> entries=new ArrayList<>();
    private boolean previous,any;

    ResourcesDialog(Main main,Map<String,Importer.Report> reports){
        this.main=main;
        this.reports=reports;
        names=new ArrayList<>(reports.keySet());
    }

    void open(){
        main.worker.execute(()->{
            File home=main.getFilesDir();
            for(String name:names){
                Importer.Report r=reports.get(name);
                entries.add(name+"\n本地脚本 "+r.local+" / "+r.indexed+"   模型齐备 "+r.models+
                    "\n缺脚本 "+(r.indexed-r.local)+"   缺模型 "+r.missingModel+
                    "   缺语音 "+r.missingVoice+"   缺背景语音 "+r.missingBgv+
                    (r.gaps.isEmpty()?"":"\n查看 "+r.gaps.size()+" 条缺件明细 ›"));
            }
            if(names.isEmpty())entries.add("连接并扫描后可按来源查看缺件");
            long used=0;
            String[] slots={"current","previous","pending","replaced"};
            String[] titles={"当前","上次","未完成的导入","替换暂存"};
            for(int i=0;i<slots.length;i++){
                File dir=new File(home,slots[i]);
                if(!dir.isDirectory())continue;
                any=true;
                if(i==1)previous=true;
                long size=0;
                File[] files=dir.listFiles();
                if(files!=null)for(File file:files)size+=file.length();
                used+=size;
                String detail="未记录来源";
                try{
                    List<String> info=Files.readAllLines(new File(dir,"info.txt").toPath());
                    if(!info.isEmpty())detail=info.get(0)+"\n"+(info.size()>1?info.get(1):detail);
                }catch(IOException ignored){}
                entries.add(titles[i]+" · "+format(size)+"\n"+detail);
            }
            String title="离线占用 "+format(used)+" · 可用 "+format(home.getUsableSpace());
            main.runOnUiThread(()->show(title));
        });
    }

    private String format(long bytes){return Formatter.formatShortFileSize(main,bytes);}

    private void show(String title){
        if(main.isDestroyed()||main.isFinishing())return;
        AlertDialog.Builder dialog=new AlertDialog.Builder(main).setTitle(title)
            .setItems(entries.toArray(new String[0]),(d,i)->{
                if(i>=names.size())return;
                String name=names.get(i);
                List<String> gaps=reports.get(name).gaps;
                if(gaps.isEmpty()){
                    Toast.makeText(main,"目录内脚本、模型和语音均已找到",Toast.LENGTH_SHORT).show();
                    return;
                }
                new AlertDialog.Builder(main).setTitle(name+" · 缺件明细")
                    .setItems(gaps.toArray(new String[0]),null)
                    .setPositiveButton("返回",(back,w)->show(title)).show();
            }).setPositiveButton("关闭",null);
        if(previous)dialog.setNeutralButton("清上次",(d,w)->confirm(false));
        if(any)dialog.setNegativeButton("清全部",(d,w)->confirm(true));
        dialog.show();
    }

    private void confirm(boolean all){
        new AlertDialog.Builder(main).setTitle(all?"清除全部离线解包？":"清除上次剧情的离线解包？")
            .setMessage("清除后需重新导入才能播放。保留游戏原始资源、配对、收藏和观看进度。")
            .setNegativeButton("取消",null)
            .setPositiveButton("清除",(d,w)->main.clearOffline(all)).show();
    }
}
