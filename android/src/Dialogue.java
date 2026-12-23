package org.dotabyss.player;

import java.util.*;

final class Dialogue {
    final String speaker,text,voice;
    final List<Wait> before;
    final Pose pose;

    static final class Pose {
        final List<String> motions;
        final SortedMap<Integer,List<String>> steps=new TreeMap<>();
        final boolean visible;

        Pose(Map<String,String> state,boolean visible){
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

    private static int millis(String[] fields,int index){
        if(index>=fields.length)return 0;
        try{
            float seconds=Float.parseFloat(fields[index]);
            return Float.isFinite(seconds)?Math.max(0,Math.round(seconds*1000)):0;
        }catch(NumberFormatException ignored){return 0;}
    }

    // Consume only the motions due in this interval. Later ones keep their remaining delay.
    private static Pose interval(Map<String,String> state,boolean visible,
            SortedMap<Integer,List<String>> pending,int duration){
        Pose pose=new Pose(state,visible);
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
        boolean visible=false;
        for(String row:script.replace("\ufeff","").split("\\r?\\n")){
            String[] a=row.trim().split(",",-1);
            switch(a[0].toLowerCase(Locale.ROOT)){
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
                        Pose pose=interval(state,visible,pending,ms);
                        if(!lines.isEmpty())before.add(new Wait(ms,a[0].equalsIgnoreCase("waitorclick"),pose));
                    }
                    break;
                case "l2dmessage":visible=true;
                case "message":
                    if(a.length<3)break;
                    lines.add(new Dialogue(a,interval(state,visible,pending,Integer.MAX_VALUE),before));
                    before=new ArrayList<>();
                    break;
            }
        }
        return lines;
    }
}
