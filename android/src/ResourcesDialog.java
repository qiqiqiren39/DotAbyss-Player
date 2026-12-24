package org.dotabyss.player;

import android.app.AlertDialog;
import android.text.format.Formatter;
import android.widget.Toast;
import java.io.*;
import java.util.*;

final class ResourcesDialog {
    private final Main main;
    private final Map<String,Importer.Report> reports;
    private final List<String> names;
    private final List<String> entries=new ArrayList<>();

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
            String title="游戏资源 · 可用 "+format(home.getUsableSpace());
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
        dialog.setNeutralButton("离线库",(d,w)->main.openOffline()).show();
    }
}
