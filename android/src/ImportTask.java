package org.dotabyss.player;

import android.app.AlertDialog;
import android.util.Log;
import java.io.*;
import java.util.*;
import android.view.WindowManager;

final class ImportTask implements Importer.Progress,BatchImport.Job {
    private final Main owner;
    private final Importer importer;
    private final List<Importer.Scene> scenes;
    private final boolean batch;
    private final Importer.SharedFiles shared=new Importer.SharedFiles();
    public Importer.SharedFiles sharedFiles(){return batch?shared:null;}
    private String prefix="";
    private final AlertDialog dialog;
    private volatile boolean cancelled;
    private boolean committing;

    ImportTask(Main owner,Importer importer,List<Importer.Scene> scenes,boolean batch){
        this.owner=owner;
        this.importer=importer;
        this.scenes=new ArrayList<>(scenes);
        this.batch=batch;
        dialog=new AlertDialog.Builder(owner).setTitle(batch?"导入全部 CG · "+scenes.size()+" 条":"导入 "+scenes.get(0).id)
            .setMessage("核对离线资源…").setCancelable(false)
            .setNegativeButton("取消",null).create();
    }

    void start(){
        owner.busy("正在导入离线库…");
        dialog.show();
        if(batch)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v->{
            cancel();
            v.setEnabled(false);
            dialog.setMessage(cancelled?"正在取消，等待当前文件处理完毕…":"正在保存…");
        });
        owner.worker.execute(this::run);
    }

    private synchronized void cancel(){
        if(batch||!committing)cancelled=true;
    }

    void close(){
        cancel();
        dialog.dismiss();
    }

    public synchronized void update(String phase,int index,int total)throws InterruptedIOException{
        if(cancelled)throw new InterruptedIOException();
        String title=prefix;
        owner.runOnUiThread(()->{
            if(!dialog.isShowing()||cancelled)return;
            dialog.setMessage(title+(total==0?phase+"…":phase+"   "+(index+1)+" / "+total));
        });
    }

    public synchronized void beforePublish()throws InterruptedIOException{
        update("正在保存",0,0);
        committing=true;
    }

    public boolean cancelled(){return cancelled;}
    public long free(){return owner.getFilesDir().getUsableSpace();}
    public boolean save(Importer.Scene scene,int number)throws IOException{
        File home=owner.getFilesDir();
        if(batch)prefix=number+" / "+scenes.size()+"   "+scene.id+"\n";
        update("核对本地文件",0,0);
        if(importer.matches(scene,OfflineStore.folder(home,scene.id)))return false;
        importer.extract(scene,home,this);
        return true;
    }

    private void run(){
        if(batch){
            BatchImport result=new BatchImport();
            try{shared.index(owner.getFilesDir());}catch(IOException ignored){}
            result.run(scenes,this);
            String summary=result.summary(scenes.size());
            if(!cancelled&&result.stop.isEmpty()){
                List<String> ids=new ArrayList<>();
                for(Importer.Scene scene:scenes)
                    if(OfflineStore.folder(owner.getFilesDir(),scene.id).isDirectory())ids.add(scene.id);
                summary+="\n"+LibraryTools.translate(owner.getFilesDir(),ids,this::cancelled,
                    text->owner.runOnUiThread(()->{if(dialog.isShowing()&&!cancelled)dialog.setMessage(text);}));
            }
            LibraryTools.record(owner.getFilesDir(),scenes.get(0).source,summary,result.failed);
            finish(summary,false,result);
            return;
        }
        Importer.Scene scene=scenes.get(0);
        try{
            boolean added=save(scene,1);
            finish((added?"已保存 ":"复用离线剧情 ")+scene.id,true,null);
        }catch(Exception e){
            if(!cancelled)Log.w("AbyssImport","导入失败",e);
            finish(free()<(512L<<20)?"空间不足，请至少预留 512 MiB":"解包失败，请重新扫描",false,null);
        }
    }

    private void finish(String message,boolean success,BatchImport result){
        owner.runOnUiThread(()->{
            if(owner.isDestroyed()||owner.isFinishing())return;
            boolean visible=owner.isResumedForImport();
            dialog.dismiss();
            owner.importFinished(!batch&&cancelled?"已取消导入":message,scenes.get(0).id,success&&!cancelled&&visible);
            if(result==null)return;
            AlertDialog.Builder summary=new AlertDialog.Builder(owner).setTitle("导入结果")
                .setMessage(message+"\n再次导入会跳过已保存且未变化的剧情。")
                .setPositiveButton("打开离线库",(d,w)->owner.section(true)).setNegativeButton("关闭",null);
            if(!result.failed.isEmpty())summary.setNeutralButton("失败明细",(d,w)->
                new AlertDialog.Builder(owner).setTitle("未导入的剧情")
                    .setItems(result.failed.toArray(new String[0]),null)
                    .setPositiveButton("打开离线库",(a,b)->owner.section(true)).show());
            summary.show();
        });
    }
}
