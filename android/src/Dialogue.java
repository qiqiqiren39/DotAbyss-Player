package org.dotabyss.player;

import java.util.*;

final class Dialogue {
    final String speaker,text,voice;
    final List<String> motions;
    final boolean visible;

    private Dialogue(String[] fields, Map<String,String> state, boolean visible){
        speaker=fields[1];
        text=fields[2].replace("\\n","\n").replace("<br>","\n");
        voice=fields.length>4?fields[4]:"";
        motions=new ArrayList<>(state.values());
        this.visible=visible;
    }

    static List<Dialogue> parse(String script){
        Map<String,String> state=new LinkedHashMap<>();
        List<Dialogue> lines=new ArrayList<>();
        boolean visible=false;
        for(String row:script.replace("\ufeff","").split("\\r?\\n")){
            String[] a=row.trim().split(",",-1);
            switch(a[0].toLowerCase(Locale.ROOT)){
                case "l2dshow":
                    visible=true;
                    state.clear();
                    state.put("scene","scene01_loop");
                    break;
                case "cleanall":case "l2dhide":visible=false;break;
                case "l2dmotion":case "asyncl2dmotion":
                    if(a.length<2)break;
                    String name=a[1].toLowerCase(Locale.ROOT);
                    String group=name.startsWith("scene")?"scene":
                        name.replaceFirst("(?:[0-9]+|left|right|top|bottom|reset)$","");
                    state.put(group,name);
                    break;
                case "l2dmessage":visible=true;
                case "message":
                    if(a.length>=3)lines.add(new Dialogue(a,state,visible));
                    break;
            }
        }
        return lines;
    }
}
