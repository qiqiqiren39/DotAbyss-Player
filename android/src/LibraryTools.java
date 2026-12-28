package org.dotabyss.player;

import android.app.AlertDialog;
import android.view.WindowManager;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.*;

final class LibraryTools {
    private final Main host;
    private volatile boolean stopped;
    private AlertDialog progress;
    LibraryTools(Main host){this.host=host;}
    void cancel(){stopped=true;if(progress!=null)progress.dismiss();}

    static String translate(File home,List<String> ids,BooleanSupplier cancel,Consumer<String> status){
        int updated=0,reused=0,missing=0,errors=0,consecutive=0,i=0;
        for(String id:ids){
            if(cancel.getAsBoolean()||consecutive>=3||home.getUsableSpace()<(256L<<20))break;
            status.accept("同步上游中文   "+(++i)+" / "+ids.size()+"\n"+id);
            File dir=OfflineStore.folder(home,id);
            try{
                Upstream.Table old=Upstream.cached(dir,id);
                Upstream.Table current=Upstream.sync(dir,id,old,i==1);
                if(current==null)missing++;
                else if(current==old)reused++;
                else updated++;
                consecutive=0;
            }catch(Exception e){errors++;consecutive++;}
        }
        return "上游中文 · 更新 "+updated+" · 复用 "+reused+" · 未收录 "+missing+" · 失败 "+errors+
            (i<ids.size()?" · 待处理 "+(ids.size()-i):"");
    }

    static void record(File home,String source,String text,List<String> failed){
        List<String> rows=new ArrayList<>();
        rows.add(new Date()+"\n"+source+"\n"+text);
        rows.addAll(failed);
        try{
            Path temp=new File(home,"report.tmp").toPath();
            Files.write(temp,rows);
            Files.move(temp,new File(home,"report.txt").toPath(),StandardCopyOption.ATOMIC_MOVE);
        }catch(IOException ignored){}
    }
    void report(){
        host.worker.execute(()->{
            List<String> rows=new ArrayList<>();
            try{rows.addAll(Files.readAllLines(new File(host.getFilesDir(),"report.txt").toPath()));}
            catch(IOException ignored){rows.add("还没有批量导入报告");}
            done("上次导入",rows);
        });
    }
    private void done(String title,List<String> rows){
        host.runOnUiThread(()->{
            if(host.isFinishing()||host.isDestroyed())return;
            if(progress!=null)progress.dismiss();
            progress=null;
            host.reloadSaved();
            AlertDialog.Builder result=new AlertDialog.Builder(host).setTitle(title).setPositiveButton("关闭",null);
            android.widget.ScrollView scroll=new android.widget.ScrollView(host);
            android.widget.TextView body=host.label(String.join("\n",rows),15);
            body.setPadding(host.dp(22),host.dp(12),host.dp(22),host.dp(12));
            body.setTextIsSelectable(true);
            scroll.addView(body);
            result.setView(scroll);
            result.show();
        });
    }
    private void update(String text){
        host.runOnUiThread(()->{if(!stopped&&progress!=null)progress.setMessage(text);});
    }
    private void task(String title,Runnable job){
        stopped=false;
        progress=new AlertDialog.Builder(host).setTitle(title).setMessage("准备中…")
            .setNegativeButton("停止",null).setCancelable(false).show();
        progress.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        progress.getButton(-2).setOnClickListener(v->{stopped=true;v.setEnabled(false);progress.setMessage("正在停止…");});
        host.worker.execute(job);
    }
    void sync(Catalog catalog){
        task("同步全库中文",()->{
            List<String> ids=new ArrayList<>();
            for(Catalog.Entry e:catalog.all)ids.add(e.id);
            String result=translate(host.getFilesDir(),ids,()->stopped,this::update);
            done(stopped?"已停止":"字幕同步结果",Collections.singletonList(result));
        });
    }
    void inspect(Catalog catalog){check(catalog,false);}
    void compact(Catalog catalog){check(catalog,true);}
    private void check(Catalog catalog,boolean compact){
        task(compact?"合并重复公共文件":"检查离线资源",()->{
            ArchiveCheck archive=new ArchiveCheck();
            List<String> notes=new ArrayList<>();
            int count=0,full=0,partial=0,none=0;
            File home=host.getFilesDir();
            synchronized(Importer.importLock){
                for(Catalog.Entry e:catalog.all){
                    if(stopped)break;
                    File dir=OfflineStore.folder(home,e.id);
                    update((++count)+" / "+catalog.all.size()+"   "+e.id);
                    try{
                        Map<String,String> shared=ArchiveCheck.verify(dir);
                        if(compact){archive.compact(home,dir,shared);continue;}
                        Subtitles subtitles=new Subtitles(host,dir,e.id);
                        List<Dialogue> lines=Dialogue.parse(new String(Files.readAllBytes(
                            new File(dir,"story.txt").toPath()),java.nio.charset.StandardCharsets.UTF_8));
                        if(lines.isEmpty())throw new IOException("脚本无对白");
                        int n=0;
                        for(Dialogue line:lines)if(!subtitles.translated(line).equals(line.text))n++;
                        if(n==0)none++;
                        else if(n<lines.size())partial++;
                        else full++;
                        if(n<lines.size())notes.add(e.id+"   中文 "+n+" / "+lines.size());
                    }catch(Exception ex){notes.add(e.id+"   "+(ex instanceof IOException?ex.getMessage():"无法处理"));}
                }
            }
            String summary="已检查 "+count+" 段\n"+(compact?"合并 "+archive.saved+" 个重复文件":
                "全文中文 "+full+" · 部分 "+partial+" · 无译文 "+none+" · 异常 "+(count-full-partial-none));
            notes.add(0,summary);
            done(stopped?"已停止":"处理结果",notes);
        });
    }
}
