package org.dotabyss.player;

import android.graphics.Bitmap;
import android.util.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.function.Consumer;

final class Chapters extends BaseAdapter {
    private final Main owner;
    private final List<List<Importer.Scene>> groups=new ArrayList<>();
    private final Map<String,String> thumbs=new HashMap<>();
    private final LruCache<String,Bitmap> cache=new LruCache<>(24);
    private JSONObject names=new JSONObject();
    Consumer<Importer.Scene> select;

    Chapters(Main owner){
        this.owner=owner;
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(
                owner.getAssets().open("characters.json"),"UTF-8"))){
            names=new JSONObject(reader.readLine());
        }catch(IOException|JSONException ignored){ /* ID-only build */ }
    }
    private String key(Importer.Scene s){return s.id.substring(0,10);}
    boolean matches(Importer.Scene s,String query){return matches(s.id,query);}
    boolean matches(String id,String query){
        if(id.contains(query))return true;
        JSONObject info=names.optJSONObject(id.substring(0,6));
        if(info==null)return false;
        JSONArray aliases=info.optJSONArray("aliases");
        if(aliases!=null)for(int i=0;i<aliases.length();i++)
            if(aliases.optString(i).contains(query))return true;
        return info.optString("cn").contains(query)||info.optString("ja").contains(query);
    }

    String title(String id){
        String role=id.substring(0,6);
        JSONObject info=names.optJSONObject(role);
        String name=info==null?role:info.optString("cn","");
        if(name.isEmpty())name=info.optString("ja",role);
        return name;
    }

    private volatile int generation;
    void clear(){
        generation++;
        groups.clear();
        thumbs.clear();
        notifyDataSetChanged();
    }
    void update(List<Importer.Scene> all,List<Importer.Scene> matches,boolean recent){
        generation++;
        thumbs.clear();
        for(Importer.Scene s:all)if(s.parts.containsKey("thumb"))thumbs.put(key(s),s.parts.get("thumb"));
        Map<String,List<Importer.Scene>> chapters=new LinkedHashMap<>();
        for(Importer.Scene s:matches)chapters.computeIfAbsent(recent?s.id:key(s),k->new ArrayList<>()).add(s);
        groups.clear();
        groups.addAll(chapters.values());
        for(List<Importer.Scene> parts:groups)parts.sort(Comparator.comparing(s->s.id));
        notifyDataSetChanged();
    }
    public int getCount(){return groups.size();}
    public List<Importer.Scene> getItem(int i){return groups.get(i);}
    public long getItemId(int i){return i;}
    public boolean areAllItemsEnabled(){return false;}
    public boolean isEnabled(int i){return false;}

    private final class Row extends LinearLayout {
        final ImageView image=new ImageView(owner);
        final TextView title=new TextView(owner);
        final LinearLayout buttons=new LinearLayout(owner);
        volatile String bound;
        Row(){
            super(owner);
            setGravity(Gravity.CENTER_VERTICAL);
            addView(image,new LayoutParams(owner.dp(98),owner.dp(60)));
            LinearLayout detail=new LinearLayout(owner);
            detail.setOrientation(VERTICAL);
            detail.setPadding(owner.dp(8),owner.dp(8),0,0);
            title.setTextSize(15);
            title.setTextColor(0xffffe0a1);
            detail.addView(title);
            detail.addView(buttons);
            addView(detail,new LayoutParams(0,-2,1));
        }
    }
    public View getView(int i,View recycled,ViewGroup parent){
        Row row=recycled==null?new Row():(Row)recycled;
        List<Importer.Scene> parts=getItem(i);
        Importer.Scene first=parts.get(0);
        String chapter=key(first);
        row.title.setText(title(first.id)+" · "+chapter);
        row.buttons.removeAllViews();
        for(Importer.Scene s:parts){
            Button b=new Button(owner,null,android.R.attr.borderlessButtonStyle);
            String label=s.live()?"Live2D":"第"+s.id.charAt(10)+"段";
            String progress=owner.library.progress(s.id);
            boolean starred=owner.library.starred(s.id);
            if(owner.saved(s.id))label="✓ "+label;
            b.setText((starred?"★ ":"")+label+(progress.isEmpty()?"":"\n"+progress));
            b.setMaxLines(2);
            b.setContentDescription(s.id+" "+label+" "+progress+(starred?" 已收藏":"")+"，长按切换收藏");
            b.setOnLongClickListener(v->{owner.toggleStar(s.id);return true;});
            b.setTextSize(13);
            b.setPadding(0,0,0,0);
            b.setAllCaps(false);
            b.setTextColor(s.live()?0xffffe0a1:0xffe3dce9);
            b.setOnClickListener(v->select.accept(s));
            row.buttons.addView(b,new LinearLayout.LayoutParams(0,owner.dp(48),1));
        }
        bind(row,first.source,thumbs.get(chapter));
        return row;
    }

    private void bind(Row row,String source,String hash){
        row.bound=hash;
        Bitmap cached=hash==null?null:cache.get(hash);
        row.image.setImageBitmap(cached);
        if(hash==null||cached!=null||owner.worker.isShutdown())return;
        int token=generation;
        // Debounce scrolling; share the import queue so only one bundle is read at a time.
        row.postDelayed(()->{
            if(token!=generation||!hash.equals(row.bound)||!row.isAttachedToWindow()||owner.worker.isShutdown())return;
            owner.worker.execute(()->{
                if(token!=generation||!hash.equals(row.bound))return;
                try{
                    Bitmap bitmap=cache.get(hash);
                    if(bitmap==null){
                        bitmap=thumbnail(owner.adb.bundle(source,hash));
                        cache.put(hash,bitmap);
                    }
                    Bitmap ready=bitmap;
                    owner.runOnUiThread(()->{
                        if(token==generation&&hash.equals(row.bound))row.image.setImageBitmap(ready);
                    });
                }catch(IOException|RuntimeException e){Log.w("AbyssThumb","Preview unavailable",e);}
            });
        },150);
    }
    private static Bitmap thumbnail(byte[] bundle)throws IOException{
        Media.Texture[] texture={null};
        ByteBuffer[] stream={null};
        UnityBundle.unpack(bundle,(type,b)->{
            if(type==28)texture[0]=new Media.Texture(b);
            if(type==-1)stream[0]=b;
        });
        Media.Texture t=texture[0];
        ByteBuffer data=stream[0];
        UnityBundle.check(t!=null&&data!=null&&t.width<=2048&&t.height<=2048);
        UnityBundle.check(t.offset>=0&&t.offset<=data.limit()-t.size());
        byte[] raw=new byte[t.size()];
        data.position(t.offset);
        data.get(raw);
        Bitmap full=t.decode(raw);
        int w=Math.min(320,t.width);
        Bitmap small=Bitmap.createScaledBitmap(full,w,Math.max(1,w*t.height/t.width),true);
        if(full!=small)full.recycle();
        Log.d("AbyssThumb","Preview "+small.getWidth()+"x"+small.getHeight());
        return small;
    }
}
