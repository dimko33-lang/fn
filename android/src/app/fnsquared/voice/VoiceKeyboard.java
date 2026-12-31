package app.fnsquared.voice;
import android.inputmethodservice.InputMethodService;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import android.media.*;
import android.os.*;
import android.text.InputType;
import android.content.Intent;
import java.io.*;
import java.util.concurrent.*;
import static android.Manifest.permission.RECORD_AUDIO;

public final class VoiceKeyboard extends InputMethodService {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private Engine engine;
    private TextView status,draftText;
    private ScrollView draftScroll;
    private Typing typing;
    boolean prepareTyping(){
        if(run==null)return true;
        if(run.preview || run.stop || run.shown.isEmpty())return false;
        // Keep the visible composition; discard late callbacks before the manual key.
        cancel();idle();return true;
    }
    private Button mic,mode,other;
    private boolean preview,allowed;
    private Run run;
    private static final class Run {
        final InputConnection field;
        final boolean preview;
        volatile boolean stop,cancel;
        String shown="",prefix="",draft="";
        boolean ready;
        Run(InputConnection f,boolean p){field=f;preview=p;}
    }
    private int dp(int d){return Math.round(d*getResources().getDisplayMetrics().density);}
    private Button key(LinearLayout row,String title,View.OnClickListener tap){
        Button b=new Button(this);b.setAllCaps(false);b.setText(title);b.setTextSize(13);b.setPadding(dp(2),0,dp(2),0);b.setOnClickListener(tap);b.setTextColor(0xffe6edf7);b.setBackgroundColor(0xff243046);
        LinearLayout.LayoutParams lp=row.getOrientation()==LinearLayout.VERTICAL
                ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(68))
                : new LinearLayout.LayoutParams(0,dp(54),1);
        lp.setMargins(dp(2),dp(3),dp(2),dp(3));row.addView(b,lp);return b;
    }
    @Override public boolean onEvaluateFullscreenMode(){return false;}
    @Override public View onCreateInputView(){
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setBackgroundColor(0xff10151f);box.setPadding(0,dp(2),0,dp(2));
        status=new TextView(this);status.setTextSize(16);status.setTextColor(0xffe6edf7);status.setPadding(dp(6),dp(4),dp(6),dp(6));status.setLines(1);status.setEllipsize(android.text.TextUtils.TruncateAt.END);box.addView(status);
        LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);box.addView(row);
        mic=key(row,"",v->toggle());mic.setTextSize(16);mic.setTextColor(0xff10151f);
        mode=key(row,"",v->{if(run!=null){cancel();idle();}else{preview=!preview;getSharedPreferences("mode",0).edit().putBoolean("preview",preview).apply();idle();}});
        other=key(row,"Клавиатуры",v->{cancel();idle();getSystemService(InputMethodManager.class).showInputMethodPicker();});
        android.inputmethodservice.KeyboardView keys=(android.inputmethodservice.KeyboardView)getLayoutInflater().inflate(R.layout.keys,box,false);
        typing=new Typing(this,keys);
        // Reserve the same touch area throughout capture and review. A growing
        // transcript must never resize the IME window or move the controls.
        FrameLayout surface=new FrameLayout(this);
        box.addView(surface,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,typing.view.getKeyboard().getHeight()+keys.getPaddingTop()+keys.getPaddingBottom()));
        surface.addView(keys,new FrameLayout.LayoutParams(-1,-1));
        draftScroll=new ScrollView(this);draftScroll.setFocusable(false);
        draftText=new TextView(this);draftText.setTextSize(20);draftText.setTextColor(0xffe6edf7);
        draftText.setPadding(dp(14),dp(10),dp(14),dp(14));draftScroll.addView(draftText);
        surface.addView(draftScroll,new FrameLayout.LayoutParams(-1,-1));
        preview=getSharedPreferences("mode",0).getBoolean("preview",false);idle();return box;
    }
    private static boolean safe(EditorInfo e){
        if(e==null || (e.inputType&InputType.TYPE_MASK_CLASS)!=InputType.TYPE_CLASS_TEXT) return false;
        int v=e.inputType&InputType.TYPE_MASK_VARIATION;
        return v!=InputType.TYPE_TEXT_VARIATION_PASSWORD && v!=InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD && v!=InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD;
    }
    @Override public void onStartInput(EditorInfo e,boolean restart){super.onStartInput(e,restart);cancel();allowed=safe(e);}
    @Override public void onStartInputView(EditorInfo e,boolean restart){super.onStartInputView(e,restart);cancel();allowed=safe(e);if(typing!=null)typing.reset(e);idle();}
    @Override public void onFinishInputView(boolean finishing){cancel();if(typing!=null)typing.view.closing();super.onFinishInputView(finishing);}
    @Override public void onFinishInput(){cancel();super.onFinishInput();}
    @Override public void onWindowHidden(){cancel();super.onWindowHidden();}
    @Override public void onDestroy(){cancel();worker.execute(()->{if(engine!=null)engine.close();});worker.shutdown();super.onDestroy();}
    private void idle(){
        if(mic==null)return;
        if(typing!=null)typing.view.setVisibility(View.VISIBLE);
        draftScroll.setVisibility(View.GONE);draftText.setText("");draftScroll.scrollTo(0,0);
        status.scrollTo(0,0);
        status.setText(!allowed?"Fn²  ·  Только обычные текстовые поля":preview?"Fn²  ·  Предпросмотр перед вставкой":"Fn²  ·  Текст сразу в поле");
        mic.setKeepScreenOn(false);mic.setEnabled(allowed);mic.setBackgroundColor(allowed?0xff97f0ce:0xff8792a6);
        mic.setText(checkSelfPermission(RECORD_AUDIO)==0?"●   Говорить":"Разрешить микрофон");mode.setText(preview?"Сразу в поле":"Предпросмотр");
    }
    private void cancel(){
        Run r=run;run=null;
        if(r!=null){
            r.cancel=true;
            if(!r.preview && !r.shown.isEmpty() && r.field==getCurrentInputConnection())r.field.finishComposingText();
            if(mic!=null)mic.setKeepScreenOn(false);
        }
    }
    private void toggle(){
        if(!allowed)return;
        if(run!=null){
            Run r=run;
            if(r.ready){
                boolean ok=valid(r)&&r.field.commitText(r.prefix+r.draft,1);
                if(ok){cancel();idle();}
                else status.setText("Не вставлено · проверьте поле");
            }else if(!r.stop){
                r.stop=true;mic.setEnabled(false);mic.setText("Завершаю…");
                if(r.preview){
                    status.setText("Завершаю · затем нажмите «Вставить»");
                    ui.postDelayed(()->{if(run==r && !r.ready && !r.draft.isEmpty())ready(r,"Черновик · нажмите «Вставить»");},2500);
                }
            }
            return;
        }
        if(checkSelfPermission(RECORD_AUDIO)!=0){startActivity(new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));return;}
        InputConnection field=getCurrentInputConnection();if(field==null || !safe(getCurrentInputEditorInfo()))return;
        CharSequence selected=field.getSelectedText(0);
        if(selected!=null && selected.length()>0){status.setText("Снимите выделение и поставьте курсор");return;}
        Run r=new Run(field,preview);run=r;
        CharSequence before=field.getTextBeforeCursor(1,0);
        if(before!=null && before.length()>0 && !Character.isWhitespace(before.charAt(0)) && "([{«".indexOf(before.charAt(0))<0)r.prefix=" ";
        if(preview){typing.view.setVisibility(View.INVISIBLE);draftScroll.setVisibility(View.VISIBLE);}
        mic.setBackgroundColor(0xffff9578);mic.setText("■   Стоп");mic.setKeepScreenOn(true);mode.setText(preview?"Отменить":"Прервать");status.setText("Готовлю микрофон…");
        worker.execute(()->record(r));
    }
    private boolean valid(Run r){return run==r && !r.cancel && r.field==getCurrentInputConnection() && safe(getCurrentInputEditorInfo());}
    private void ready(Run r,String label){
        r.ready=true;mic.setEnabled(true);mic.setKeepScreenOn(false);
        mic.setText("Вставить");mic.setBackgroundColor(0xff97f0ce);status.setText(label);
    }
    private void deliver(Run r,String text,boolean last){
        if(r.ready)return;
        if(!valid(r)){if(run==r){cancel();idle();}return;}
        if(last && r.preview && text.isEmpty() && !r.draft.isEmpty()){ready(r,"Черновик · нажмите «Вставить»");return;}
        if(text.isEmpty() && last){cancel();idle();status.setText(r.shown.isEmpty()?"Не расслышал · попробуйте ещё раз":"Оставлен черновик · проверьте текст");return;}
        if(text.isEmpty() || (!last && text.equals(r.shown)))return;
        if(r.preview){
            r.draft=text;draftText.setText(text);
            draftScroll.post(()->{if(run==r)draftScroll.scrollTo(0,draftText.getHeight());});
            if(last)ready(r,"Проверьте текст → «Вставить»");
            else if(!r.stop)status.setText("● Запись · Стоп → Вставить");
            return;
        }
        // Do not simulate Backspace. If the editor lost the composing span or the
        // cursor moved, stop instead of overwriting unrelated text.
        if(!r.shown.isEmpty()){
            String prior=r.prefix+r.shown;
            String suffix=prior.substring(Math.max(0,prior.length()-48));
            CharSequence actual=r.field.getTextBeforeCursor(suffix.length(),0);
            if(actual==null || !suffix.contentEquals(actual)){cancel();idle();status.setText("Курсор изменился · запись остановлена");return;}
        }
        boolean ok=last?r.field.commitText(r.prefix+text,1):r.field.setComposingText(r.prefix+text,1);
        if(!ok || last){if(ok)r.shown="";cancel();idle();if(!ok)status.setText("Поле не поддерживает ввод · выберите предпросмотр");}
        else r.shown=text;
    }
    @Override public void onUpdateSelection(int os,int oe,int ns,int ne,int start,int end){
        super.onUpdateSelection(os,oe,ns,ne,start,end);
        Run r=run;
        if(r!=null && (ns!=ne || (!r.preview && !r.shown.isEmpty() && (end<0 || ne!=end)))){
            cancel();idle();status.setText("Ввод остановлен · можно продолжить или выбрать предпросмотр");
        }
    }
    private File models() throws IOException {
        File dir=new File(getNoBackupFilesDir(),"tiny-v1");if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException();
        for(String name:new String[]{"en-ru-uk.tzf","silero_vad.onnx","tinypar.tpar"}){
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
        AudioRecord audio=null;String error="Не удалось открыть TinyASR";
        try{
            if(engine==null)engine=new Engine();engine.open(models());if(r.cancel)return;
            error="Микрофон недоступен · проверьте разрешение";
            int min=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
            if(min<=0)throw new IOException();
            audio=new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(min,96000));
            if(r.cancel || r.stop){ui.post(()->deliver(r,"",true));return;}
            audio.startRecording();if(audio.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IOException();
            ui.post(()->{if(valid(r))status.setText("●   Слушаю   ·   русский   ·   до 3 минут");});
            short[] samples=new short[1600];long deadline=SystemClock.elapsedRealtime()+180000;
            while(!r.cancel&&!r.stop&&SystemClock.elapsedRealtime()<deadline){
                int n=audio.read(samples,0,samples.length);if(n<=0)throw new IOException();
                String text=engine.feed(samples,n);if(text!=null)ui.post(()->deliver(r,text,false));
            }
            audio.stop();if(!r.cancel){String text=engine.feed(null,0);ui.post(()->deliver(r,text,true));}
        }catch(Exception|LinkageError failure){
            String message=error;ui.post(()->{if(run==r && !r.ready){
                if(r.preview && !r.draft.isEmpty())ready(r,"Запись прервана · проверьте текст");
                else {cancel();idle();status.setText(message);}
            }});
        }finally{if(audio!=null)audio.release();if(engine!=null)engine.reset();}
    }
}
