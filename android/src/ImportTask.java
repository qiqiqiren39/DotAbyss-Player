package org.dotabyss.player;

import android.app.AlertDialog;
import android.util.Log;
import java.io.*;

final class ImportTask implements Importer.Progress {
    private final Main owner;
    private final Importer importer;
    private final Importer.Scene scene;
    private final AlertDialog dialog;
    private volatile boolean cancelled;
    private boolean committing;

    ImportTask(Main owner,Importer importer,Importer.Scene scene){
        this.owner=owner;
        this.importer=importer;
        this.scene=scene;
        dialog=new AlertDialog.Builder(owner).setTitle("导入 "+scene.id)
            .setMessage("核对离线资源…").setCancelable(false)
            .setNegativeButton("取消",null).create();
    }

    void start(){
        owner.busy("正在核对 "+scene.id);
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v->{
            cancel();
            v.setEnabled(false);
            dialog.setMessage(cancelled?"正在取消，等待当前文件处理完毕…":"正在保存…");
        });
        owner.worker.execute(this::run);
    }

    private synchronized void cancel(){
        if(!committing)cancelled=true;
    }

    void close(){
        cancel();
        dialog.dismiss();
    }

    public synchronized void update(String phase,int index,int total)throws InterruptedIOException{
        if(cancelled)throw new InterruptedIOException();
        owner.runOnUiThread(()->{
            if(!dialog.isShowing()||cancelled)return;
            dialog.setMessage(total==0?phase+"…":phase+"   "+(index+1)+" / "+total);
        });
    }

    public synchronized void beforePublish()throws InterruptedIOException{
        update("正在保存",0,0);
        committing=true;
    }

    private void run(){
        File home=owner.getFilesDir();
        try{
            if(cancelled)throw new InterruptedIOException();
            if(importer.matches(scene,new File(home,"current")))finish("复用当前解包 "+scene.id,false,true);
            else if(importer.matches(scene,new File(home,"previous")))finish("复用上次解包 "+scene.id,true,true);
            else finish("已导入  "+importer.extract(scene,home,this),false,true);
        }catch(Exception e){
            if(!cancelled)Log.w("AbyssImport","导入失败",e);
            finish(home.getUsableSpace()<(512L<<20)?"空间不足，请至少预留 512 MiB":"解包失败，请重新扫描",false,false);
        }
    }

    private void finish(String message,boolean previous,boolean success){
        owner.runOnUiThread(()->{
            if(owner.isDestroyed()||owner.isFinishing())return;
            boolean visible=owner.isResumedForImport();
            dialog.dismiss();
            owner.importFinished(cancelled?"已取消导入":message,previous,success&&!cancelled&&visible);
        });
    }
}
