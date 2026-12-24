package org.dotabyss.player;

import java.io.*;
import java.util.*;

/** Input is a single unmodified Android emotion bundle, never written to disk. */
public final class EmotionCheck {
    public static void main(String[] args)throws IOException{
        byte[] bytes=System.in.readNBytes(UnityBundle.LIMIT+1);
        if(bytes.length>UnityBundle.LIMIT)throw new IOException("Bundle too large");
        Portrait effect=new Portrait(bytes,true);
        Set<Portrait.Layout> nodes=new LinkedHashSet<>();
        for(Portrait.Part part:effect.parts)nodes.addAll(part.path);
        int changes=0,animated=0;
        for(Portrait.Layout node:nodes){
            EmotionClip.Channels clip=node.animation;
            if(clip==null)continue;
            animated++;
            float[] last=null;
            for(int i=0;i<=150;i++){
                float t=i/60f;
                float[] sample={clip.x(t,node.x),clip.y(t,node.y),clip.sx(t,node.sx),
                    clip.sy(t,node.sy),clip.angle(t,node.angle),clip.opacity(t)};
                for(float v:sample)if(!Float.isFinite(v))throw new AssertionError("Nonfinite frame");
                if(last!=null&&!Arrays.equals(sample,last))changes++;
                last=sample;
            }
        }
        if(changes==0)throw new AssertionError("Static fallback or missing transform bindings");
        System.out.println("Animated nodes: "+animated+", frame changes: "+changes);
    }
}
