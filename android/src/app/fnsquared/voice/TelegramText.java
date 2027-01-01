package app.fnsquared.voice;

/** A verified, committed Telegram draft. Positions are UTF-16, as in InputConnection. */
final class TelegramText {
    static boolean supported(String pkg){
        return "org.telegram.messenger".equals(pkg)||"org.telegram.messenger.web".equals(pkg)||"org.thunderdog.challegram".equals(pkg);
    }
    private final int anchor;
    private final String left,right;
    private String written="";
    private int common;
    TelegramText(int anchor,String left,String right){this.anchor=anchor;this.left=left;this.right=right;}
    int cursor(){return anchor+written.length();}
    int changeStart(){return anchor+common;}
    int beforeNeeded(){return Math.max(48,written.length()-common);}
    String replacement(String next){
        common=0;
        int limit=Math.min(written.length(),next.length());
        while(common<limit && written.charAt(common)==next.charAt(common))common++;
        if(common>0 && Character.isHighSurrogate(written.charAt(common-1)))common--;
        return next.substring(common);
    }
    boolean matches(int offset,int start,int end,CharSequence value){
        if(offset<0 || start<0 || start!=end || start>value.length() || (long)offset+start!=cursor())return false;
        String expected=left+written;
        int n=Math.min(beforeNeeded(),expected.length());
        return start>=n && expected.substring(expected.length()-n).contentEquals(value.subSequence(start-n,start))
            && right.contentEquals(value.subSequence(start,value.length()));
    }
    void accepted(String next){written=next;common=next.length();}
}
