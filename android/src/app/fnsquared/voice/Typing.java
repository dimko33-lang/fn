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
    final KeySurface view;
    private final Keyboard ru,en,symbols,extra,emoji,numpad;
    private boolean english,shift;
    private static final int LANGUAGE=-101;
    static final int NUMPAD=-102;
    Typing(VoiceKeyboard s, KeySurface v,int width){
        service=s;view=v;v.attach(this);
        int height=s.getResources().getDisplayMetrics().heightPixels;
        ru=new Keyboard(s,R.xml.russian,0,width,height);en=new Keyboard(s,R.xml.latin,0,width,height);
        symbols=new Keyboard(s,R.xml.symbols,0,width,height);extra=new Keyboard(s,R.xml.extra,0,width,height);
        emoji=new Keyboard(s,R.xml.emoji,0,width,height);numpad=new Keyboard(s,R.xml.numpad,0,width,height);
        // Round shared boundaries, not individual widths: avoid cumulative drift across a row.
        for(Keyboard board:new Keyboard[]{symbols,extra,numpad}){
            int row=-1,units=0;
            for(Keyboard.Key k:board.getKeys()){
                if(k.y!=row){row=k.y;units=0;}
                int percent=Math.round(100f*k.width/width);
                k.x=Math.round(width*units/100f);units+=percent;
                k.width=Math.round(width*units/100f)-k.x;
            }
        }
        english=s.getSharedPreferences("mode",0).getBoolean("english",false);
        view.setPreviewEnabled(false);view.setOnKeyboardActionListener(this);
        display(letters());
    }
    private Keyboard letters(){return english?en:ru;}
    boolean tall(Keyboard board){return board==symbols || board==extra || board==numpad;}
    void toggleEmoji(){shift=false;display(view.getKeyboard()==emoji?letters():emoji);}
    void reset(EditorInfo e){
        view.dismissMarks();shift=false;
        int type=e==null?0:e.inputType&InputType.TYPE_MASK_CLASS;
        display(type==InputType.TYPE_CLASS_NUMBER || type==InputType.TYPE_CLASS_PHONE || type==InputType.TYPE_CLASS_DATETIME?symbols:letters());
    }
    private void display(Keyboard board){
        boolean alpha=board==ru || board==en;
        for(Keyboard.Key k:board.getKeys()){
            int code=k.codes[0];
            switch(code){
                case Keyboard.KEYCODE_SHIFT:k.label=alpha?(shift?"⇧":"↑"):(board==symbols?"=\\<":"?123");break;
                case NUMPAD:k.label="1234";break;
                case Keyboard.KEYCODE_DELETE:k.label="⌫";break;
                case Keyboard.KEYCODE_MODE_CHANGE:k.label=alpha?"?123":(english?"ABC":"АБВ");break;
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
            if(board!=ru && board!=en)display(board==symbols?extra:symbols);
            else {shift=!shift;display(board);}
        }else if(code==NUMPAD){
            shift=false;display(numpad);
        }else if(code==LANGUAGE){
            english=!english;shift=false;service.getSharedPreferences("mode",0).edit().putBoolean("english",english).apply();display(letters());
        }else if(code==Keyboard.KEYCODE_MODE_CHANGE){
            shift=false;display(board==ru || board==en?symbols:letters());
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
