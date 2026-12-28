package org.dotabyss.player;

import android.app.AlertDialog;
import android.text.*;
import android.text.format.Formatter;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

final class OfflineDialog extends BaseAdapter {
    private final Main owner;
    private final Chapters chapters;
    private final Map<String,Long> sizes=new LinkedHashMap<>();
    private final List<String> visible=new ArrayList<>();
    private final Set<String> selected=new LinkedHashSet<>();
    private AlertDialog dialog;
    private long total;
    private final Map<Long,List<String>> links=new HashMap<>();
    private final Map<Long,Long> sharedSize=new HashMap<>();

    OfflineDialog(Main owner,Chapters chapters){
        this.owner=owner;
        this.chapters=chapters;
    }

    void open(){
        owner.worker.execute(()->{
            try{
                File home=owner.getFilesDir();
                List<String> ids=OfflineStore.ids(home);
                ids.sort(Comparator.comparingLong((String id)->owner.library.watched(id)).reversed());
                for(String id:ids){
                    File[] files=OfflineStore.folder(home,id).listFiles();
                    long bytes=0;
                    if(files!=null)for(File f:files){
                        try{
                            android.system.StructStat stat=android.system.Os.stat(f.getPath());
                            bytes+=stat.st_size;
                            if(stat.st_nlink>1){
                                List<String> refs=links.computeIfAbsent(stat.st_ino,k->new ArrayList<>());
                                if(!refs.isEmpty())total-=stat.st_size;
                                refs.add(id);
                                sharedSize.put(stat.st_ino,stat.st_size);
                            }
                        }catch(android.system.ErrnoException ignored){bytes+=f.length();}
                    }
                    sizes.put(id,bytes);
                    total+=bytes;
                }
                owner.runOnUiThread(this::show);
            }catch(IOException e){
                owner.runOnUiThread(()->Toast.makeText(owner,"无法读取离线库",Toast.LENGTH_SHORT).show());
            }
        });
    }

    private String format(long size){return Formatter.formatShortFileSize(owner,size);}

    private void show(){
        if(owner.isFinishing()||owner.isDestroyed()||!owner.manageEnabled())return;
        if(sizes.isEmpty()){
            new AlertDialog.Builder(owner).setTitle("离线库为空")
                .setMessage("连接并扫描游戏缓存，点击「一键导入全部 CG」。以后可在这里直接播放。")
                .setPositiveButton("知道了",null).show();
            return;
        }
        LinearLayout content=new LinearLayout(owner);
        content.setOrientation(LinearLayout.VERTICAL);
        EditText search=new EditText(owner);
        search.setSingleLine();
        search.setHint("搜索角色或编号");
        content.addView(search);
        ListView list=new ListView(owner);
        visible.addAll(sizes.keySet());
        list.setAdapter(this);
        content.addView(list,new LinearLayout.LayoutParams(-1,owner.dp(320),1));
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable text){
                String query=text.toString().trim();
                visible.clear();
                for(String id:sizes.keySet())
                    if(chapters.matches(new Importer.Scene(id,""),query))visible.add(id);
                selected.clear();
                update();
                notifyDataSetChanged();
            }
        });
        dialog=new AlertDialog.Builder(owner).setTitle("离线库 · "+sizes.size()+" 条 · "+format(total))
            .setView(content).setPositiveButton("关闭",null)
            .setNeutralButton("全选",null).setNegativeButton("删除",null).create();
        dialog.show();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            if(selected.size()==visible.size())selected.clear();
            else selected.addAll(visible);
            update();
            notifyDataSetChanged();
        });
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v->confirm());
        update();
    }

    private void update(){
        Button delete=dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        delete.setEnabled(!selected.isEmpty());
        delete.setText(selected.isEmpty()?"删除":"删除 ("+selected.size()+")");
        Button all=dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        all.setEnabled(!visible.isEmpty());
        all.setText(!visible.isEmpty()&&selected.size()==visible.size()?"取消全选":"全选");
    }

    private void confirm(){
        List<String> ids=new ArrayList<>(selected);
        long bytes=0;
        for(String id:ids)bytes+=sizes.get(id);
        for(Map.Entry<Long,List<String>> entry:links.entrySet()){
            List<String> refs=entry.getValue();
            int count=0;
            for(String id:refs)if(selected.contains(id))count++;
            if(count==refs.size())count--;
            bytes-=count*sharedSize.get(entry.getKey());
        }
        confirmDelete(owner,chapters,ids,bytes,dialog::dismiss);
    }

    static void confirmDelete(Main owner,Chapters chapters,List<String> ids,long bytes,Runnable close){
        String what=ids.size()==1?chapters.title(ids.get(0))+" · "+ids.get(0):ids.size()+" 条剧情";
        new AlertDialog.Builder(owner).setTitle("删除 "+what+"？")
            .setMessage("预计释放 "+Formatter.formatShortFileSize(owner,bytes)+"。离线文件和本地字幕将删除，需重新导入才能播放。保留游戏原文件、收藏和进度。")
            .setNegativeButton("取消",null)
            .setPositiveButton("删除",(d,w)->{close.run();owner.deleteOffline(ids);}).show();
    }

    public int getCount(){return visible.size();}
    public String getItem(int i){return visible.get(i);}
    public long getItemId(int i){return i;}
    public View getView(int i,View recycled,ViewGroup parent){
        String id=getItem(i);
        LinearLayout row=(LinearLayout)recycled;
        if(row==null){
            row=new LinearLayout(owner);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(new CheckBox(owner),new LinearLayout.LayoutParams(owner.dp(48),owner.dp(56)));
            Button play=new Button(owner,null,android.R.attr.borderlessButtonStyle);
            play.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            play.setAllCaps(false);
            row.addView(play,new LinearLayout.LayoutParams(0,-2,1));
        }
        CheckBox check=(CheckBox)row.getChildAt(0);
        check.setContentDescription("选择 "+id);
        check.setOnCheckedChangeListener(null);
        check.setChecked(selected.contains(id));
        check.setOnCheckedChangeListener((b,on)->{
            if(on)selected.add(id);else selected.remove(id);
            update();
        });
        Button play=(Button)row.getChildAt(1);
        play.setText("▶ "+(owner.library.starred(id)?"★ ":"")+chapters.title(id)+" · 第"+id.charAt(10)+"段  "+
            owner.library.progress(id)+"\n"+id+"   "+format(sizes.get(id)));
        play.setOnClickListener(v->{dialog.dismiss();owner.play(id);});
        return row;
    }
}
