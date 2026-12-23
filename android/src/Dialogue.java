package org.dotabyss.player;

import java.util.*;

final class Dialogue {
    final String speaker,text,voice;
    final List<Wait> before;
    final Pose pose;

    static final class Sound {
        final String tag,cue;
        final int delay;
        final float volume;
        Sound(String[] a,int delay,int level){
            tag=a[1];cue=a[2];this.delay=delay;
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
        private Motion(float x,float y,int start,int period,int end){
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
        boolean closed;
        String pose="";
        Tween horizontal,vertical,zoom,fade,reaction,emotion;
        Motion jump,shake;
        int end(){
            int end=Math.max(jump==null?0:jump.end,shake==null?0:shake.end);
            for(Tween tween:new Tween[]{horizontal,vertical,zoom,fade,reaction,emotion})
                if(tween!=null)end=Math.max(end,tween.end());
            return end;
        }
        void advance(int ms){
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
            id=a.id;face=a.face;closed=a.closed;
            horizontal=a.horizontal;vertical=a.vertical;zoom=a.zoom;fade=a.fade;
            jump=a.jump;shake=a.shake;
            reaction=a.reaction;emotion=a.emotion;pose=a.pose;
            x=a.x;y=a.y;alpha=a.alpha;scale=a.scale;
        }
        void update(String cmd,String[] a){
            String arg=a.length>2?a[2].toLowerCase(Locale.ROOT):"";
            switch(cmd){
                case "emodelete":emotion=null;break;
                case "charaemo":
                    int length=emotionDuration(arg);
                    emotion=length==0?null:new Tween(0,Math.min(60000,millis(a,4)),length,arg);
                    break;
                case "charapose":
                    pose=arg.equals("1")?"pose01":arg.equals("2")?"pose02":"";
                    break;
                case "charareaction":reaction=Tween.make(0,a,3,arg);break;
                case "charashow":case "charahide":
                    fade=Tween.make(alpha,a,2,"linear");
                    alpha=cmd.equals("charashow")?1:0;
                    break;
                case "charashowalpha":
                    fade=Tween.make(alpha,a,3,"linear");
                    alpha=Math.max(0,Math.min(1,number(arg)));break;
                case "charascale":
                    zoom=Tween.make(scale,a,3,"linear");
                    scale=Math.max(.05f,Math.min(5,number(arg)));break;
                case "charaface":
                    if(arg.equals("eyeclose"))closed=true;
                    else if(arg.equals("eyeopen"))closed=false;
                    else face=arg.startsWith("face")?arg.substring(4):arg;
                    break;
                case "charamove":
                    if(a.length<5)break;
                    float v=number(a[4]);
                    boolean relative=!arg.equals("set")&&!arg.endsWith("target");
                    switch(a[3].toLowerCase(Locale.ROOT)){
                        case "y":case "charaheight":
                            vertical=arg.equals("set")?null:Tween.make(y,a,5,arg);
                            y=(relative?y:0)+v;return;
                        case "leftd":v-=200;break;
                        case "rightd":v+=200;break;
                        case "leftt":v-=300;break;
                        case "rightt":v+=300;break;
                    }
                    horizontal=arg.equals("set")?null:Tween.make(x,a,5,arg);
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
        String background="";
        Sound music,ambient;
        final List<Sound> effects=new ArrayList<>();
        Scenery scenery=new Scenery();
        Scene(){}
        Scene(Scene source){
            scenery=source.scenery;
            source.actors.forEach((tag,actor)->actors.put(tag,new Actor(actor)));
            background=source.background;
            music=source.music;
            ambient=source.ambient;
            effects.addAll(source.effects);
            source.effects.clear();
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
            if(command.equals("charaload") && a.length>2){
                String id=a[2].toLowerCase(Locale.ROOT);
                if(id.matches("[0-9]{7,9}[gx]?"))actors.put(tag,new Actor(id));
            }else if(actors.containsKey(tag))actors.get(tag).update(command.replaceFirst("^async",""),a);
            switch(command){
                case "cleanall":
                    Scenery reset=new Scenery();
                    reset.capture=scenery.capture;reset.mix=scenery.mix;
                    reset.cover=scenery.cover;reset.color=scenery.color;
                    scenery=reset;
                    actors.clear();background="";music=ambient=null;effects.clear();break;
                case "bg":background=tag.matches("abg[a-z0-9_]+")?tag:"";break;
                case "bgmplay":
                    music=a.length>2 && a[2].matches("bgm[0-9]+")?new Sound(a,0,4):null;
                    break;
                case "bgvplay":
                    if(a.length>2)ambient=new Sound(a,0,3);
                    break;
                case "bgmstop":if(music!=null&&(tag.isEmpty()||tag.equals(music.tag)))music=null;break;
                case "bgvstop":if(ambient!=null&&(tag.isEmpty()||tag.equals(ambient.tag)))ambient=null;break;
                case "seplay":case "asyncseplay":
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

    private Dialogue(String[] fields,Pose pose,List<Wait> before){
        speaker=fields[1];
        text=fields[2].replace("\\n","\n").replace("<br>","\n");
        voice=fields.length>4?fields[4]:"";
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

    static List<Dialogue> parse(String script){
        Map<String,String> state=new LinkedHashMap<>();
        List<Dialogue> lines=new ArrayList<>();
        SortedMap<Integer,List<String>> pending=new TreeMap<>();
        List<Wait> before=new ArrayList<>();
        Scene scene=new Scene();
        boolean visible=false;
        for(String row:script.replace("\ufeff","").split("\\r?\\n")){
            String[] a=row.trim().split(",",-1);
            scene.update(a);
            String command=a[0].toLowerCase(Locale.ROOT);
            int block=scene.scenery.update(command,a);
            if(block>0){
                Pose pose=interval(state,visible,pending,block,scene);
                if(!lines.isEmpty())before.add(new Wait(block,true,pose));
            }
            switch(command){
                case "l2dshow":
                    visible=true;
                    pending.clear();
                    state.clear();
                    state.put("scene","scene01_loop");
                    break;
                case "cleanall":case "l2dhide":pending.clear();visible=false;break;
                case "l2dmotion":case "asyncl2dmotion":
                    if(a.length<2)break;
                    int delay=a[0].equalsIgnoreCase("asyncl2dmotion")?millis(a,4):0;
                    if(delay>0)pending.computeIfAbsent(delay,k->new ArrayList<>()).add(a[1]);
                    else apply(state,a[1]);
                    break;
                case "wait":case "waitorclick":
                    int ms=millis(a,1);
                    if(ms>0){
                        Pose pose=interval(state,visible,pending,ms,scene);
                        if(!lines.isEmpty())before.add(new Wait(ms,a[0].equalsIgnoreCase("waitorclick"),pose));
                    }
                    break;
                case "l2dmessage":visible=true;
                case "message":
                    if(a.length<3)break;
                    lines.add(new Dialogue(a,interval(state,visible,pending,Integer.MAX_VALUE,scene),before));
                    before=new ArrayList<>();
                    break;
            }
        }
        return lines;
    }
}
