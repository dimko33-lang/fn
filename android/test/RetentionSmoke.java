package app.fnsquared.voice;
import static app.fnsquared.voice.Retention.*;

public final class RetentionSmoke {
    public static void main(String[] args){
        long hide=15000L;
        for(int mode:VALUES){
            assert VALUES[index(mode)]==mode;
            assert remaining(mode,true,-1,86400000L)==-1;
        }
        assert remaining(AUTO,true,hide,86400000L)==-1;
        assert remaining(AUTO,false,hide,hide)==0;
        for(int mode:new int[]{15,60}){
            long due=hide+mode*60000L;
            assert remaining(mode,true,hide,hide)==mode*60000L;
            assert remaining(mode,false,hide,due-1)==1;
            assert remaining(mode,false,hide,due)==0;
            assert remaining(mode,true,hide,due+86400000L)==0;
            assert remaining(mode,true,-1,due+86400000L)==-1;
        }
        assert remaining(ALWAYS,false,hide,Long.MAX_VALUE)==-1;
        assert index(42)==0;
        System.out.println("PASS: auto, 15/60 min deadlines, visible keyboard, long sleep, always");
    }
}
