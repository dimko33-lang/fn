package app.fnsquared.voice;

/** All times are elapsed milliseconds, including time asleep. */
final class Retention {
    static final String KEY="modelRetention";
    static final int AUTO=0, ALWAYS=-1;
    static final int[] VALUES={AUTO,15,60,ALWAYS};
    static final String[] LABELS={"Автоматически","15 минут","1 час","Постоянно"};
    static int index(int value){
        for(int i=0;i<VALUES.length;i++)if(VALUES[i]==value)return i;
        return 0;
    }
    // -1: keep; 0: release; positive: recheck after this interval.
    static long remaining(int mode,boolean attached,long idleSince,long now){
        if(idleSince<0 || mode==ALWAYS)return -1;
        if(mode!=15 && mode!=60)return attached?-1:0;
        return Math.max(0,mode*60000L-(now-idleSince));
    }
}
