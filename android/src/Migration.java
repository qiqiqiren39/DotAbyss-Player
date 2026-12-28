package org.dotabyss.player;

import android.app.AlertDialog;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.view.WindowManager;
import android.widget.Toast;
import java.io.*;
import org.json.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import java.util.*;

final class Migration {
    private static final int EXPORT=81,RESTORE=82;
    private static final String CONFIG="config.json",STORIES="offline",ROOT="DotAbyss";
    private final Main host;
    private final ContentResolver resolver;
    private final File home;
    private volatile boolean stopped;
    private AlertDialog dialog;
    private int count,skipped;

    Migration(Main host){
        this.host=host;resolver=host.getContentResolver();home=host.getFilesDir();
    }
    static boolean handles(int code){return code==EXPORT||code==RESTORE;}
    static void show(Main host){
        String path=host.getDataDir().getAbsolutePath();
        new AlertDialog.Builder(host).setTitle("目录与整库迁移")
            .setMessage("应用私有目录（卸载时清除）\n"+path+
                "\n\n配置、收藏与进度\nshared_prefs/Player.xml\n\n离线剧情与字幕\nfiles/offline/剧情编号/"+
                "\n\n普通文件管理器通常无法访问。导出时选择一个可写目录，将在其中创建 DotAbyss 文件夹，内含 config.json 和 offline。"+
                "\n\n换机时复制整个文件夹，恢复时选中 DotAbyss。配对授权需在新机重新完成。")
            .setPositiveButton("导出整库",(d,w)->pick(host,EXPORT))
            .setNeutralButton("恢复整库",(d,w)->new AlertDialog.Builder(host).setTitle("从迁移目录恢复？")
                .setMessage("只补充本机没有的剧情。全部读取成功后合并配置，同名设置和进度以备份为准。")
                .setNegativeButton("取消",null).setPositiveButton("选择目录",(a,b)->pick(host,RESTORE)).show())
            .setNegativeButton("关闭",null).show();
    }
    private static void pick(Main host,int code){
        try{host.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE),code);}
        catch(ActivityNotFoundException e){Toast.makeText(host,"未找到系统目录选择器",Toast.LENGTH_LONG).show();}
    }
    private Map<String,Uri> children(Uri parent)throws IOException{
        Uri query=DocumentsContract.buildChildDocumentsUriUsingTree(parent,DocumentsContract.getDocumentId(parent));
        Map<String,Uri> result=new TreeMap<>();
        try(Cursor c=resolver.query(query,new String[]{Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME},null,null,null)){
            if(c==null)throw new IOException("无法读取目录");
            while(c.moveToNext()){
                if(result.size()>20000)throw new IOException("目录过大，请选择专用目录");
                result.put(c.getString(1),DocumentsContract.buildDocumentUriUsingTree(parent,c.getString(0)));
            }
        }
        return result;
    }
    private Uri create(Uri parent,String name,String type)throws IOException{
        Uri uri=DocumentsContract.createDocument(resolver,parent,type,name);
        if(uri==null)throw new IOException("无法创建 "+name);
        return uri;
    }
    private void check()throws IOException{if(stopped)throw new InterruptedIOException();}
    private void progress(int total,String id)throws IOException{
        check();
        String message=(count+skipped+1)+" / "+total+"   "+id;
        host.runOnUiThread(()->{if(dialog.isShowing()&&!stopped)dialog.setMessage(message);});
    }
    private void export(Uri parent)throws Exception{
        if(children(parent).containsKey(ROOT))throw new IOException("已有 DotAbyss 文件夹，请另选目录或先手动移走旧备份");
        List<String> ids=OfflineStore.ids(home);
        JSONObject settings=new JSONObject(new String(Backup.encode(host.getSharedPreferences("Player",0)),UTF_8));
        byte[] config=settings.put("stories",new JSONArray(ids)).toString().getBytes(UTF_8);
        if(config.length>1024*1024)throw new IOException("配置过大");
        Uri root=create(parent,ROOT,Document.MIME_TYPE_DIR);
        boolean success=false;
        try{
            Uri offline=create(root,STORIES,Document.MIME_TYPE_DIR);
            for(String id:ids){
                progress(ids.size(),id);
                Uri file=create(offline,id+".zip","application/zip");
                Portable.write(OfflineStore.folder(home,id),resolver.openOutputStream(file),this::check);
                count++;
            }
            check();
            try(OutputStream out=resolver.openOutputStream(create(root,CONFIG,"application/json"))){out.write(config);}
            success=true;
        }finally{
            if(!success)try{DocumentsContract.deleteDocument(resolver,root);}catch(Exception ignored){}
        }
    }
    private void restore(Uri root)throws Exception{
        Map<String,Uri> files=children(root);
        if(!files.containsKey(CONFIG)||!files.containsKey(STORIES))throw new IOException("请选择含 config.json 和 offline 的 DotAbyss 目录");
        JSONObject data=Subtitles.read(resolver.openInputStream(files.get(CONFIG)));
        SharedPreferences.Editor config=Backup.decode(host.getSharedPreferences("Player",0),data);
        Map<String,Uri> documents=children(files.get(STORIES));
        Map<String,Uri> archives=new TreeMap<>();
        JSONArray ids=data.getJSONArray("stories");
        for(int i=0;i<ids.length();i++){
            String id=ids.getString(i),name=id+".zip";
            if(!id.matches("[0-9]{11}")||!documents.containsKey(name))
                throw new IOException("缺少剧情包 "+name);
            archives.put(name,documents.get(name));
        }
        ArchiveCheck dedup=new ArchiveCheck();
        for(Map.Entry<String,Uri> pair:archives.entrySet()){
            String id=pair.getKey().substring(0,11);
            progress(archives.size(),id);
            File dir=OfflineStore.folder(home,id);
            if(dir.exists()){skipped++;continue;}
            if(Portable.restore(home,id,resolver.openInputStream(pair.getValue()),this::check)){
                count++;
                synchronized(Importer.importLock){
                    try{dedup.compact(home,dir,ArchiveCheck.verify(dir));}
                    catch(IOException|UnsupportedOperationException ignored){}
                }
            }else skipped++;
        }
        check();
        if(!config.commit())throw new IOException("设置写入失败");
    }
    void stop(){stopped=true;if(dialog!=null)dialog.dismiss();}
    void run(int code,Uri tree){
        boolean export=code==EXPORT;
        dialog=new AlertDialog.Builder(host).setTitle(export?"导出整库":"恢复整库")
            .setMessage("准备中…").setCancelable(false).setNegativeButton("停止",null).show();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        dialog.getButton(-2).setOnClickListener(v->{stopped=true;v.setEnabled(false);dialog.setMessage("正在停止…");});
        host.worker.execute(()->{
            String result;
            try{
                Uri selected=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree));
                if(export)export(selected);else restore(selected);
                result=export?"已导出 "+count+" 段和存档。请复制所选目录下的 DotAbyss 文件夹。":
                    "已合并存档，恢复 "+count+" 段，跳过本机已有 "+skipped+" 段。";
            }catch(Exception e){
                result=(stopped?"已停止":"操作失败，请检查目录、文件和空间。\n"+e.getMessage())+
                    (export?"":"\n已恢复 "+count+" 段，重新操作可跳过已有剧情。");
            }
            String message=result;
            host.runOnUiThread(()->{
                if(host.isFinishing()||host.isDestroyed())return;
                dialog.dismiss();
                host.reloadSaved();
                new AlertDialog.Builder(host).setTitle("整库迁移").setMessage(message).setPositiveButton("关闭",null).show();
            });
        });
    }
}
