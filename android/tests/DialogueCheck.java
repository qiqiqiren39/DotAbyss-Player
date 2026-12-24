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
        checkScenery();
        checkParallel();
        lines=Dialogue.parse("voice,vc_1_2_3,off\nvoice,vc_1_2_4,on\nmessagetextcenter,,Title\n"
            +"l2dlipsyncmode,off\ncharaload,a,100301000G\nasynccharacolor,a,1,0,255,255,255,CONT,0\n"
            +"wait,0.5\nmessagetextunder,,Narration\nvoice,vc_1_2_5,on\nvoicestop\nmessage,,Next");
        if(lines.size()!=3||!lines.get(0).center||!lines.get(0).voice.equals("vc_1_2_4")
                ||lines.get(1).multi||!lines.get(1).narration||!lines.get(2).voice.isEmpty()
                ||lines.get(1).pose.scene.actors.get("a").tint(0)!=0x80ffff
                ||lines.get(2).pose.scene.actors.get("a").tint(0)!=0x00ffff)
            throw new AssertionError("Narration, pending voices and color across waits");
        checkTimeline();
        lines=Dialogue.parse("subimage,abg1,a,1\nsubimage,abg2,b,1\nasyncmove,SUBIMAGE,a,0.5,0,400,LinearTarget,CONT,0\n"
            +"asyncmove,SUBIMAGE,b,1,0,-600,LinearTarget,CONT,0\nasyncbgmplayworkunit,m,w,file,bgm12,0,0.8\n"
            +"bgmfade,m,1,0.2\nasyncwait,a\nmessage,,First\nmessage,,Next");
        Dialogue.Scene half=lines.get(0).pose.scene;
        Dialogue.Actor secondLayer=half.actors.get("b");
        if(lines.get(0).before.get(0).ms!=500||half.actors.get("a").vertical!=null||
            Dialogue.Tween.value(secondLayer.vertical,secondLayer.y,0)!=-300||
            Math.abs(half.musicLevel.at(0)-.5f)>.001f||lines.get(1).pose.scene.musicLevel.at(0)!=.2f)
            throw new AssertionError("Tagged waits must preserve other layers and audio fades");
    }

    private static void checkTimeline(){
        List<Dialogue> lines=Dialogue.parse("title,Intro\nwait,1\nwindow,on,0.15\nmessage,,First\n"
            +"labeljump,keep\ncleanall\nmessage,,Skipped\n:Keep\ncharaload,a,100301000\n"
            +"asynccharaface,a,FaceSad,STOP,2\nasynccharaface,a,EyeClose,STOP,1\n"
            +"asynccharaface,a,EyeOpen,STOP,3\nwait,1.5\nasyncwait\n"
            +"subimage,UI/BG/Novel/abg12,layer,0,CHARA,2,FRONT\n"
            +"scale,SUBIMAGE,layer,0,150,150,LinearTarget\n"
            +"subimagefade,layer,0,0.5,1\npriority,a,CHARA,3,FRONT\nmessage,,Last\n"
            +"window,off,0.1\nfade,out,Black,1\nlabeljump,keep");
        Dialogue last=lines.get(1);
        if(lines.size()!=2||!lines.get(0).before.get(0).pose.scene.title.equals("Intro")||
            last.ending.size()!=2||last.ending.get(0).pose.scene.window||last.before.size()!=3)
            throw new AssertionError("Intro, branch, ending and cycle guard");
        Dialogue.Actor actor=last.before.get(1).pose.scene.actors.get("a");
        if(last.before.get(1).ms!=1500||!actor.closed||!actor.at(500).face.equals("sad")||
            actor.at(1500).closed||!actor.face.equals("normal")||last.pose.scene.actors.get("a").priority!=3)
            throw new AssertionError("Delayed expressions must not mutate earlier poses");
        Dialogue.Actor overlay=last.before.get(2).pose.scene.actors.get("layer");
        if(overlay.scale!=1.5f||overlay.priority!=2||Dialogue.Tween.value(overlay.fade,overlay.alpha,500)!=.25f)
            throw new AssertionError("Overlay scaling, order and opacity");
    }

    private static void checkParallel(){
        Dialogue line=Dialogue.parse("charaload,a,100301000G\ncharaload,b,100301000G\n"
            +"asynccharamask,a,100,200,1,CONT,0.2\nasynccharascale,b,3,2,CONT,0\n"
            +"asynctransitioncrossfade,Tra02,1,CONT,0\nwait,0.7\nasyncstopwait,a\n"
            +"asyncwait,missing\nasyncwait,a\nasynccharascale,b,1,1,CONT,0\n"
            +"asyncskipwait,b\nmessage,,Next").get(0);
        Dialogue.Actor a=line.pose.scene.actors.get("a"),b=line.pose.scene.actors.get("b");
        Scenery state=line.pose.scene.scenery;
        if(line.before.size()!=1 || a.left.target!=50 || a.right.target!=100 ||
            b.scale!=1 || b.end()!=0 || state.mix.end()!=300 || !state.mixRule.equals("tra02"))
            throw new AssertionError("Stopping a delayed mask must preserve unrelated transition time");
        Dialogue second=Dialogue.parse("charaload,a,100301000G\nasynccharascale,a,3,2,CONT,0\n"
            +"wait,1\nasynccharascale,a,1,1,CONT,0\nmessage,,Next").get(0);
        if(second.pose.scene.actors.get("a").zoom.from!=2)
            throw new AssertionError("Interrupted scale must start at the displayed value");
    }

    private static void checkScenery(){
        List<Dialogue> lines=Dialogue.parse("bg,abg1\nmessage,,First\n"
            +"asynccrossfadeready,STOP\nwaitorclick,0.2\nbg,abg2\nscale,BACK,,0,1.3,1.3,Set\n"
            +"asyncmove,BACK,,0,-300,20,Set,CONT\nblur,on ,BACK,0\n"
            +"asynccrossfade,0.5,0,0,1,1,STOP\nwait,0.25\nmessage,,Second\n"
            +"transitionfade,Tra02,out,White,0.2\nbg,abg3\ntransitionfade,Tra01,in,White,0.4\n"
            +"asynccameramove,EaseInTarget,Y,400,1,CONT,0.1\n"
            +"asynccamerazoom,2,1,LinearTarget,CONT,0.1\nwait,0.6\nmessage,,Third\n"
            +"cleanall\nmessage,,Last");
        Dialogue second=lines.get(1),third=lines.get(2);
        Scenery old=second.before.get(0).pose.scene.scenery,now=second.pose.scene.scenery;
        if(old.x.target!=0 || old.sx.target!=1 || old.mix.target!=0 ||
            now.capture!=old.capture || now.mix.at(0)!=.5f || now.mix.at(Long.MAX_VALUE)!=1 ||
            now.x.target!=300 || now.y.target!=-20 || now.sx.target!=1.3f || now.blur.target!=1)
            throw new AssertionError("Background and snapshot across a partial dissolve");
        Scenery out=third.before.get(0).pose.scene.scenery,in=third.before.get(1).pose.scene.scenery;
        if(!out.coverRule.equals("tra02") || !in.coverRule.equals("tra01") || out.color!=0xffffffff || out.cover.at(100)!=.5f || in.cover.at(100)!=.75f ||
            !third.before.get(0).pose.scene.background.equals("abg2") ||
            !third.before.get(1).pose.scene.background.equals("abg3"))
            throw new AssertionError("Synchronous fades must bracket the scene change");
        Scenery camera=third.pose.scene.scenery,last=lines.get(3).pose.scene.scenery;
        if(camera.cameraY.at(0)!=100 || camera.zoom.at(0)!=1.5f ||
            camera.cameraY.at(Long.MAX_VALUE)!=400 || camera.end()!=500 ||
            last.zoom.target!=1 || last.blur.target!=0 || last.x.target!=0)
            throw new AssertionError("Camera timing, seeking and reset");
    }
}
