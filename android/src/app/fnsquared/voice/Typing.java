/* Copyright (C) 2008-2009 The Android Open Source Project
 * Licensed under the Apache License, Version 2.0 (see softkeyboard/LICENSE).
 * Adapted from SoftKeyboard.java for Fn²: RU/EN, local voice, no suggestions.
 */
package app.fnsquared.voice;
import android.inputmethodservice.Keyboard;
import android.inputmethodservice.KeyboardView;
import android.view.KeyEvent;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.EditorInfo;
import android.text.InputType;

final class Typing implements KeyboardView.OnKeyboardActionListener {
    private final VoiceKeyboard service;
    final KeyboardView view;
    private final Keyboard ru,en,symbols,extra;
    private boolean english,shift,cornerTouch;
    private static final int LANGUAGE=-101;
    Typing(VoiceKeyboard s, KeyboardView v){
        service=s;view=v;
        ru=new Keyboard(s,R.xml.russian);en=new Keyboard(s,R.xml.latin);
        symbols=new Keyboard(s,R.xml.symbols);extra=new Keyboard(s,R.xml.extra);
        english=s.getSharedPreferences("mode",0).getBoolean("english",false);
        view.setPreviewEnabled(false);view.setOnKeyboardActionListener(this);
        // Ignore taps in One UI's reserved corner even with proximity correction.
        view.setOnTouchListener((keyboard,event)->{
            if(event.getActionMasked()==android.view.MotionEvent.ACTION_DOWN){
                cornerTouch=false;
                for(Keyboard.Key k:view.getKeyboard().getKeys()){
                    if(k.codes[0]==LANGUAGE){cornerTouch=event.getY()>=k.y && event.getX()<k.x;break;}
                }
            }
            return cornerTouch;
        });
        display(letters());
    }
    private Keyboard letters(){return english?en:ru;}
    void reset(EditorInfo e){
        shift=false;
        int type=e==null?0:e.inputType&InputType.TYPE_MASK_CLASS;
        display(type==InputType.TYPE_CLASS_NUMBER || type==InputType.TYPE_CLASS_PHONE || type==InputType.TYPE_CLASS_DATETIME?symbols:letters());
    }
    private void display(Keyboard board){
        boolean alpha=board==ru || board==en;
        for(Keyboard.Key k:board.getKeys()){
            int code=k.codes[0];
            switch(code){
                case Keyboard.KEYCODE_SHIFT:k.label=alpha?(shift?"⇧":"↑"):(board==symbols?"2/2":"1/2");break;
                case Keyboard.KEYCODE_DELETE:k.label="⌫";break;
                case Keyboard.KEYCODE_MODE_CHANGE:k.label=alpha?"123":(english?"ABC":"АБВ");break;
                case LANGUAGE:k.label=english?"РУ":"EN";break;
                case 10:k.label="↵";break;
                case 32:k.label=english?"English":"Русский";break;
                default:k.label=new String(Character.toChars(alpha && shift?Character.toUpperCase(code):code));
            }
        }
        if(view.getKeyboard()!=board)view.setKeyboard(board);
        view.invalidateAllKeys();
    }
    @Override public void onKey(int code,int[] alternatives){
        Keyboard board=view.getKeyboard();
        if(code==Keyboard.KEYCODE_SHIFT){
            if(board==symbols || board==extra)display(board==symbols?extra:symbols);
            else {shift=!shift;display(board);}
        }else if(code==LANGUAGE){
            english=!english;shift=false;service.getSharedPreferences("mode",0).edit().putBoolean("english",english).apply();display(letters());
        }else if(code==Keyboard.KEYCODE_MODE_CHANGE){
            shift=false;display(board==symbols || board==extra?letters():symbols);
        }else if(code==Keyboard.KEYCODE_DELETE){
            if(service.prepareTyping())service.sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
        }else if(code==10){
            if(service.prepareTyping() && !service.sendDefaultEditorAction(true))service.sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
        }else if(code>=0){
            onText(new String(Character.toChars(shift?Character.toUpperCase(code):code)));
            if(shift && Character.isLetter(code)){shift=false;display(board);}
        }
    }
    @Override public void onText(CharSequence text){
        if(!service.prepareTyping())return;
        InputConnection ic=service.getCurrentInputConnection();if(ic==null)return;
        ic.commitText(text,1);
    }
    public void swipeDown(){service.requestHideSelf(0);}
    public void swipeLeft(){} public void swipeRight(){} public void swipeUp(){}
    public void onPress(int code){} public void onRelease(int code){}
}
