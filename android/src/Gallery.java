package org.dotabyss.player;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

final class Gallery extends LinearLayout {
    private static final int GOLD=0xffffd491,INK=0xff111522,MUTED=0xffb2bdd2;
    private final String[] tabs={"首页","角色","收藏","最近"};
    private final String[] labels={"全部","最新收录","Live2D","普通剧情","有中文字幕","无中文字幕","有语音"};
    private final Main host;
    private final Chapters names;
    private final TextView heading,stats,feature,filter,search,empty;
    private final TextView[] nav=new TextView[tabs.length];
    private final GridView grid;
    private final Cards cards=new Cards();
    private final Covers covers=new Covers();
    private final List<Catalog.Entry> visible=new ArrayList<>();
    private Catalog data;
    private int tab,kind,previousPosition;
    private String query="",role="";
    private final LibraryTools tools;
    private final Updates updates;

    private int px(int value){return host.dp(value);}
    private GradientDrawable shape(int color){
        GradientDrawable g=new GradientDrawable();
        g.setColor(color);g.setCornerRadius(px(13));return g;
    }
    private TextView text(String s,int size,int color){
        TextView v=new TextView(host);
        v.setText(s);v.setTextSize(size);v.setTextColor(color);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setSingleLine();v.setEllipsize(TextUtils.TruncateAt.END);
        return v;
    }
    private TextView action(String s,Runnable click){
        TextView v=text(s,14,GOLD);
        v.setGravity(Gravity.CENTER);v.setMinHeight(px(44));
        v.setPadding(px(9),0,px(9),0);
        v.setOnClickListener(view->click.run());
        v.setBackgroundResource(android.R.drawable.list_selector_background);
        return v;
    }
    private LayoutParams fill(){return new LayoutParams(0,-2,1);}
    Gallery(Main main,Chapters names){
        super(main);host=main;this.names=names;tools=new LibraryTools(main);
        setOrientation(VERTICAL);setBackgroundColor(INK);
        setOnApplyWindowInsetsListener((v,w)->{
            v.setPadding(px(14)+w.getSystemWindowInsetLeft(),px(6)+w.getSystemWindowInsetTop(),
                px(14)+w.getSystemWindowInsetRight(),px(4)+w.getSystemWindowInsetBottom());
            return w;
        });
        LinearLayout top=new LinearLayout(host);
        top.setGravity(Gravity.CENTER_VERTICAL);
        heading=text("深渊放映室",21,Color.WHITE);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setOnClickListener(v->back());
        top.addView(heading,fill());
        top.addView(action("导入 CG",()->host.section(false)));
        top.addView(action("管理",this::manage));
        addView(top);
        TextView banner=action("",()->{});
        banner.setVisibility(GONE);
        addView(banner);
        updates=new Updates(host,banner);
        stats=text("正在读取离线库…",12,MUTED);
        stats.setPadding(0,0,0,px(9));addView(stats);
        feature=action("",this::start);
        feature.setBackground(shape(GOLD));feature.setTextColor(INK);
        feature.setTypeface(Typeface.DEFAULT_BOLD);feature.setVisibility(GONE);
        addView(feature,new LayoutParams(-1,px(46)));
        LinearLayout toolsRow=new LinearLayout(host);
        search=action("搜索角色或编号",this::search);
        search.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        search.setTextColor(MUTED);
        toolsRow.addView(search,fill());
        filter=action("全部 ▾",()->new AlertDialog.Builder(host).setTitle("筛选与排序")
            .setSingleChoiceItems(labels,kind,(dialog,i)->{kind=i;dialog.dismiss();reset();}).show());
        toolsRow.addView(filter);
        addView(toolsRow);
        FrameLayout content=new FrameLayout(host);
        grid=new GridView(host);
        grid.setNumColumns(GridView.AUTO_FIT);grid.setColumnWidth(px(152));
        grid.setVerticalSpacing(px(12));grid.setHorizontalSpacing(px(10));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setAdapter(cards);
        content.addView(grid);
        empty=text("",15,MUTED);empty.setSingleLine(false);empty.setGravity(Gravity.CENTER);
        content.addView(empty);grid.setEmptyView(empty);
        addView(content,new LayoutParams(-1,0,1));
        LinearLayout bottom=new LinearLayout(host);
        for(int i=0;i<tabs.length;i++){
            int n=i;
            nav[i]=action(tabs[i],()->{tab=n;role="";kind=0;query="";reset();});
            bottom.addView(nav[i],fill());
        }
        addView(bottom);
        if(!host.getSharedPreferences("gallery",0).getBoolean("storageHint",false)){
            TextView hint=action("长按卡片管理资源 · 目录与迁移  ›",()->Migration.show(host));
            hint.setTextSize(12);
            addView(hint);
            hint.setOnClickListener(v->{
                host.getSharedPreferences("gallery",0).edit().putBoolean("storageHint",true).apply();
                hint.setVisibility(GONE);
                Migration.show(host);
            });
            hint.setTag("storageHint");
        }
        addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            boolean shortScreen=b-t<px(490);
            stats.setVisibility(shortScreen?GONE:VISIBLE);
            View hint=findViewWithTag("storageHint");
            if(hint!=null)hint.setVisibility(shortScreen||host.getSharedPreferences("gallery",0)
                .getBoolean("storageHint",false)?GONE:VISIBLE);
        });
    }

    private void manage(){
        if(data==null||!host.manageEnabled())return;
        String[] items={"扫描游戏与导入","同步全库中文","离线资源检查","上次导入报告","删除离线剧情","导出存档","恢复存档","合并重复公共文件","目录与整库迁移","检查更新 · GitHub"};
        GridView menu=new GridView(host);
        menu.setNumColumns(host.getResources().getConfiguration().screenWidthDp>=560?2:1);
        menu.setAdapter(new ArrayAdapter<String>(host,android.R.layout.simple_list_item_1,items));
        AlertDialog dialog=new AlertDialog.Builder(host).setTitle("资源与存档").setView(menu).show();
        menu.setOnItemClickListener((parent,v,i,id)->{
            dialog.dismiss();
            switch(i){
                case 0:host.section(false);break;
                case 1:tools.sync(data);break;
                case 2:tools.inspect(data);break;
                case 3:tools.report();break;
                case 4:host.openOffline();break;
                case 5:Backup.pick(host,true);break;
                case 6:Backup.pick(host,false);break;
                case 7:tools.compact(data);break;
                case 8:Migration.show(host);break;
                case 9:updates.check(true);break;
            }
        });
    }

    private void search(){
        EditText box=new EditText(host);box.setSingleLine();box.setText(query);box.selectAll();
        box.setHint("中文名、日文名或编号");
        AlertDialog dialog=new AlertDialog.Builder(host).setTitle("搜索离线库").setView(box)
            .setPositiveButton("搜索",(d,w)->{query=box.getText().toString().trim();reset();})
            .setNeutralButton("清除",(d,w)->{query="";reset();}).setNegativeButton("取消",null).create();
        box.setOnEditorActionListener((v,a,e)->{dialog.getButton(-1).performClick();return true;});
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();box.requestFocus();
    }

    void catalog(Catalog data){
        this.data=data;
        if(!data.roles.containsKey(role))role="";
        refresh();
    }
    void checkUpdates(){updates.check(false);}
    void invalidateCovers(){covers.invalidate();}
    void close(){tools.cancel();covers.close();}
    private void reset(){refresh();grid.setSelection(0);}
    boolean back(){
        if(!role.isEmpty()){role="";refresh();grid.setSelection(previousPosition);}
        else if(!query.isEmpty()||kind!=0){query="";kind=0;reset();}
        else if(tab!=0){tab=0;reset();}
        else return false;
        return true;
    }
    private void detail(Catalog.Entry e){
        previousPosition=grid.getFirstVisiblePosition();
        role=e.role;reset();
    }
    private boolean cast(){return role.isEmpty()&&tab==1;}
    private void start(){
        if(data==null||!host.manageEnabled())return;
        if(data.all.isEmpty()){host.section(false);return;}
        if(role.isEmpty()){
            if(!visible.isEmpty())host.play(feature.getTag().toString());
            return;
        }
        ArrayList<String> ids=data.roles.get(role);
        host.startActivity(new Intent(host,Player.class).putExtra("storyId",ids.get(0))
            .putStringArrayListExtra("chain",ids));
    }
    private boolean include(Catalog.Entry e){
        if(!role.isEmpty())return e.role.equals(role);
        if(tab==2&&!host.library.starred(e.id)||tab==3&&host.library.watched(e.id)<0)return false;
        if(!names.matches(e.id,query))return false;
        switch(kind){
            case 2:return e.live;
            case 3:return !e.live;
            case 4:return e.chinese;
            case 5:return !e.chinese;
            case 6:return e.voice;
            default:return true;
        }
    }
    void refresh(){
        if(data==null)return;
        boolean detail=!role.isEmpty();
        visible.clear();
        for(Catalog.Entry e:data.all)if(include(e))visible.add(e);
        if(!detail&&kind==1)visible.sort(Comparator.comparingLong((Catalog.Entry e)->e.added).reversed());
        else if(!detail&&tab==3)visible.sort(Comparator.comparingLong((Catalog.Entry e)->host.library.watched(e.id)).reversed());
        if(cast()){
            Set<String> seen=new HashSet<>();
            visible.removeIf(e->!seen.add(e.role));
        }
        for(int i=0;i<nav.length;i++){
            nav[i].setTextColor(i==tab?GOLD:MUTED);
            nav[i].setBackground(shape(i==tab?0xff302b2b:INK));
        }
        heading.setText(detail?"‹  "+names.title(role):tab==0?"深渊放映室":tab==3?"最近观看":tabs[tab]);
        stats.setText(detail?"已收录 "+visible.size()+" 段 · 按章节顺序播放":
            data.all.size()+" 段  ·  "+data.roles.size()+" 位角色  ·  "+data.live+" Live2D  ·  "+data.chinese+" 份中文字幕");
        search.setText(query.isEmpty()?"搜索角色或编号":"搜索  "+query);
        filter.setText(labels[kind]+" ▾");
        ((View)filter.getParent()).setVisibility(detail?GONE:VISIBLE);
        feature.setVisibility(VISIBLE);
        if(data.all.isEmpty())feature.setText("连接游戏并导入 CG");
        else if(detail)feature.setText("▶  从头连续播放  ·  "+visible.size()+" 段");
        else if(tab==0&&!visible.isEmpty()){
            Catalog.Entry e=Collections.max(visible,Comparator.comparingLong(v->host.library.watched(v.id)));
            String progress=host.library.progress(e.id);
            feature.setText("▶  "+(progress.isEmpty()?"精选":"继续")+"  "+names.title(e.id)+" · "+e.label()+"  "+progress);
            feature.setTag(e.id);
        }else feature.setVisibility(GONE);
        empty.setText(data.all.isEmpty()?"离线库为空\n导入一次，以后可直接在这里播放":
            tab==2?"暂无匹配的收藏 · 点击星标收藏":"没有匹配的剧情");
        cards.notifyDataSetChanged();
    }

    private final class Card extends LinearLayout {
        Catalog.Entry entry;
        final ImageView image=new ImageView(host);
        final TextView title=text("",15,Color.WHITE),info=text("",12,MUTED),meta=text("",11,GOLD);
        final TextView star=action("",()->{host.library.toggle(entry.id);refresh();});
        Card(){
            super(host);
            setOrientation(VERTICAL);
            GradientDrawable bg=shape(0xff202738);
            setBackground(bg);setClipToOutline(true);
            FrameLayout art=new FrameLayout(host);
            art.setBackgroundColor(0xff2e374e);
            TextView placeholder=text("◆",22,0xff697891);placeholder.setGravity(Gravity.CENTER);
            art.addView(placeholder);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            art.addView(image);
            star.setTextSize(21);star.setBackground(shape(0xb8111522));
            art.addView(star,new FrameLayout.LayoutParams(px(44),px(44),Gravity.END));
            addView(art,new LayoutParams(-1,px(94)));
            for(TextView t:new TextView[]{title,info,meta}){
                t.setPadding(px(10),px(3),px(6),px(3));addView(t);
            }
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setPadding(px(10),px(8),px(6),px(2));
            meta.setPadding(px(10),px(1),px(6),px(10));
            OnLongClickListener manageEntry=v->{
                if(cast())detail(entry);
                else if(host.manageEnabled())EntryDialog.open(host,names,entry);
                return true;
            };
            setOnLongClickListener(manageEntry);
            title.setOnLongClickListener(manageEntry);
            setOnClickListener(v->{if(cast())detail(entry);else host.play(entry.id);});
            title.setOnClickListener(v->{if(role.isEmpty())detail(entry);else host.play(entry.id);});
        }
        void bind(Catalog.Entry e){
            entry=e;
            star.setVisibility(cast()?GONE:VISIBLE);
            star.setText(host.library.starred(e.id)?"★":"☆");
            star.setContentDescription((host.library.starred(e.id)?"取消收藏 ":"收藏 ")+e.id);
            title.setText(names.title(e.id)+(role.isEmpty()?"  ›":""));
            info.setText(cast()?data.roles.get(e.role).size()+" 段剧情":e.label()+"  "+host.library.progress(e.id));
            meta.setText(cast()?"查看章节与连播":(e.chinese?"中文":"日文")+(e.voice?" · 语音":"")+"  "+e.id);
            covers.bind(image,data.covers.getOrDefault(e.chapter,data.covers.get(e.role)));
        }
    }
    private final class Cards extends BaseAdapter {
        public int getCount(){return visible.size();}
        public Catalog.Entry getItem(int i){return visible.get(i);}
        public long getItemId(int i){return Long.parseLong(getItem(i).id);}
        public View getView(int i,View recycled,ViewGroup parent){
            Card card=recycled==null?new Card():(Card)recycled;
            card.bind(getItem(i));
            return card;
        }
    }
}
