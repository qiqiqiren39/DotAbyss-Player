package org.dotabyss.player;

import java.util.List;

public final class DialogueCheck {
    public static void main(String[] args) {
        List<Dialogue> lines=Dialogue.parse("\ufeff// sample\r\nL2DShow,model\r\n"
            +"message,,Start\\nHere,,\nAsyncL2DMotion,EyeOpen03,on,STOP,2\n"
            +"l2dmessage,Name,Second,,vc_1_2_3\nl2dmotion,Scene02\n"
            +"l2dmotion,EyeOpen01\nmessage,,Third\ncleanall,ALL\nmessage,,End");
        if(lines.size()!=4 || !lines.get(0).text.equals("Start\nHere") ||
            !lines.get(1).voice.equals("vc_1_2_3") || lines.get(3).visible)
            throw new AssertionError("Dialogue parsing");
        if(!lines.get(1).motions.equals(List.of("scene01_loop","eyeopen03")) ||
            !lines.get(2).motions.equals(List.of("scene02","eyeopen01")))
            throw new AssertionError("Seeking must restore the earlier motion state");
    }
}
