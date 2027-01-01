package app.fnsquared.voice;
import android.inputmethodservice.InputMethodService;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import android.media.*;
import android.os.*;
import android.text.InputType;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.*;
import java.io.*;
import java.util.concurrent.*;
import static android.Manifest.permission.RECORD_AUDIO;

public final class VoiceKeyboard extends InputMethodService {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler ui=new Handler(Looper.getMainLooper());
    // Native models are owned exclusively by the serial worker.
    private Recognizer engine;
    private boolean prepared;
    private boolean warming,warmAttempted;
    private static final int SURFACE=0xff29292e;
    private Button gigaKey,tinyKey;
    private boolean giga,switching,destroyed;
    private String primary="Giga";
    private void syncSelection(){
        if(switching)return;
        String name=Models.variant(this);
        boolean useGiga=getSharedPreferences("mode",0).getBoolean("giga",false);
        if(!primary.equals(name) || useGiga!=giga){
            primary=name;giga=useGiga;warmAttempted=false;
        }
    }
    @Override public void onCreate(){
        super.onCreate();syncSelection();
        getSharedPreferences("mode",0).registerOnSharedPreferenceChangeListener(gainListener);
    }
    private void style(Button key,boolean active,String label){
        GradientDrawable cap=new GradientDrawable();cap.setCornerRadius(dp(18));
        cap.setColor(active?0xffb5caff:0xff414148);
        key.setBackground(new InsetDrawable(new RippleDrawable(ColorStateList.valueOf(0x33ffffff),cap,null),dp(2),dp(8),dp(2),dp(8)));
        key.setTextColor(active?0xff102245:0xffdedee6);key.setSelected(active);
        key.setText(active && (switching || warming)?"…":label);
        key.setEnabled(!switching && !warming && run==null);
    }
    private ImageButton chatKey,updatesKey,gainKey,settingsKey;
    private volatile boolean boosted;
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener gainListener=
        (prefs,key)->{if(MicInput.KEY.equals(key))refreshGain();};
    private void refreshGain(){
        boosted=getSharedPreferences("mode",0).getBoolean(MicInput.KEY,false);
        if(gainKey==null || destroyed)return;
        gainKey.setSelected(boosted);
        GradientDrawable disk=new GradientDrawable();disk.setShape(GradientDrawable.OVAL);
        disk.setColor(boosted?0xffb5caff:0x00000000);
        gainKey.setBackground(new InsetDrawable(new RippleDrawable(ColorStateList.valueOf(0x33ffffff),disk,null),dp(6)));
        gainKey.setImageTintList(ColorStateList.valueOf(boosted?0xff102245:0xffe6e5eb));
        String hint=getString(boosted?R.string.gain_off_hint:R.string.gain_hint);
        gainKey.setContentDescription(hint);gainKey.setTooltipText(hint);
    }
    private void settings(){
        if(dismissMarks() || run!=null || switching || destroyed || !isInputViewShown())return;
        startActivity(new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP));
    }
    private void modelsUI(){
        style(gigaKey,giga,primary);style(tinyKey,!giga,"Tiny");
        boolean ready=run==null && !switching && !destroyed;
        for(ImageButton key:new ImageButton[]{chatKey,updatesKey,settingsKey}){key.setEnabled(ready);key.setAlpha(ready?1f:0.4f);}
    }
    private boolean dismissMarks(){return typing!=null && typing.view.dismissMarks();}
    @Override public boolean onKeyDown(int code,KeyEvent e){
        if(code==KeyEvent.KEYCODE_BACK && dismissMarks())return true;
        return super.onKeyDown(code,e);
    }
    private void openLink(boolean updates){
        if(dismissMarks())return;
        if(run!=null || switching || destroyed || !isInputViewShown())return;
        if(updates)Links.updates(this);else Links.chat(this);
    }
    private void select(boolean next){
        if(dismissMarks())return;
        if(run!=null || switching || warming || next==giga || destroyed)return;
        switching=true;giga=next;idle();String name=primary;
        worker.execute(()->{
            try{
                openModel(next,name);
                ui.post(()->{if(!destroyed){switching=false;getSharedPreferences("mode",0).edit().putBoolean("giga",next).apply();idle();}});
            }catch(Exception|LinkageError failure){
                releaseModel();
                ui.post(()->{if(!destroyed){switching=false;giga=!next;idle();hint("Модель не загрузилась. Проверьте свободное место.");}});
            }
        });
    }
    // Called on the UI thread only. A tap during loading queues behind this task.
    private void warm(){
        if(mic==null || warmAttempted || switching || destroyed || !allowed || checkSelfPermission(RECORD_AUDIO)!=0)return;
        warmAttempted=warming=true;
        boolean next=giga;String name=primary;
        worker.execute(()->{
            android.content.SharedPreferences prefs=getSharedPreferences("mode",0);
            // If Android killed us inside native loading, don't loop on each keyboard opening.
            String guard=next?"loading"+name:"loadingTiny";
            if(!prefs.getBoolean(guard,false) && prefs.edit().putBoolean(guard,true).commit()){
                try{
                    openModel(next,name);
                    prefs.edit().remove(guard).apply();
                }catch(Exception|LinkageError failure){releaseModel();}
            }
            ui.post(()->{if(!destroyed){warming=false;modelsUI();}});
        });
    }
    private void releaseModel(){prepared=false;if(engine!=null){engine.close();engine=null;}}
    private void openModel(boolean useGiga,String name) throws IOException {
        if(engine!=null && ((engine instanceof Giga)!=useGiga || (useGiga && !name.equals(((Giga)engine).variant))))releaseModel();
        if(prepared)return;
        if(engine==null)engine=useGiga?new Giga(name):new Engine();
        engine.open(models(useGiga,name));prepared=true;
    }
    private Typing typing;
    private ImageButton mic;
    private boolean allowed;
    private Run run;
    private static final class Run {
        final InputConnection field;
        final boolean giga;
        final String variant;
        volatile boolean stop,cancel;
        boolean started,telegram;
        TelegramText committed;
        String shown="",prefix="";
        Run(InputConnection f,boolean g,String name){field=f;giga=g;variant=name;}
    }
    private int dp(int d){return Math.round(d*getResources().getDisplayMetrics().density);}
    private void action(int image,String name,int color,boolean enabled){
        GradientDrawable disk=new GradientDrawable();disk.setShape(GradientDrawable.OVAL);disk.setColor(color);
        RippleDrawable press=new RippleDrawable(ColorStateList.valueOf(0x44ffffff),disk,null);
        mic.setBackground(new InsetDrawable(press,dp(6)));mic.setPadding(0,0,0,0);
        mic.setImageResource(image);mic.setContentDescription(name);mic.setEnabled(enabled);
        mic.setImageTintList(ColorStateList.valueOf(image==R.drawable.stop?0xff341a16:enabled?0xfff0eff4:0xff88888f));
    }
    private void hint(String text){Toast.makeText(this,text,Toast.LENGTH_SHORT).show();}
    @Override public boolean onEvaluateFullscreenMode(){return false;}
    private void fitNavigation(View box){
        if(!box.isAttachedToWindow() || box.getHeight()==0)return;
        WindowInsets insets=box.getRootWindowInsets();
        int bottom=0;
        if(insets!=null){
            bottom=Build.VERSION.SDK_INT>=30 ? insets.getInsets(WindowInsets.Type.navigationBars()).bottom : insets.getStableInsetBottom();
        }
        // One UI can draw the IME switcher over the bottom of the window even
        // with zero reported insets. Subtract space the system already reserved.
        int[] location=new int[2];box.getLocationOnScreen(location);
        Display display=box.getDisplay();if(display==null)return;
        android.util.DisplayMetrics screen=new android.util.DisplayMetrics();display.getRealMetrics(screen);
        int outside=Math.max(0,screen.heightPixels-location[1]-box.getHeight());
        boolean tablet=getResources().getConfiguration().smallestScreenWidthDp>=600;
        int space=Math.max(0,Math.max(bottom,dp(tablet?48:32))-outside);
        if(box.getPaddingBottom()!=space)box.setPadding(box.getPaddingLeft(),0,box.getPaddingRight(),space);
    }
    @Override public View onCreateInputView(){
        Window window=getWindow().getWindow();
        if(window!=null){
            window.setNavigationBarColor(SURFACE);
            window.setNavigationBarDividerColor(SURFACE);
            if(Build.VERSION.SDK_INT>=29)window.setNavigationBarContrastEnforced(false);
        }
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setBackgroundColor(SURFACE);
        int edge=getResources().getDimensionPixelSize(R.dimen.keyboard_edge);
        box.setPadding(edge,0,edge,dp(48));
        box.setOnApplyWindowInsetsListener((v,i)->{v.post(()->fitNavigation(v));return i;});
        box.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->v.post(()->fitNavigation(v)));
        getLayoutInflater().inflate(R.layout.toolbar,box,true);
        mic=box.findViewById(R.id.mic);mic.setOnClickListener(v->toggle());
        gigaKey=box.findViewById(R.id.giga);tinyKey=box.findViewById(R.id.tiny);
        gigaKey.setOnClickListener(v->select(true));tinyKey.setOnClickListener(v->select(false));
        chatKey=box.findViewById(R.id.chat);
        chatKey.setOnClickListener(v->openLink(false));
        updatesKey=box.findViewById(R.id.updates);
        updatesKey.setOnClickListener(v->openLink(true));
        settingsKey=box.findViewById(R.id.settings);settingsKey.setOnClickListener(v->settings());
        gainKey=box.findViewById(R.id.gain);refreshGain();
        gainKey.setOnClickListener(v->{
            if(!dismissMarks() && !destroyed)getSharedPreferences("mode",0).edit().putBoolean(MicInput.KEY,!boosted).apply();
        });
        KeySurface keys=(KeySurface)getLayoutInflater().inflate(R.layout.keys,box,false);
        typing=new Typing(this,keys,getMaxWidth()-2*edge);
        box.addView(keys,new LinearLayout.LayoutParams(-1,keys.getKeyboard().getHeight()));
        idle();return box;
    }
    private static boolean safe(EditorInfo e){
        if(e==null || (e.inputType&InputType.TYPE_MASK_CLASS)!=InputType.TYPE_CLASS_TEXT) return false;
        int v=e.inputType&InputType.TYPE_MASK_VARIATION;
        return v!=InputType.TYPE_TEXT_VARIATION_PASSWORD && v!=InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD && v!=InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD;
    }
    @Override public void onStartInput(EditorInfo e,boolean restart){super.onStartInput(e,restart);dismissMarks();cancel();allowed=safe(e);}
    @Override public void onStartInputView(EditorInfo e,boolean restart){super.onStartInputView(e,restart);cancel();allowed=safe(e);if(typing!=null)typing.reset(e);syncSelection();warm();idle();}
    @Override public void onFinishInputView(boolean finishing){cancel();if(typing!=null)typing.view.closing();super.onFinishInputView(finishing);}
    @Override public void onFinishInput(){dismissMarks();cancel();super.onFinishInput();}
    @Override public void onWindowHidden(){dismissMarks();cancel();super.onWindowHidden();}
    @Override public void onDestroy(){destroyed=true;getSharedPreferences("mode",0).unregisterOnSharedPreferenceChangeListener(gainListener);cancel();worker.execute(this::releaseModel);worker.shutdown();super.onDestroy();}
    private void idle(){
        if(mic==null)return;
        mic.setKeepScreenOn(false);modelsUI();
        action(R.drawable.microphone,checkSelfPermission(RECORD_AUDIO)==0?"Говорить":"Разрешить микрофон",0xff44444b,allowed && !switching);
    }
    boolean prepareTyping(){
        if(run==null)return true;
        if(run.stop || (run.started && run.shown.isEmpty()))return false;
        cancel();idle();return true;
    }
    private void cancel(){
        Run r=run;run=null;
        if(r!=null){
            r.cancel=true;
            if(r.committed==null && !r.shown.isEmpty() && r.field==getCurrentInputConnection())r.field.finishComposingText();
            if(mic!=null)mic.setKeepScreenOn(false);
        }
    }
    private void toggle(){
        if(dismissMarks())return;
        if(!allowed || switching || destroyed)return;
        if(run!=null){
            if(!run.started){cancel();idle();return;}
            run.stop=true;action(R.drawable.stop,"Завершаю",0xff8792a6,false);return;
        }
        if(checkSelfPermission(RECORD_AUDIO)!=0){startActivity(new Intent(this,MicPermission.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));return;}
        InputConnection field=getCurrentInputConnection();if(field==null || !safe(getCurrentInputEditorInfo()))return;
        Run r=new Run(field,giga,primary);
        r.telegram=Build.VERSION.SDK_INT>=34 && TelegramText.supported(getCurrentInputEditorInfo().packageName);
        run=r;modelsUI();
        action(R.drawable.stop,"Подготовка · отменить",0xffb5caff,true);mic.setKeepScreenOn(true);
        worker.execute(()->record(r));
    }
    private boolean valid(Run r){return run==r && !r.cancel && r.field==getCurrentInputConnection() && safe(getCurrentInputEditorInfo());}
    private static TelegramText telegramStart(InputConnection field){
        SurroundingText s=field.getSurroundingText(48,16,0);
        if(s==null || s.getOffset()<0 || s.getSelectionStart()!=s.getSelectionEnd())return null;
        int i=s.getSelectionStart();CharSequence value=s.getText();
        if(i<0 || i>value.length() || (long)s.getOffset()+i>Integer.MAX_VALUE)return null;
        return new TelegramText(s.getOffset()+i,value.subSequence(0,i).toString(),value.subSequence(i,value.length()).toString());
    }
    private boolean unchanged(Run r){
        SurroundingText s=r.field.getSurroundingText(r.committed.beforeNeeded(),16,0);
        return s!=null && valid(r) && r.committed.matches(s.getOffset(),s.getSelectionStart(),s.getSelectionEnd(),s.getText());
    }
    private void deliver(Run r,String text,boolean last){
        if(!valid(r)){if(run==r){cancel();idle();}return;}
        if(text.isEmpty() && last){cancel();idle();return;}
        if(text.isEmpty() || (!last && text.equals(r.shown)))return;
        if(r.committed!=null){
            // No composing span: append normally, replace only the recognizer's verified suffix.
            TelegramText t=r.committed;String next=r.prefix+text,tail=t.replacement(next);
            if(!unchanged(r)){cancel();idle();return;}
            boolean append=t.changeStart()==t.cursor();
            boolean ok=append ? tail.isEmpty() || r.field.commitText(tail,1)
                    : r.field.replaceText(t.changeStart(),t.cursor(),tail,1,null);
            if(ok){t.accepted(next);r.shown=text;}
            if(!ok || last){cancel();idle();if(!ok)hint("Поле не поддерживает голосовой ввод");}
            return;
        }
        if(!r.shown.isEmpty()){
            String prior=r.prefix+r.shown;
            String suffix=prior.substring(Math.max(0,prior.length()-48));
            CharSequence actual=r.field.getTextBeforeCursor(suffix.length(),0);
            if(actual==null || !suffix.contentEquals(actual)){cancel();idle();return;}
        }
        boolean ok=last?r.field.commitText(r.prefix+text,1):r.field.setComposingText(r.prefix+text,1);
        if(!ok || last){if(ok)r.shown="";cancel();idle();if(!ok)hint("Поле не поддерживает голосовой ввод");}
        else r.shown=text;
    }
    @Override public void onUpdateSelection(int os,int oe,int ns,int ne,int start,int end){
        super.onUpdateSelection(os,oe,ns,ne,start,end);
        Run r=run;
        if(r==null)return;
        if(r.started && r.committed!=null){
            // Committed text normally reports end == -1. Ignore stale callbacks only
            // when the live position and both sides of the cursor still agree.
            if((ns!=ne || ne!=r.committed.cursor()) && !unchanged(r)){cancel();idle();}
        }else if(ns!=ne || (!r.shown.isEmpty() && (end<0 || ne!=end))){cancel();idle();}
    }
    private File models(boolean useGiga,String variant) throws IOException {
        if(useGiga && variant.equals("Multi")){
            if(!MultiPack.installed(getNoBackupFilesDir()))throw new IOException();
            return new File(getNoBackupFilesDir(),MultiPack.ID);
        }
        File dir=new File(getNoBackupFilesDir(),useGiga?"giga-v4-int8-1":"tiny-v1");if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException();
        String[] files=useGiga?new String[]{"frontend.onnx","step.onnx","decoder.onnx","joint.onnx","pieces.txt"}:new String[]{"en-ru-uk.tzf","silero_vad.onnx","tinypar.tpar"};
        if(useGiga && variant.equals("Dev")){
            File dev=new File(dir,"dev");if(!dev.isDirectory()&&!dev.mkdirs())throw new IOException();
            files=new String[]{"frontend.onnx","step.onnx","dev/decoder.onnx","dev/joint.onnx","pieces.txt"};
        }
        for(String name:files){
            File out=new File(dir,name);if(out.isFile())continue;
            File tmp=new File(dir,name+".tmp");
            try(InputStream in=getAssets().open(name);FileOutputStream stream=new FileOutputStream(tmp)){
                byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)stream.write(buf,0,n);
            }
            if(!tmp.renameTo(out))throw new IOException();
        }
        return dir;
    }
    private void record(Run r){
        if(r.cancel)return;
        AudioRecord audio=null;String error="Поле ввода не отвечает";
        boolean consumed=false;
        try{
            // InputConnection can wait seconds for another app. Never block the tap handler.
            CharSequence selected=r.field.getSelectedText(0);
            if(r.cancel)return;
            if(selected!=null && selected.length()>0){error="Снимите выделение и поставьте курсор";throw new IOException();}
            if(r.telegram)r.committed=telegramStart(r.field);
            CharSequence before=r.field.getTextBeforeCursor(1,0);
            if(r.cancel)return;
            if(before!=null && before.length()>0 && !Character.isWhitespace(before.charAt(0)) && "([{«".indexOf(before.charAt(0))<0)r.prefix=" ";
            error="Не удалось открыть "+(r.giga?r.variant:"TinyASR")+". Выберите другую модель.";
            try{openModel(r.giga,r.variant);}catch(Exception|LinkageError failure){releaseModel();throw failure;}
            if(r.cancel)return;
            prepared=false;consumed=true;
            getSharedPreferences("mode",0).edit().remove(r.giga?"loading"+r.variant:"loadingTiny").apply();
            error="Микрофон недоступен · проверьте разрешение";
            int min=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
            if(min<=0)throw new IOException();
            audio=new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(min,96000));
            if(r.cancel || r.stop){ui.post(()->deliver(r,"",true));return;}
            audio.startRecording();if(audio.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IOException();
            ui.post(()->{
                if(valid(r)&&!r.stop){r.started=true;action(R.drawable.stop,"Стоп",0xffff987f,true);}
                else if(run==r){cancel();idle();}
            });
            error="Ошибка распознавания · попробуйте другую модель";
            MicInput input=null;
            short[] samples=new short[1600];long deadline=SystemClock.elapsedRealtime()+180000;
            while(!r.cancel&&!r.stop&&SystemClock.elapsedRealtime()<deadline){
                int n=audio.read(samples,0,samples.length);if(n<=0)throw new IOException();
                if(boosted){
                    if(input==null)input=new MicInput();
                    input.apply(samples,n);
                }else input=null;
                String text=engine.feed(samples,n);if(text!=null)ui.post(()->deliver(r,text,false));
            }
            audio.stop();if(!r.cancel){String text=engine.feed(null,0);ui.post(()->deliver(r,text,true));}
        }catch(Exception|LinkageError failure){
            String message=error;ui.post(()->{if(run==r){cancel();idle();hint(message);}});
        }finally{
            if(audio!=null)audio.release();
            if(consumed && engine!=null)engine.reset();
        }
    }
}
