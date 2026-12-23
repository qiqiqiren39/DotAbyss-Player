package org.dotabyss.player;

import java.util.*;

final class Dialogue {
    final String speaker,text,voice;
    final List<String> motions;
    final SortedMap<Integer,List<String>> steps=new TreeMap<>();
    final boolean visible;

    private Dialogue(String[] fields, Map<String,String> state, boolean visible){
        speaker=fields[1];
        text=fields[2].replace("\\n","\n").replace("<br>","\n");
        voice=fields.length>4?fields[4]:"";
        motions=new ArrayList<>(state.values());
        this.visible=visible;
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
                    int delay=0;
                    if(a[0].equalsIgnoreCase("asyncl2dmotion") && a.length>4){
                        try{delay=Math.round(Float.parseFloat(a[4])*1000);}
                        catch(NumberFormatException ignored){}
                    }
                    if(delay>0)pending.computeIfAbsent(delay,k->new ArrayList<>()).add(a[1]);
                    else apply(state,a[1]);
                    break;
                case "l2dmessage":visible=true;
                case "message":
                    if(a.length<3)break;
                    Dialogue line=new Dialogue(a,state,visible);
                    // Store complete poses so seeking never depends on the previous frame.
                    for(Map.Entry<Integer,List<String>> step:pending.entrySet()){
                        for(String name:step.getValue())apply(state,name);
                        line.steps.put(step.getKey(),new ArrayList<>(state.values()));
                    }
                    pending.clear();
                    lines.add(line);
                    break;
            }
        }
        return lines;
    }
}
