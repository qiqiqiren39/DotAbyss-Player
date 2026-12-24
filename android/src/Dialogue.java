package org.dotabyss.player;

import java.util.*;

final class Dialogue {
    final boolean narration,center,multi;
    final String speaker,text,voice,original;
    final List<Wait> ending=new ArrayList<>();
    final List<Wait> before;
    final Pose pose;

    static final class Sound {
        final String tag,cue;
        final int delay;
        final int fade;
        Sound(String tag,int fade,float volume,int delay){
            this.tag=tag;this.fade=fade;this.volume=volume;this.delay=delay;cue="";
        }
        Sound(String tag,int fade){
            this.tag=tag;this.fade=fade;delay=0;volume=-1;cue="";
        }
        final float volume;
        Sound(String[] a,int delay,int level){
            tag=a[1];cue=a[2];this.delay=delay;fade=level==4?Math.min(60000,millis(a,3)):0;
            float value=1;
            if(a.length>level)try{value=Float.parseFloat(a[level]);}catch(NumberFormatException ignored){}
            volume=Float.isFinite(value)?Math.min(1,Math.max(0,value)):1;
        }
    }

    // An interval may end in the middle of an asynchronous movement.
    static final class Tween {
        final float from;
        final int start,duration;
        final String kind;
        Tween(float from,int start,int duration,String kind){
            this.from=from;this.start=start;this.duration=duration;this.kind=kind;
        }
        static Tween make(float from,String[] a,int index,String kind){
            int duration=Math.min(60000,millis(a,index));
            int delay=Math.min(60000,millis(a,index+2));
            return duration+delay==0?null:new Tween(from,delay,duration,kind);
        }
        Tween after(int ms){
            return ms>=end()?null:new Tween(from,start-ms,duration,kind);
        }
        int end(){return start+duration;}
        float fraction(long t){
            if(t>=end())return 1;
            if(t<=start)return 0;
            float f=(t-start)/(float)duration;
            if(kind.startsWith("easeout"))return f*(2-f);
            if(kind.startsWith("easein"))return f*f;
            return f;
        }
        static float value(Tween tween,float target,long t){
            return tween==null?target:tween.from+(target-tween.from)*tween.fraction(t);
        }
    }

    // Jump and shake target a named layer, unlike CharaReaction. Their offsets
    // are transient and must never become the actor's saved coordinates.
    static final class Motion {
        final float x,y;
        final int start,period,end;
        Motion(float x,float y,int start,int period,int end){
            this.x=x;this.y=y;this.start=start;this.period=period;this.end=end;
        }
        static Motion parse(String[] a,boolean jump){
            int time=jump?4:5;
            if(a.length<=time+1)return null;
            int period=Math.min(60000,millis(a,time));
            if(period==0)return null;
            int count=Math.max(1,Math.min(100,(int)Actor.number(a[time+1])));
            int delay=Math.min(60000,millis(a,jump?7:12));
            int length=Math.min(jump?60000:1800,period*count);
            if(!jump && a.length>8 && a[8].equalsIgnoreCase("on"))length=1800;
            float x=jump?0:Actor.number(a[3]);
            float y=Actor.number(a[jump?3:4]);
            return new Motion(x,y,delay,period,delay+length);
        }
        Motion after(int ms){
            return ms>=end?null:new Motion(x,y,start-ms,period,end-ms);
        }
        private float phase(long t){
            if(t<start || t>=end)return 0;
            return (t-start)%period/(float)period;
        }
        float jumpOffset(long t){
            float f=phase(t);
            float rise=1-Math.abs(2*f-1);
            return y*rise*rise*(3-2*rise);
        }
        float shakeFactor(long t){
            float f=phase(t)*3;
            return f<1?f:f<2?3-2*f:f-3;
        }
    }

    static final class Actor {
        final String id;
        String face="normal";
        boolean closed,focused=true;
        int priority;
        Scenery.Track left=new Scenery.Track(0),right=new Scenery.Track(0);
        final TreeMap<Integer,List<String>> changes=new TreeMap<>();
        void change(String value){
            if(value.startsWith("pose"))pose=value;
            else if(value.equals("eyeclose"))closed=true;
            else if(value.equals("eyeopen"))closed=false;
            else face=value.startsWith("face")?value.substring(4):value;
        }
        void applyDue(long time){
            for(List<String> values:changes.headMap((int)Math.min(Integer.MAX_VALUE,time),true).values())
                for(String value:values)change(value);
        }
        // CastView samples frozen scene snapshots; reuse the pose between events.
        private int sampledTime;
        private Actor sampled;
        Actor at(long t){
            if(changes.isEmpty())return this;
            Integer key=changes.floorKey((int)Math.min(Integer.MAX_VALUE,t));
            if(key==null)return this;
            if(sampled==null||sampledTime!=key){
                sampledTime=key;
                sampled=new Actor(this);
                sampled.applyDue(key);
            }
            return sampled;
        }
        Scenery.Track height=new Scenery.Track(1);
        Scenery.Track[] rgba={new Scenery.Track(1),new Scenery.Track(1),new Scenery.Track(1),new Scenery.Track(1)};
        int tint(long t){
            int rgb=0;
            for(int i=0;i<3;i++)rgb=(rgb<<8)|Math.round(255*rgba[i].at(t));
            return rgb;
        }
        String pose="";
        Tween horizontal,vertical,zoom,fade,reaction,emotion;
        Motion jump,shake;
        int end(){
            int end=Math.max(jump==null?0:jump.end,shake==null?0:shake.end);
            for(Tween tween:new Tween[]{horizontal,vertical,zoom,fade,reaction,emotion})
                if(tween!=null)end=Math.max(end,tween.end());
            end=Math.max(end,height.end());
            end=Math.max(end,Math.max(left.end(),right.end()));
            for(Scenery.Track value:rgba)end=Math.max(end,value.end());
            return changes.isEmpty()?end:Math.max(end,changes.lastKey());
        }
        void stop(){
            x=Tween.value(horizontal,x,0);
            y=Tween.value(vertical,y,0);
            scale=Tween.value(zoom,scale,0);
            alpha=Tween.value(fade,alpha,0);
            horizontal=vertical=zoom=fade=reaction=emotion=null;
            jump=shake=null;
            changes.clear();
            left=left.freeze();right=right.freeze();height=height.freeze();
            for(int i=0;i<4;i++)rgba[i]=rgba[i].freeze();
        }
        void advance(int ms){
            left=left.after(ms);right=right.after(ms);
            height=height.after(ms);
            for(int i=0;i<4;i++)rgba[i]=rgba[i].after(ms);
            if(!changes.isEmpty()){
                applyDue(ms);
                TreeMap<Integer,List<String>> later=new TreeMap<>();
                changes.forEach((k,v)->{if(k>ms)later.put(k-ms,v);});
                changes.clear();changes.putAll(later);
            }
            if(jump!=null)jump=jump.after(ms);
            if(shake!=null)shake=shake.after(ms);
            if(horizontal!=null)horizontal=horizontal.after(ms);
            if(vertical!=null)vertical=vertical.after(ms);
            if(zoom!=null)zoom=zoom.after(ms);
            if(fade!=null)fade=fade.after(ms);
            if(reaction!=null)reaction=reaction.after(ms);
            if(emotion!=null)emotion=emotion.after(ms);
        }
        // Clip lengths in milliseconds from the desktop emotion metadata.
        static int emotionDuration(String kind){
            switch(kind){
                case "elated":return 1333;
                case "panic":return 1383;
                case "bepeevish":return 1433;
                case "sweat":return 1517;
                case "anger":case "exclamation":case "exclaques":case "flash":
                case "heart":case "imagination":case "laugh":case "question":
                case "sleepy":return 1600;
                case "trouble":return 1683;
                case "dull":case "flower":case "shock":case "speak":
                case "spirits":return 2017;
                case "shy":case "silence":return 2183;
                case "twinkle":return 2433;
                default:return 0;
            }
        }
        float x,y,alpha,scale=1;
        Actor(String id){this.id=id;}
        Actor(Actor a){
            height=a.height;rgba=a.rgba.clone();
            priority=a.priority;focused=a.focused;left=a.left;right=a.right;
            a.changes.forEach((k,v)->changes.put(k,new ArrayList<>(v)));
            id=a.id;face=a.face;closed=a.closed;
            horizontal=a.horizontal;vertical=a.vertical;zoom=a.zoom;fade=a.fade;
            jump=a.jump;shake=a.shake;
            reaction=a.reaction;emotion=a.emotion;pose=a.pose;
            x=a.x;y=a.y;alpha=a.alpha;scale=a.scale;
        }
        void update(String cmd,String[] a){
            String arg=a.length>2?a[2].toLowerCase(Locale.ROOT):"";
            switch(cmd){
                case "characolor":
                    for(int i=0;i<4&&i+3<a.length;i++)
                        rgba[i]=rgba[i].to(Math.max(0,Math.min(255,number(a[i+3])))/255f,
                            Math.min(60000,millis(a,2)),Math.min(60000,millis(a,8)),"linear");
                    break;
                case "emodelete":emotion=null;break;
                case "charaemo":
                    int length=emotionDuration(arg);
                    emotion=length==0?null:new Tween(0,Math.min(60000,millis(a,4)),length,arg);
                    break;
                case "charapose":case "charaface":
                    String value=cmd.equals("charapose")?String.format(Locale.ROOT,"pose%02d",(int)number(arg)):arg;
                    int delay=Math.min(60000,millis(a,4));
                    if(delay==0)change(value);
                    else changes.computeIfAbsent(delay,k->new ArrayList<>()).add(value);
                    break;
                case "priority":if(a.length>3)priority=(int)number(a[3]);break;
                case "charafocuson":focused=true;break;
                case "charafocusout":focused=false;break;
                case "charamask":
                    if(a.length>3){
                        int ms=Math.min(60000,millis(a,4)),start=Math.min(60000,millis(a,6));
                        left=left.to(Math.max(0,number(a[2])),ms,start,"linear");
                        right=right.to(Math.max(0,number(a[3])),ms,start,"linear");
                    }
                    break;
                case "charareaction":reaction=Tween.make(0,a,3,arg);break;
                case "charashow":case "charahide":
                    fade=Tween.make(Tween.value(fade,alpha,0),a,2,"linear");
                    alpha=cmd.equals("charashow")?1:0;
                    break;
                case "charashowalpha":
                    fade=Tween.make(Tween.value(fade,alpha,0),a,3,"linear");
                    alpha=Math.max(0,Math.min(1,number(arg)));break;
                case "charascale":
                    zoom=Tween.make(Tween.value(zoom,scale,0),a,3,"linear");
                    scale=Math.max(.05f,Math.min(5,number(arg)));break;
                case "charamove":
                    if(a.length<5)break;
                    float v=number(a[4]);
                    boolean relative=!arg.equals("set")&&!arg.endsWith("target");
                    switch(a[3].toLowerCase(Locale.ROOT)){
                        case "y":case "charaheight":
                            vertical=arg.equals("set")?null:Tween.make(Tween.value(vertical,y,0),a,5,arg);
                            y=(relative?y:0)+v;return;
                        case "leftd":v-=200;break;
                        case "rightd":v+=200;break;
                        case "leftt":v-=300;break;
                        case "rightt":v+=300;break;
                    }
                    horizontal=arg.equals("set")?null:Tween.make(Tween.value(horizontal,x,0),a,5,arg);
                    x=(relative?x:0)+v;
            }
        }
        static float number(String value){
            try{float n=Float.parseFloat(value);return Float.isFinite(n)?n:0;}
            catch(NumberFormatException e){return 0;}
        }
    }

    static final class Scene {
        final Map<String,Actor> actors=new LinkedHashMap<>();
        String background="",title="";
        boolean window=true;
        int end(){
            int end=scenery.end();
            for(Actor actor:actors.values())end=Math.max(end,actor.end());
            return end;
        }
        Sound music,ambient;
        int musicFade;
        Scenery.Track musicLevel=new Scenery.Track(1),ambientLevel=new Scenery.Track(1);
        Scenery.Track effectLevel=new Scenery.Track(1);
        final List<Sound> effects=new ArrayList<>();
        Scenery scenery=new Scenery();
        Scene(){}
        Scene(Scene source){
            scenery=source.scenery;
            source.actors.forEach((tag,actor)->actors.put(tag,new Actor(actor)));
            background=source.background;window=source.window;title=source.title;
            musicFade=source.musicFade;source.musicFade=0;
            musicLevel=source.musicLevel;ambientLevel=source.ambientLevel;
            effectLevel=source.effectLevel;
            music=source.music;
            ambient=source.ambient;
            effects.addAll(source.effects);
            source.effects.clear();
        }
        static boolean matches(String tag,String name){
            return tag.isEmpty()||tag.equalsIgnoreCase("all")||tag.equals(name);
        }
        private static float opacity(String value){
            float n=Actor.number(value);
            return Math.max(0,Math.min(1,n>1?n/255:n));
        }
        void update(String[] a){
            String command=a[0].toLowerCase(Locale.ROOT);
            String tag=a.length>1?a[1]:"";
            if(tag.equalsIgnoreCase("chara") && a.length>2){
                Actor target=actors.get(a[2]);
                if(target!=null)switch(command){
                    case "jump":case "asyncjump":target.jump=Motion.parse(a,true);return;
                    case "shake":case "asyncshake":target.shake=Motion.parse(a,false);return;
                    case "jumpstop":target.jump=null;return;
                    case "shakestop":target.shake=null;return;
                }
            }
            String op=command.replaceFirst("^async","");
            switch(op){
                case "title":title=tag;break;
                case "uivisible":case "adultui":window=tag.equalsIgnoreCase("on");break;
                case "cleanskip":title="";window=false;break;
                case "messagetextwindow":case "window":window=tag.equalsIgnoreCase("on");title="";break;
                case "charafocusonall":case "charafocusoutall":
                    for(Actor actor:actors.values())if(!actor.id.startsWith("abg"))actor.focused=op.equals("charafocusonall");
                    break;
                case "charadelete":case "subimagedelete":actors.remove(tag);break;
                case "subimage":
                    String file=tag.substring(tag.lastIndexOf('/')+1).toLowerCase(Locale.ROOT);
                    if(a.length>3 && file.matches("abg[a-z0-9_]+")){
                        Actor item=new Actor(file);
                        item.alpha=opacity(a[3]);
                        if(a.length>5)item.priority=(int)Actor.number(a[5]);
                        actors.put(a[2],item);
                    }
                    break;
                case "subimagefade":
                    Actor item=actors.get(tag);
                    if(item!=null && a.length>3){
                        item.fade=Tween.make(opacity(a[2]),a,4,"linear");
                        item.alpha=opacity(a[3]);
                    }
                    break;
                case "move":case "scale":
                    if(tag.equalsIgnoreCase("subimage") && a.length>5 && actors.containsKey(a[2])){
                        Actor image=actors.get(a[2]);
                        String curve=a.length>6?a[6].toLowerCase(Locale.ROOT):"linear";
                        int ms=Math.min(60000,millis(a,3)),delay=Math.min(60000,millis(a,8));
                        float x=Actor.number(a[4]),y=Actor.number(a[5]);
                        if(op.equals("move")){
                            image.horizontal=new Tween(Tween.value(image.horizontal,image.x,0),delay,ms,curve);
                            image.vertical=new Tween(Tween.value(image.vertical,image.y,0),delay,ms,curve);
                            image.x=curve.equals("add")?image.x+x:x;
                            image.y=curve.equals("add")?image.y+y:y;
                        }else{
                            image.zoom=new Tween(Tween.value(image.zoom,image.scale,0),delay,ms,curve);
                            image.scale=Math.max(.01f,Math.min(8,x/100));
                            image.height=image.height.to(Math.max(.01f,Math.min(8,y/100)),ms,delay,curve);
                        }
                    }
                    break;
            }
            if(command.equals("charaload") && a.length>2){
                String id=a[2].toLowerCase(Locale.ROOT);
                if(id.matches("[0-9]{7,9}[gx]?"))actors.put(tag,new Actor(id));
            }else if(actors.containsKey(tag))actors.get(tag).update(command.replaceFirst("^async",""),a);
            switch(op){
                case "cleanall":
                    Scenery reset=new Scenery();
                    reset.capture=scenery.capture;reset.mix=scenery.mix;
                    reset.cover=scenery.cover;reset.color=scenery.color;
                    scenery=reset;
                    actors.clear();background="";music=ambient=null;effects.clear();
                    effects.add(new Sound("",0));effectLevel=new Scenery.Track(1);break;
                case "bg":background=tag.matches("abg[a-z0-9_]+")?tag:"";break;
                case "bgmplayworkunit":
                    if(a.length<7)break;
                    a=new String[]{"bgmplay",tag,a[4],a[5],a[6]};
                case "bgmplay":
                    music=a.length>2 && a[2].matches("bgm[0-9]+")?new Sound(a,0,4):null;
                    if(music!=null)musicLevel=new Scenery.Track(music.volume);
                    break;
                case "bgvplay":
                    if(a.length>2){ambient=new Sound(a,0,3);ambientLevel=new Scenery.Track(ambient.volume);}
                    break;
                case "bgmfade":case "bgvfade":case "sefade":
                    if(a.length<4)break;
                    int ms=Math.min(60000,millis(a,2)),delay=Math.min(60000,millis(a,6));
                    float gain=opacity(a[3]);
                    if(op.equals("sefade"))effects.add(new Sound(tag,ms,gain,delay));
                    else if(op.equals("bgmfade")){
                        if(music!=null&&matches(tag,music.tag))musicLevel=musicLevel.to(gain,ms,delay,"linear");
                    }else if(ambient!=null&&matches(tag,ambient.tag))ambientLevel=ambientLevel.to(gain,ms,0,"linear");
                    break;
                case "bgmstop":
                    if(music!=null&&matches(tag,music.tag)){
                        music=null;musicFade=Math.min(60000,millis(a,2));
                    }
                    break;
                case "sestop":
                    effects.add(new Sound(tag,Math.min(60000,millis(a,2))));break;
                case "sevolumeadjust":
                    effectLevel=effectLevel.to(opacity(tag),Math.min(60000,millis(a,2)),
                        Math.min(60000,millis(a,4)),"linear");break;
                case "bgvstop":if(ambient!=null&&matches(tag,ambient.tag))ambient=null;break;
                case "seplayingame":
                    if(a.length<6)break;
                    a=new String[]{"seplay",tag,a[3].isEmpty()?a[2]:a[3],a[4],a[5],"",a.length>7?a[7]:"0"};
                case "seplay":
                    if(a.length>2 && a[2].matches("se[0-9]+"))effects.add(new Sound(a,millis(a,6),4));
                    break;
            }
        }
    }

    static final class Pose {
        final Scene scene;
        final List<String> motions;
        final SortedMap<Integer,List<String>> steps=new TreeMap<>();
        final boolean visible;

        Pose(Map<String,String> state,boolean visible,Scene scene){
            this.scene=new Scene(scene);
            motions=new ArrayList<>(state.values());
            this.visible=visible;
        }
    }

    static final class Wait {
        final int ms;
        final boolean skippable;
        final Pose pose;

        Wait(int ms,boolean skippable,Pose pose){
            this.ms=ms;
            this.skippable=skippable;
            this.pose=pose;
        }
    }

    private Dialogue(String[] fields,Pose pose,List<Wait> before,String cue,boolean multi){
        center=fields[0].equalsIgnoreCase("messagetextcenter");
        narration=center||fields[0].equalsIgnoreCase("messagetextunder");
        this.multi=multi;
        speaker=fields[1];
        original=fields[2];
        text=original.replace("\\n","\n").replace("<br>","\n");
        voice=cue;
        this.pose=pose;
        this.before=before;
    }

    static int millis(String[] fields,int index){
        if(index>=fields.length)return 0;
        try{
            float seconds=Float.parseFloat(fields[index]);
            return Float.isFinite(seconds)?Math.max(0,Math.round(seconds*1000)):0;
        }catch(NumberFormatException ignored){return 0;}
    }

    // Consume only the motions due in this interval. Later ones keep their remaining delay.
    private static Pose interval(Map<String,String> state,boolean visible,
            SortedMap<Integer,List<String>> pending,int duration,Scene scene){
        Pose pose=new Pose(state,visible,scene);
        scene.scenery=scene.scenery.after(duration);
        scene.musicLevel=scene.musicLevel.after(duration);
        scene.ambientLevel=scene.ambientLevel.after(duration);
        scene.effectLevel=scene.effectLevel.after(duration);
        for(Actor actor:scene.actors.values())actor.advance(duration);
        SortedMap<Integer,List<String>> later=new TreeMap<>();
        for(Map.Entry<Integer,List<String>> step:pending.entrySet()){
            int ms=step.getKey();
            if(ms>duration){
                later.put(ms-duration,step.getValue());
                continue;
            }
            for(String name:step.getValue())apply(state,name);
            pose.steps.put(ms,new ArrayList<>(state.values()));
        }
        pending.clear();
        pending.putAll(later);
        return pose;
    }

    private static void apply(Map<String,String> state,String motion){
        String name=motion.toLowerCase(Locale.ROOT);
        String group=name.startsWith("scene")?"scene":
            name.replaceFirst("(?:[0-9]+|left|right|top|bottom|reset)$","");
        state.put(group,name);
    }

    private static int blocking(String command,String[] a,Scene scene,SortedMap<Integer,List<String>> pending){
        int ms=scene.scenery.update(command,a);
        switch(command){
            case "move":case "scale":
                return a.length>2&&a[1].equalsIgnoreCase("subimage")?millis(a,3):ms;
            case "asyncwait":
                if(a.length>1&&!a[1].isEmpty()&&!a[1].equalsIgnoreCase("all")){
                    Actor group=scene.actors.get(a[1]);
                    return group==null?0:group.end();
                }
                return Math.max(scene.end(),pending.isEmpty()?0:pending.lastKey());
            case "messagetextwindow":case "window":return a.length>2?millis(a,2):500;
            case "characolor":case "charashow":case "charahide":return millis(a,2);
            case "charashowalpha":case "charascale":case "charareaction":return millis(a,3);
            case "charamove":return a.length>2&&!a[2].equalsIgnoreCase("set")?millis(a,5):0;
            case "subimagefade":case "charamask":return millis(a,4);
            case "jump":case "shake":
                Motion motion=Motion.parse(a,command.equals("jump"));
                return motion==null?0:motion.end;
            case "wait":case "waitorclick":return millis(a,1);
        }
        return ms;
    }

    static List<Dialogue> parse(String script){
        Map<String,String> state=new LinkedHashMap<>();
        List<Dialogue> lines=new ArrayList<>();
        SortedMap<Integer,List<String>> pending=new TreeMap<>();
        List<Wait> before=new ArrayList<>();
        Scene scene=new Scene();
        boolean visible=false,multi=true;
        Map<String,Boolean> voices=new LinkedHashMap<>();
        String[] rows=script.replace("\ufeff","").split("\\r?\\n");
        Map<String,Integer> labels=new HashMap<>();
        for(int i=0;i<rows.length;i++){
            String row=rows[i].trim();
            if(row.startsWith(":"))labels.put(row.substring(1).split(",",2)[0].trim().toLowerCase(Locale.ROOT),i);
        }
        // Unconditional branches only. A repeated instruction would start an infinite cycle.
        BitSet visited=new BitSet();
        for(int i=0;i<rows.length&&!visited.get(i);i++){
            visited.set(i);
            String[] a=rows[i].trim().split(",",-1);
            String command=a[0].trim().toLowerCase(Locale.ROOT);
            if(command.equals("labeljump")&&a.length>1){
                i=labels.getOrDefault(a[1].trim().toLowerCase(Locale.ROOT),i);
                continue;
            }
            scene.update(a);
            boolean skip=command.equals("asyncskipwait"),stop=command.equals("asyncstopwait");
            if(skip||stop){
                boolean all=a.length<2||a[1].isEmpty()||a[1].equalsIgnoreCase("all");
                for(Map.Entry<String,Actor> entry:scene.actors.entrySet()){
                    if(!all&&!entry.getKey().equals(a[1]))continue;
                    if(stop)entry.getValue().stop();
                    else entry.getValue().advance(Integer.MAX_VALUE);
                }
                if(all){
                    scene.scenery=stop?scene.scenery.freeze():scene.scenery.after(Integer.MAX_VALUE);
                    if(!stop)for(List<String> steps:pending.values())for(String name:steps)apply(state,name);
                    pending.clear();
                }
                continue;
            }
            int block=Math.min(60000,blocking(command,a,scene,pending));
            if(block>0){
                Pose pose=interval(state,visible,pending,block,scene);
                before.add(new Wait(block,!command.equals("wait"),pose));
            }
            switch(command){
                case "l2dlipsyncmode":multi=a.length<2||a[1].toLowerCase(Locale.ROOT).matches("multi|on|true|1");break;
                case "voice":
                    if(a.length>1)voices.put(a[1],a.length<3||!a[2].toLowerCase(Locale.ROOT).matches("off|false|0"));
                    break;
                case "voicestop":voices.clear();break;
                case "l2dshow":
                    visible=true;
                    pending.clear();
                    state.clear();
                    state.put("scene","scene01_loop");
                    break;
                case "cleanall":voices.clear();multi=true;
                case "asyncl2dhide":case "l2dhide":pending.clear();visible=false;break;
                case "l2dmotion":case "asyncl2dmotion":
                    if(a.length<2)break;
                    int delay=a[0].equalsIgnoreCase("asyncl2dmotion")?millis(a,4):0;
                    if(delay>0)pending.computeIfAbsent(delay,k->new ArrayList<>()).add(a[1]);
                    else apply(state,a[1]);
                    break;
                case "l2dmessage":visible=true;
                case "messagetextcenter":case "messagetextunder":case "message":
                    if(a.length<3)break;
                    String cue=a.length>4?a[4]:"";
                    if(!cue.isEmpty()){
                        if(Boolean.FALSE.equals(voices.remove(cue)))cue="";
                    }else while(!voices.isEmpty()){
                        String first=voices.keySet().iterator().next();
                        if(voices.remove(first)){cue=first;break;}
                    }
                    lines.add(new Dialogue(a,interval(state,visible,pending,Integer.MAX_VALUE,scene),before,cue,multi));
                    before=new ArrayList<>();
                    break;
            }
        }
        if(!lines.isEmpty())lines.get(lines.size()-1).ending.addAll(before);
        return lines;
    }
}
