package org.dotabyss.player;

import java.util.List;

public final class DialogueCheck {
    public static void main(String[] args) {
        List<Dialogue> lines=Dialogue.parse("\ufeff// sample\r\nL2DShow,model\r\n"
            +"message,,Start\\nHere,,\nAsyncL2DMotion,EyeOpen03,on,STOP,2\n"
            +"l2dmessage,Name,Second,,vc_1_2_3\nl2dmotion,Scene02\n"
            +"l2dmotion,EyeOpen01\nmessage,,Third\ncleanall,ALL\nmessage,,End");
        if(lines.size()!=4 || !lines.get(0).text.equals("Start\nHere") ||
            !lines.get(1).voice.equals("vc_1_2_3") || lines.get(3).pose.visible)
            throw new AssertionError("Dialogue parsing");
        if(!lines.get(1).pose.motions.equals(List.of("scene01_loop")) ||
            !lines.get(1).pose.steps.get(2000).equals(List.of("scene01_loop","eyeopen03")) ||
            !lines.get(2).pose.motions.equals(List.of("scene02","eyeopen01")))
            throw new AssertionError("Seeking must restore the earlier motion state");
        lines=Dialogue.parse("bg,abg12\nbgmplay,m,bgm12\ncharaload,a,100301000G\n"
            +"charashowalpha,a,1,0\nasyncseplay,s,se12,0,1,CONT,1\nmessage,,One\n"
            +"asynccharaface,a,FaceFun\ncharamove,a,Set,X,400,0\nmessage,,Two\n"
            +"charahide,a,0\nmessage,,Three\ncleanall\nmessage,,End");
        Dialogue.Scene first=lines.get(0).pose.scene,second=lines.get(1).pose.scene;
        if(!first.actors.get("a").face.equals("normal") || first.actors.get("a").x!=0 ||
            !second.actors.get("a").face.equals("fun") || second.actors.get("a").x!=400 ||
            second.actors.get("a").alpha!=1 || lines.get(2).pose.scene.actors.get("a").alpha!=0 ||
            !lines.get(3).pose.scene.actors.isEmpty())throw new AssertionError("Portrait snapshots");
        if(first.effects.get(0).delay!=1000 || !second.effects.isEmpty() ||
            !second.background.equals("abg12") || !second.music.cue.equals("bgm12"))
            throw new AssertionError("Persistent layers and transient cues");
        lines=Dialogue.parse("charaload,a,300301000\nmessage,,One\ncharapose,a,1\n"
            +"asynccharashow,a,0.5,CONT,0\ncharamove,a,Set,X,-100,0\n"
            +"asynccharamove,a,EaseOut,X,100,1,CONT,0\nwait,0.5\nmessage,,Two\n"
            +"charapose,a,2\nasynccharareaction,a,Nod,1,STOP,0.2\nmessage,,Three");
        Dialogue.Actor entry=lines.get(1).before.get(0).pose.scene.actors.get("a");
        Dialogue.Actor halfway=lines.get(1).pose.scene.actors.get("a");
        Dialogue.Actor last=lines.get(2).pose.scene.actors.get("a");
        if(Dialogue.Tween.value(entry.fade,entry.alpha,250)!=.5f || halfway.fade!=null ||
            Dialogue.Tween.value(halfway.horizontal,halfway.x,0)!=-25 ||
            Dialogue.Tween.value(halfway.horizontal,halfway.x,500)!=0 ||
            last.horizontal!=null || last.end()!=1200 || !halfway.pose.equals("pose01") ||
            !last.pose.equals("pose02"))throw new AssertionError("Movement through waits and pose changes");
        lines=Dialogue.parse("charaload,a,300301000\nmessage,,One\n"
            +"asynccharaemo,a,Heart,CONT,0.2\nwait,0.5\nmessage,,Two\nmessage,,Three\n"
            +"charaemo,a,Unknown\nmessage,,Four");
        Dialogue.Tween cue=lines.get(1).before.get(0).pose.scene.actors.get("a").emotion;
        Dialogue.Actor resumed=lines.get(1).pose.scene.actors.get("a");
        if(!cue.kind.equals("heart") || cue.start!=200 || cue.end()!=1800 ||
            resumed.emotion.start!=-300 || resumed.end()!=1300 ||
            lines.get(2).pose.scene.actors.get("a").emotion!=null ||
            lines.get(3).pose.scene.actors.get("a").emotion!=null)
            throw new AssertionError("Delayed emotion should cross waits and expire after dialogue");
        lines=Dialogue.parse("charaload,a,300301000\ncharaload,b,104201000G\nmessage,,One\n"
            +"asyncjump,CHARA,b,-30,0.4,2,off,0.1,CONT\n"
            +"asyncshake,CHARA,a,20,10,0.3,2,on,off,0,off,CONT,0\n"
            +"asynccharaemo,a,Shy,CONT,0\nwait,0.3\nemodelete,a,0,0\nmessage,,Two\nmessage,,Three");
        Dialogue.Scene start=lines.get(1).before.get(0).pose.scene;
        Dialogue.Scene mid=lines.get(1).pose.scene;
        Dialogue.Motion shake=start.actors.get("a").shake,jump=mid.actors.get("b").jump;
        if(start.actors.get("a").jump!=null || start.actors.get("b").shake!=null ||
            start.actors.get("b").jump.jumpOffset(50)!=0 || mid.actors.get("a").emotion!=null ||
            shake.shakeFactor(100)!=1 || shake.shakeFactor(200)!=-1 ||
            mid.actors.get("a").end()!=300 || mid.actors.get("b").end()!=600 ||
            jump.jumpOffset(0)!=-30 || jump.jumpOffset(400)!=-30 ||
            jump.jumpOffset(Long.MAX_VALUE)!=0 || lines.get(2).pose.scene.actors.get("b").jump!=null)
            throw new AssertionError("Targeted motion through waits and instant seeking");
    }
}
