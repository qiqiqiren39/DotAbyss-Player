package org.dotabyss.player;

import android.util.Log;
import android.webkit.*;
import org.json.*;
import java.io.*;
import java.util.*;

final class Stage extends WebViewClient {
    private static final String BASE="https://player.invalid/";
    private final File home;
    private final WebView view;
    private final Map<String,Media.Texture> textures=new TreeMap<>();
    private final Map<String,File> clips=new HashMap<>();
    private final Runnable onReady,fallback;
    private byte[] model,manifest;

    Stage(WebView view, File home, Runnable onReady, Runnable fallback){
        this.view=view;
        this.home=home;
        this.onReady=onReady;
        this.fallback=fallback;
        view.setWebViewClient(this);
        view.setBackgroundColor(0xff111621);
        WebSettings settings=view.getSettings();
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccess(false);
        settings.setBlockNetworkLoads(true);
        settings.setJavaScriptEnabled(true);
        view.setWebChromeClient(new WebChromeClient(){
            @Override public boolean onConsoleMessage(ConsoleMessage m){
                String text=m.message();
                if(text.matches("Stage [a-zA-Z0-9 .:_-]{1,96}"))Log.i("AbyssPlayer",text);
                if(text.startsWith("Stage ready "))view.post(onReady);
                if(text.startsWith("Stage error"))view.post(fallback);
                return true;
            }
        });
    }

    void prepare()throws Exception{
        File[] files=home.listFiles();
        if(files==null)throw new IOException();
        for(File f:files){
            String name=f.getName();
            if(name.matches("prefab-[0-9]+\\.tex")){
                Media.Texture t=new Media.Texture(f);
                if(t.name.matches("texture_[0-9]+"))textures.put(t.name+".png",t);
            }else if(name.matches("clip-[0-9]+\\.bin|fade-[a-f0-9]+\\.bin")){
                try(DataInputStream in=new DataInputStream(new FileInputStream(f))){
                    boolean fade=name.startsWith("fade");
                    if(fade)in.skipBytes(28);
                    int n=Integer.reverseBytes(in.readInt());
                    if(n<=0 || n>128)continue;
                    byte[] data=new byte[n];in.readFully(data);
                    String id=new String(data,"UTF-8").toLowerCase(Locale.ROOT).replaceFirst("\\.fade$","");
                    if(id.matches("[a-z0-9_-]+"))clips.put(id+(fade?".fade":".clip"),f);
                }
            }
        }
        UnityBundle.check(!textures.isEmpty());
        JSONObject refs=new JSONObject().put("Moc","model.moc3").put("Textures",new JSONArray(textures.keySet()));
        model=new JSONObject().put("Version",3).put("FileReferences",refs).toString().getBytes("UTF-8");
        manifest=new JSONArray(clips.keySet()).toString().getBytes("UTF-8");
    }

    void start(){view.loadUrl(BASE+"stage.html");}

    private boolean mosaic;
    void mosaic(boolean enabled){
        mosaic=enabled;
        view.evaluateJavascript("window.mosaic="+enabled,null);
    }
    void silence(){view.evaluateJavascript("window.speak?.('',[])",null);}
    void speak(String cue,int[] envelope){
        String suffix=cue.substring(cue.lastIndexOf('_')+1);
        if(suffix.matches("[0-9]+"))
            view.evaluateJavascript("window.speak?.("+JSONObject.quote(suffix)+","+Arrays.toString(envelope)+")",null);
    }

    private String frameMode="native";

    void setFrameMode(String mode){
        frameMode=mode;
        view.evaluateJavascript("window.frameMode="+JSONObject.quote(mode)+";window.fitStage?.()",null);
    }

    @Override public void onPageFinished(WebView v,String url){
        setFrameMode(frameMode);
        mosaic(mosaic);
    }

    void show(Dialogue.Pose line,boolean animate){
        JSONArray steps=new JSONArray();
        if(animate)line.steps.forEach((ms,pose)->steps.put(new JSONArray().put(ms.intValue()).put(new JSONArray(pose))));
        view.evaluateJavascript("window.pose="+new JSONArray(animate||line.steps.isEmpty()?line.motions:line.steps.get(line.steps.lastKey()))+
            ";window.poseSteps="+steps+";window.playLine?.("+animate+","+line.visible+")",null);
    }

    @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest req){return true;}

    @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest req){
        String path=req.getUrl().toString();
        try{
            if(!path.startsWith(BASE))throw new IOException();
            String file=path.substring(BASE.length()).split("\\?",2)[0];
            InputStream data;
            String type="application/octet-stream";
            if(file.equals("stage.html") || file.equals("stage.js") || file.equals("pixi.min.js") ||
                file.equals("cubism4.min.js") || file.equals("live2dcubismcore.min.js")){
                type=file.endsWith("html")?"text/html":"application/javascript";
                data=v.getContext().getAssets().open(file);
            }else if(file.equals("model.model3.json") || file.equals("clips.json")){
                type="application/json";
                data=new ByteArrayInputStream(file.startsWith("model")?model:manifest);
            }else if(file.equals("model.moc3"))data=new FileInputStream(new File(home,file));
            else if(textures.containsKey(file)){
                type="image/png";
                synchronized(textures){data=new ByteArrayInputStream(textures.get(file).png(home));}
            }else if(clips.containsKey(file))data=new FileInputStream(clips.get(file));
            else throw new FileNotFoundException();
            return new WebResourceResponse(type,null,data);
        }catch(Exception e){
            if(!path.endsWith("favicon.ico"))Log.w("AbyssPlayer","Asset: "+e.getClass().getSimpleName());
            return new WebResourceResponse("text/plain","UTF-8",404,"Missing",null,null);
        }
    }
}
