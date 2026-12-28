package org.dotabyss.player;

import java.util.regex.*;

final class ReleaseVersion {
    private static final Pattern STABLE=Pattern.compile("(?i)(?:android[-_/])?v?([0-9]{1,6}[.][0-9]{1,6}[.][0-9]{1,6})(?:-android)?");
    static String parse(String tag){
        Matcher m=STABLE.matcher(tag);
        return m.matches()?m.group(1):"";
    }
    static boolean newer(String candidate,String installed){
        if(candidate.isEmpty())return false;
        String[] a=candidate.split("[.]"),b=installed.split("[.]");
        for(int i=0;i<3;i++){
            int diff=Integer.parseInt(a[i])-Integer.parseInt(b[i]);
            if(diff!=0)return diff>0;
        }
        return false;
    }
}
