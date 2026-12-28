package org.dotabyss.player;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.Color;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;


public final class Main extends Activity {
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    TextView status;
    ListView rows;
    private Chapters chapters;
    private LinearLayout filters;
    private Button search,category,manage;
    private Map<String,Importer.Report> reports=Collections.emptyMap();
    WatchLibrary library;
    private enum ViewMode {
        ALL("全部"),STARS("收藏"),RECENT("最近观看");
        final String title;
        ViewMode(String title){this.title=title;}
    }
    private ViewMode mode=ViewMode.ALL;
    private CheckBox onlyLive;
    private String query="";
    private List<Importer.Scene> currentScenes=Collections.emptyList();
    Spinner sources;
    Button scan;
    Wireless adb;
    Button pair;
    private Gallery gallery;
    private View resources;
    private Button offline,importAll;
    private List<String> saved=new ArrayList<>();
    void play(String id){
        if(manage.isEnabled())startActivity(new Intent(this,Player.class).putExtra("storyId",id));
    }
    void section(boolean libraryPage){
        resources.setVisibility(libraryPage?View.GONE:View.VISIBLE);
        gallery.setVisibility(libraryPage?View.VISIBLE:View.GONE);
        if(libraryPage)gallery.refresh();
    }
    @Override public void onBackPressed(){
        if(gallery.getVisibility()!=View.VISIBLE)section(true);
        else if(!gallery.back())super.onBackPressed();
    }
    void refreshRecent(){
        offline.setText("‹ 离线库 · "+saved.size()+" 条");
        if(gallery.isShown())gallery.refresh();
    }
    void reloadSaved(){
        worker.execute(()->{
            try{
                OfflineStore.recover(getFilesDir());
                List<String> ids=OfflineStore.ids(getFilesDir());
                Catalog catalog=new Catalog(getFilesDir(),ids);
                runOnUiThread(()->{
                    if(isDestroyed())return;
                    saved=ids;
                    gallery.catalog(catalog);
                    offline.setText("‹ 离线库 · "+saved.size()+" 条");
                    chapters.notifyDataSetChanged();
                });
            }catch(IOException e){
                runOnUiThread(()->Toast.makeText(this,"离线库读取失败",Toast.LENGTH_SHORT).show());
            }
        });
    }
    boolean saved(String id){return saved.contains(id);}
    boolean manageEnabled(){return manage.isEnabled();}
    void openOffline(){new OfflineDialog(this,chapters).open();}
    private LocalDiscovery discovery;
    private SharedPreferences prefs;
    private static final int PAIR = 1, SCAN = 2;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener =
        (store, key) -> { if (PairService.STATE.equals(key)) consumeResult(); };

    private void consumeResult() {
        String state = prefs.getString(PairService.STATE, null);
        if (state == null) return;
        prefs.edit().remove(PairService.STATE).apply();
        section(false);
        message(state);
        if (prefs.getBoolean(PairService.READY, false)) {
            pair.setText("重新配对");
            begin(SCAN);
        }
    }

    @Override protected void onStart() {
        super.onStart();
        gallery.checkUpdates();
        prefs.registerOnSharedPreferenceChangeListener(listener);
        consumeResult();
    }

    @Override protected void onStop() {
        prefs.unregisterOnSharedPreferenceChangeListener(listener);
        super.onStop();
    }

    private void begin(int action) {
        List<String> permissions = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 37) permissions.add("android.permission.ACCESS_LOCAL_NETWORK");
        if (action == PAIR && Build.VERSION.SDK_INT >= 33)
            permissions.add("android.permission.POST_NOTIFICATIONS");
        permissions.removeIf(name -> checkSelfPermission(name) == 0);
        if (!permissions.isEmpty()) {
            requestPermissions(permissions.toArray(new String[0]), action);
            return;
        }
        if (action == SCAN) {
            busy("正在查找本机无线调试…");
            discovery = new LocalDiscovery(this, LocalDiscovery.CONNECT, 12, port -> {
                if (port == 0) message("未发现本机。请连接 Wi-Fi 并开启无线调试，再点扫描。");
                else load(port);
            });
            return;
        }
        PairService.channel(this);
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (!nm.areNotificationsEnabled() ||
            nm.getNotificationChannel(PairService.CHANNEL).getImportance() == 0) {
            message("请允许配对通知，再点首次配对。");
            startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName()));
            return;
        }
        message("打开无线调试 → 使用配对码配对设备，在通知栏输入六位码。");
        startForegroundService(new Intent(this, PairService.class).setAction(PairService.START));
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .putExtra(":settings:fragment_args_key", "toggle_adb_wireless"));
        } catch (ActivityNotFoundException | SecurityException e) {
            startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS));
        }
    }

    @Override public void onRequestPermissionsResult(int action, String[] names, int[] results) {
        super.onRequestPermissionsResult(action, names, results);
        if (results.length == 0) return;
        for (int result : results) {
            if (result != 0) {
                message("请在应用设置允许所请求的权限后重试。");
                return;
            }
        }
        begin(action);
    }
    void error(String msg,Throwable e){
        String reason=e.getClass().getSimpleName();
        android.util.Log.w("AbyssImport",reason+" "+Arrays.toString(e.getStackTrace()));
        message(msg+"（"+reason+"）");
    }
    void busy(String msg){offline.setEnabled(false);importAll.setEnabled(false);manage.setEnabled(false);search.setEnabled(false);category.setEnabled(false);onlyLive.setEnabled(false);sources.setEnabled(false);scan.setEnabled(false);pair.setEnabled(false);status.setText(msg);}
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    TextView label(String s,int size){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);
        t.setTextColor(Color.rgb(234,225,207));t.setPadding(0,dp(8),0,dp(8));return t;
    }
    void message(String text){
        android.util.Log.i("AbyssImport",text);
        runOnUiThread(()->{status.setText(text);offline.setEnabled(true);importAll.setEnabled(true);manage.setEnabled(true);search.setEnabled(true);category.setEnabled(true);onlyLive.setEnabled(true);sources.setEnabled(true);scan.setEnabled(true);pair.setEnabled(true);});
    }
    public void onCreate(Bundle b){
        super.onCreate(b);
        prefs=getSharedPreferences(PairService.PREFS,0);
        library=new WatchLibrary(this);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        LinearLayout page=new LinearLayout(this);
        page.setBackgroundColor(0xff111621);
        page.setOnApplyWindowInsetsListener((v,w)->{
            v.setPadding(dp(20)+w.getSystemWindowInsetLeft(),dp(16)+w.getSystemWindowInsetTop(),
                dp(20)+w.getSystemWindowInsetRight(),dp(8)+w.getSystemWindowInsetBottom());
            return w;
        });
        offline=new Button(this);
        offline.setOnClickListener(v->section(true));
        root.addView(offline);
        pair=new Button(this);pair.setText("首次配对");pair.setOnClickListener(v->begin(PAIR));
        manage=new Button(this);manage.setText("缺件检查");
        manage.setOnClickListener(v->new ResourcesDialog(this,reports).open());
        LinearLayout actions=new LinearLayout(this);
        actions.addView(pair,new LinearLayout.LayoutParams(0,-2,1));
        actions.addView(manage,new LinearLayout.LayoutParams(0,-2,1));
        root.addView(actions);
        scan=new Button(this);scan.setText("连接本机并扫描游戏缓存");
        root.addView(scan);
        status=label("开启无线调试，首次使用请配对。只连接本机。",14);root.addView(status);
        sources=new Spinner(this);
        sources.setVisibility(View.GONE);
        root.addView(sources,new LinearLayout.LayoutParams(-1,dp(48)));
        importAll=new Button(this);
        importAll.setVisibility(View.GONE);
        root.addView(importAll);
        filters=new LinearLayout(this);
        filters.setVisibility(View.GONE);
        filters.setGravity(Gravity.CENTER_VERTICAL);
        category=new Button(this);
        category.setText(mode.title+" ▾");
        category.setMinWidth(dp(62));
        category.setMinimumWidth(dp(62));
        category.setOnClickListener(v->{
            ViewMode[] modes=ViewMode.values();
            String[] labels=new String[modes.length];
            for(int i=0;i<modes.length;i++)labels[i]=modes[i].title;
            new AlertDialog.Builder(this).setTitle("剧情列表")
                .setSingleChoiceItems(labels,mode.ordinal(),(dialog,index)->{
                    mode=modes[index];
                    category.setText(mode.title+" ▾");
                    filterScenes();
                    dialog.dismiss();
                }).show();
        });
        filters.addView(category);
        search=new Button(this);
        search.setSingleLine(true);
        search.setEllipsize(android.text.TextUtils.TruncateAt.END);
        search.setText("搜索角色或编号");
        search.setOnClickListener(v->editQuery());
        filters.addView(search,new LinearLayout.LayoutParams(0,-2,1));
        onlyLive=new CheckBox(this);
        onlyLive.setText("仅 Live2D");
        onlyLive.setOnCheckedChangeListener((v,checked)->filterScenes());
        filters.addView(onlyLive);
        root.addView(filters);
        chapters=new Chapters(this);
        rows=new ListView(this);
        ScrollView sidebar=new ScrollView(this){
            @Override protected void onMeasure(int width,int height){
                if(page.getOrientation()==LinearLayout.VERTICAL)
                    height=MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(height)*2/3,MeasureSpec.AT_MOST);
                super.onMeasure(width,height);
            }
        };
        sidebar.addView(root);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(sidebar,new LinearLayout.LayoutParams(-1,-2));
        page.addView(rows,new LinearLayout.LayoutParams(-1,0,1));
        page.addOnLayoutChangeListener((v,l,t,r,bottom,ol,ot,or,ob)->{
            if(r-l==or-ol&&bottom-t==ob-ot)return;
            boolean wide=r-l>bottom-t && r-l>=dp(580);
            page.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
            sidebar.setLayoutParams(wide?new LinearLayout.LayoutParams(0,-1,4):
                new LinearLayout.LayoutParams(-1,-2));
            rows.setLayoutParams(wide?new LinearLayout.LayoutParams(0,-1,6):
                new LinearLayout.LayoutParams(-1,0,1));
        });
        resources=page;
        gallery=new Gallery(this,chapters);
        FrameLayout container=new FrameLayout(this);
        container.addView(page);
        container.addView(gallery);
        page.setVisibility(View.GONE);
        setContentView(container);
        if(Build.VERSION.SDK_INT>=33)getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,()->{
                if(resources.isShown())section(true);
                else if(!gallery.back())moveTaskToBack(true);
            });
        if(Build.VERSION.SDK_INT<30){busy("无线调试需要 Android 11 或更高版本");offline.setEnabled(true);importAll.setEnabled(true);manage.setEnabled(true);return;}
        scan.setOnClickListener(v->begin(SCAN));
        if(prefs.getBoolean(PairService.READY,false)){
            pair.setText("重新配对");
            status.setText("已配对。开启无线调试后，点连接即可扫描。");
        }
        else status.setText("点首次配对 → 无线调试 → 使用配对码配对设备。下拉通知栏输入六位码即可。");
    }
    void load(int n){
        busy("正在连接本机并匹配剧情…");chapters.clear();
        sources.setVisibility(View.GONE);
        importAll.setVisibility(View.GONE);
        sources.setOnItemSelectedListener(null);
        sources.setAdapter(null);
        filters.setVisibility(View.GONE);
        currentScenes=Collections.emptyList();
        refreshRecent();
        reports=Collections.emptyMap();
        worker.execute(()->{
            try{
                if(adb==null)adb=new Wireless();
                if(adb.isConnected())adb.disconnect();
                if(!adb.connect("127.0.0.1",n))throw new java.io.IOException();
                prefs.edit().putBoolean(PairService.READY,true).apply();
                long started=SystemClock.elapsedRealtime();
                Importer importer=new Importer(adb);
                List<Importer.Scene> list=importer.scan();
                android.util.Log.i("AbyssImport","Scan ms: "+(SystemClock.elapsedRealtime()-started));
                runOnUiThread(()->showSources(importer,list));
            }catch(Exception|LinkageError e){error("连接或扫描失败，请检查无线调试或重新配对",e);}
        });
    }
    private void showSources(Importer importer,List<Importer.Scene> list){
        if(isDestroyed()||isFinishing())return;
        Map<String,List<Importer.Scene>> groups=new TreeMap<>();
        reports=importer.reports;
        for(String name:reports.keySet())groups.put(name,new ArrayList<>());
        for(Importer.Scene scene:list)groups.get(scene.source).add(scene);
        if(groups.isEmpty()){
            message("未找到已缓存的剧情，请先在游戏内下载资源");
            return;
        }
        List<String> names=new ArrayList<>(groups.keySet());
        names.sort((a,b)->Integer.compare(groups.get(b).size(),groups.get(a).size()));
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sources.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> parent){}
            public void onItemSelected(AdapterView<?> parent,View v,int index,long id){
                String name=names.get(index);
                prefs.edit().putString("lastSource",name).apply();
                currentScenes=groups.get(name);
                refreshRecent();
                importAll.setText("一键导入全部 CG · "+currentScenes.size()+" 条");
                importAll.setVisibility(currentScenes.isEmpty()?View.GONE:View.VISIBLE);
                importAll.setOnClickListener(button->startImport(importer,currentScenes,true));
                filterScenes();
            }
        });
        int selected=Math.max(0,names.indexOf(prefs.getString("lastSource","")));
        chapters.select=s->startImport(importer,Collections.singletonList(s),false);
        rows.setAdapter(chapters);
        sources.setAdapter(adapter);
        sources.setSelection(selected);
        sources.setVisibility(View.VISIBLE);
        filters.setVisibility(View.VISIBLE);
        message("已找到 "+names.size()+" 个来源");
    }
    private void editQuery(){
        EditText input=new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        input.setHint("中文名、日文名或编号");
        input.setText(query);
        input.selectAll();
        AlertDialog dialog=new AlertDialog.Builder(this)
            .setTitle("搜索角色或编号").setView(input)
            .setPositiveButton("搜索",(d,w)->{query=input.getText().toString().trim();filterScenes();})
            .setNeutralButton("清除",(d,w)->{query="";filterScenes();})
            .setNegativeButton("取消",null).create();
        input.setOnEditorActionListener((v,action,event)->{
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            return true;
        });
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();
        input.requestFocus();
    }
    private boolean resumed;
    boolean isResumedForImport(){return resumed;}
    @Override protected void onPause(){
        resumed=false;
        super.onPause();
    }
    @Override protected void onResume(){
        super.onResume();
        resumed=true;
        reloadSaved();
        if(!currentScenes.isEmpty()&&scan.isEnabled())filterScenes(false);
    }

    void toggleStar(String id){
        if(!scan.isEnabled())return;
        boolean starred=library.toggle(id);
        Toast.makeText(this,starred?"已收藏本段":"已取消收藏",Toast.LENGTH_SHORT).show();
        refreshRecent();
        filterScenes(false);
    }

    private void filterScenes(){filterScenes(true);}
    private void filterScenes(boolean reset){
        search.setText(query.isEmpty()?"搜索角色或编号":query);
        List<Importer.Scene> matches=new ArrayList<>();
        int live=0;
        for(Importer.Scene scene:currentScenes){
            if(mode==ViewMode.STARS&&!library.starred(scene.id))continue;
            if(mode==ViewMode.RECENT&&library.watched(scene.id)<0)continue;
            if(onlyLive.isChecked()&&!scene.live())continue;
            if(!chapters.matches(scene,query))continue;
            matches.add(scene);
            if(scene.live())live++;
        }
        boolean recentMode=mode==ViewMode.RECENT;
        if(recentMode)matches.sort(Comparator.comparingLong((Importer.Scene s)->library.watched(s.id)).reversed());
        else matches.sort(Comparator.comparing(s->s.id));
        String empty=mode==ViewMode.STARS?"没有匹配的收藏，长按分段按钮即可收藏":"没有匹配的剧情，请调整筛选条件";
        if(currentScenes.isEmpty())empty="此来源没有本地脚本，请在游戏中下载后重新扫描";
        status.setText(matches.isEmpty()?empty:
            "显示 "+matches.size()+" / "+currentScenes.size()+" 条剧情，含 "+live+" 组模型");
        chapters.update(currentScenes,matches,recentMode);
        if(reset||recentMode)rows.setSelection(0);
    }
    void deleteOffline(List<String> ids){
        if(!manage.isEnabled())return;
        offline.setEnabled(false);
        importAll.setEnabled(false);manage.setEnabled(false);
        scan.setEnabled(false);
        pair.setEnabled(false);
        worker.execute(()->{
            String result;
            try{
                OfflineStore.delete(getFilesDir(),ids);
                result="已删除 "+ids.size()+" 条离线剧情";
            }catch(IOException e){result="删除未完成，请检查存储后重试";}
            String notice=result;
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing())return;
                gallery.invalidateCovers();
                saved.removeAll(ids);
                refreshRecent();
                reloadSaved();
                offline.setEnabled(true);
                importAll.setEnabled(true);manage.setEnabled(true);
                scan.setEnabled(Build.VERSION.SDK_INT>=30);
                pair.setEnabled(Build.VERSION.SDK_INT>=30);
                Toast.makeText(this,notice,Toast.LENGTH_SHORT).show();
            });
        });
    }
    private ImportTask activeImport;
    private void startImport(Importer importer,List<Importer.Scene> scenes,boolean batch){
        if(!scan.isEnabled()||activeImport!=null)return;
        activeImport=new ImportTask(this,importer,scenes,batch);
        activeImport.start();
    }
    void importFinished(String text,String id,boolean autoplay){
        activeImport=null;
        gallery.invalidateCovers();
        reloadSaved();
        message(text);
        if(autoplay)play(id);
    }
    private Migration migration;
    @Override protected void onActivityResult(int code,int result,Intent intent){
        super.onActivityResult(code,result,intent);
        if(result==RESULT_OK&&intent!=null&&intent.getData()!=null)
            if(Migration.handles(code)){
                migration=new Migration(this);
                migration.run(code,intent.getData());
            }else Backup.handle(this,code,intent.getData());
    }
    public void onDestroy(){
        if(activeImport!=null)activeImport.close();
        if(migration!=null)migration.stop();
        gallery.close();
        chapters.clear();
        if(discovery!=null)discovery.close();
        worker.execute(()->{try{if(adb!=null)adb.close();}catch(Exception ignored){}});
        worker.shutdown();super.onDestroy();
    }
}
