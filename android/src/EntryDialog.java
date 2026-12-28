package org.dotabyss.player;

import android.app.AlertDialog;
import android.system.*;
import android.text.format.Formatter;
import android.widget.*;
import java.io.*;
import java.util.*;

final class EntryDialog {
    private static final String[] TYPES={"模型与动作","背景与立绘","角色与背景语音","音乐与音效","封面","剧情与字幕","其他"};
    private static final int[] COLORS={0xffffd491,0xff9ec7fc,0xff99ddbd,0xffd8b7fa,0xffffa694,0xffa4e1ee,0xffb4bbc9};
    private final long[] sizes=new long[TYPES.length];
    private final List<String> files=new ArrayList<>();
    private long total,free;
    private static int type(String name){
        if(name.startsWith("thumb"))return 4;
        if(name.startsWith("voice")||name.startsWith("bgv"))return 2;
        if(name.startsWith("bgm")||name.startsWith("se"))return 3;
        if(name.startsWith("abg")||name.startsWith("charastand")||name.startsWith("tra"))return 1;
        if(name.startsWith("model")||name.startsWith("prefab")||name.startsWith("clip")||name.startsWith("fade"))return 0;
        return name.endsWith(".json")||name.equals("story.txt")?5:6;
    }
    static void open(Main host,Chapters names,Catalog.Entry entry){
        host.worker.execute(()->{
            EntryDialog stats=new EntryDialog();
            File dir=OfflineStore.folder(host.getFilesDir(),entry.id);
            File[] list=dir.listFiles();
            if(list==null)return;
            Arrays.sort(list);
            for(File file:list){
                try{
                    StructStat st=Os.stat(file.getPath());
                    stats.total+=st.st_size;
                    if(st.st_nlink==1)stats.free+=st.st_size;
                    stats.sizes[type(file.getName())]+=st.st_size;
                    stats.files.add(file.getName()+"   "+Formatter.formatShortFileSize(host,st.st_size)
                        +(st.st_nlink>1?"  ·  共享":""));
                }catch(ErrnoException ignored){}
            }
            host.runOnUiThread(()->{
                if(!host.isDestroyed()&&!host.isFinishing()&&host.manageEnabled())stats.show(host,names,entry);
            });
        });
    }
    private void show(Main host,Chapters names,Catalog.Entry entry){
        LinearLayout box=new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad=host.dp(22);
        box.setPadding(pad,0,pad,0);
        String id=entry.id;
        box.addView(host.label(id+"   ·   "+files.size()+" 个文件   ·   "+Formatter.formatShortFileSize(host,total),14));
        LinearLayout chart=new LinearLayout(host);
        box.addView(chart,new LinearLayout.LayoutParams(-1,host.dp(10)));
        for(int i=0;i<sizes.length;i++)if(sizes[i]>0){
            TextView bar=new TextView(host);
            bar.setBackgroundColor(COLORS[i]);
            chart.addView(bar,new LinearLayout.LayoutParams(0,-1,(float)sizes[i]));
            TextView label=host.label("●  "+TYPES[i]+"     "+Formatter.formatShortFileSize(host,sizes[i]),14);
            label.setTextColor(COLORS[i]);
            box.addView(label);
        }
        if(free<total)box.addView(host.label("共享文件仅在最后一条引用删除后释放",12));
        Button details=new Button(host);
        details.setText("查看文件明细");
        details.setOnClickListener(v->new AlertDialog.Builder(host).setTitle("离线文件")
            .setItems(files.toArray(new String[0]),null).setPositiveButton("关闭",null).show());
        box.addView(details);
        ScrollView scroll=new ScrollView(host);
        scroll.addView(box);
        AlertDialog dialog=new AlertDialog.Builder(host).setTitle(names.title(id)+" · "+entry.label()).setView(scroll)
            .setNeutralButton("删除",null).setNegativeButton(host.library.starred(id)?"取消收藏":"收藏",
                (d,w)->{host.library.toggle(id);host.refreshRecent();})
            .setPositiveButton("播放",(d,w)->host.play(id)).show();
        dialog.getButton(-3).setTextColor(0xffff988e);
        dialog.getButton(-3).setOnClickListener(v->OfflineDialog.confirmDelete(host,names,
            Collections.singletonList(id),free,dialog::dismiss));
    }
}
