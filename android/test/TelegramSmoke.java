package app.fnsquared.voice;

/** No device or Telegram chat required. All offsets are UTF-16. */
public final class TelegramSmoke {
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        check(TelegramText.supported("org.telegram.messenger"));
        check(TelegramText.supported("org.telegram.messenger.web"));
        check(!TelegramText.supported(null)&&!TelegramText.supported("org.telegram.messenger.fake"));
        String left="До 🐿️ ",right=" после";
        TelegramText t=new TelegramText(left.length(),left,right);
        String doc=left+right,previous="";
        int count=0;
        for(String text:new String[]{"Я","Я иду","Я иду в лес","Я иду в лесу","Я иду в лес 🐿","Я иду в лес 🐻","Я иду в лес 🐻.","Я иду в лес 🐻.","Я иду","Длинная фраза, которая не помещается в короткое окно проверки уже набранного текста.","Другая фраза."}){
            String suffix=t.replacement(text);int start=t.changeStart(),end=t.cursor();
            check(start>=left.length()&&end==doc.length()-right.length());
            if(text.startsWith(previous))check(start==end);
            if(start<end)check(!Character.isLowSurrogate(doc.charAt(start)));
            int offset=Math.max(0,end-t.beforeNeeded()),cursor=end-offset;
            String snapshot=doc.substring(offset);
            check(t.matches(offset,cursor,cursor,snapshot));
            check(!t.matches(offset+1,cursor,cursor,snapshot));
            check(!t.matches(-1,cursor,cursor,snapshot));
            check(!t.matches(offset,cursor,cursor+1,snapshot));
            check(!t.matches(offset,cursor,cursor,snapshot+"!"));
            check(!t.matches(offset,cursor,cursor,snapshot.substring(0,cursor-1)+"!"+right));
            doc=doc.substring(0,start)+suffix+doc.substring(end);t.accepted(text);
            check(doc.equals(left+text+right));previous=text;count++;
        }
        System.out.println("PASS: "+count+" partials, growth, emoji, revision, duplicate final, long correction, changed selection and text");
    }
}
