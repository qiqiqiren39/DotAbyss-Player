package org.dotabyss.player;

import android.app.*;
import android.content.SharedPreferences;
import android.text.InputFilter;
import android.widget.*;

/** Persist playback preferences independently of per-story progress. */
final class PlaybackSettings {
    private final Activity owner;
    private final SharedPreferences prefs;
    private final Runnable apply;
    PlaybackSettings(Activity owner,Runnable apply){
        this.owner=owner;this.apply=apply;prefs=owner.getPreferences(0);
    }
    int value(String key,int fallback){return prefs.getInt(key,fallback);}
    float gain(String key){return value(key,100)/100f;}
    boolean mosaic(){return prefs.getBoolean("mosaic",false);}
    boolean progress(){return prefs.getBoolean("progress",true);}
    String user(){return prefs.getString("user","");}
    void toggleMosaic(){
        prefs.edit().putBoolean("mosaic",!mosaic()).apply();
        apply.run();
    }

    private void slider(LinearLayout parent,String name,String key,int low,int high,int initial,String unit){
        TextView label=new TextView(owner);
        label.setTextSize(15);
        parent.addView(label);
        SeekBar bar=new SeekBar(owner);
        bar.setContentDescription(name);
        bar.setMin(low);bar.setMax(high);
        int v=value(key,initial);
        bar.setProgress(v);
        label.setText(name+"   "+v+unit);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){}
            public void onProgressChanged(SeekBar b,int n,boolean user){
                if(!user)return;
                label.setText(name+"   "+n+unit);
                prefs.edit().putInt(key,n).apply();
                apply.run();
            }
        });
        parent.addView(bar,-1,Math.round(owner.getResources().getDisplayMetrics().density*34));
    }

    void open(boolean audio){
        ScrollView scroll=new ScrollView(owner);
        LinearLayout body=new LinearLayout(owner);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(owner.getResources().getDisplayMetrics().density*20);
        body.setPadding(pad,pad/2,pad,pad/2);
        scroll.addView(body);
        if(audio){
            slider(body,"音乐","music",0,100,100,"%");
            slider(body,"音效","effects",0,100,100,"%");
            slider(body,"角色语音","speech",0,100,100,"%");
            slider(body,"背景人声","ambient",0,100,100,"%");
        }else{
            slider(body,"对白字号","size",12,30,16," sp");
            slider(body,"对白区高度","height",15,45,25,"%");
            slider(body,"面板不透明度","opacity",0,100,100,"%");
            CheckBox progress=new CheckBox(owner);
            progress.setText("显示进度条");
            progress.setChecked(progress());
            progress.setOnCheckedChangeListener((v,enabled)->{
                prefs.edit().putBoolean("progress",enabled).apply();apply.run();
            });
            body.addView(progress);
            CheckBox idle=new CheckBox(owner);
            idle.setText("闲置时隐藏工具栏，轻点唤回");
            idle.setChecked(prefs.getBoolean("idle",true));
            idle.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean("idle",on).apply());
            body.addView(idle);
        }
        new AlertDialog.Builder(owner).setTitle(audio?"分轨音量":"对白与界面")
            .setView(scroll).setPositiveButton("完成",null).show();
    }

    void editName(){
        EditText input=new EditText(owner);
        input.setSingleLine();
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(32)});
        input.setHint("留空恢复原文");
        input.setText(user());input.setSelectAllOnFocus(true);
        new AlertDialog.Builder(owner).setTitle("主角名").setView(input)
            .setNegativeButton("取消",null).setPositiveButton("保存",(d,i)->{
                prefs.edit().putString("user",input.getText().toString().trim()).apply();
                apply.run();
            }).show();
    }
}
