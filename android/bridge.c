#include <jni.h>
#include <stdint.h>
#include <string.h>
#include "tinyasr.h"
#define API(name) JNIEXPORT JNICALL Java_app_fnsquared_voice_Engine_##name
// All calls are serialized on the decoder thread. Return UTF-8 bytes, not JNI modified UTF-8.
jlong API(load)(JNIEnv *e,jclass cls,jstring a,jstring v,jstring p) {
    char error[512]={0};
    const char *asr=(*e)->GetStringUTFChars(e,a,NULL);
    const char *vad=(*e)->GetStringUTFChars(e,v,NULL);
    const char *par=(*e)->GetStringUTFChars(e,p,NULL);
    tinyasr_models *m=NULL;
    if(asr && vad && par){
        m=tinyasr_load_file(asr,vad,error,sizeof error);
        if(m){
            tinyasr_set_threads(m,3);
            if(!tinyasr_set_para_file(m,par,error,sizeof error)){tinyasr_free(m);m=NULL;}
        }
    }
    if(asr)(*e)->ReleaseStringUTFChars(e,a,asr);
    if(vad)(*e)->ReleaseStringUTFChars(e,v,vad);
    if(par)(*e)->ReleaseStringUTFChars(e,p,par);
    return (jlong)(intptr_t)m;
}
jlong API(start)(JNIEnv *e,jclass cls,jlong m){
    char err[512];
    return (jlong)(intptr_t)tinyasr_session_new((void*)(intptr_t)m,"ru",NULL,1,0,err,sizeof err);
}
jbyteArray API(step)(JNIEnv *e,jclass cls,jlong ptr,jshortArray data,jint n){
    tinyasr_session *s=(void*)(intptr_t)ptr;
    const char *out;
    if(!data) out=tinyasr_session_finish(s);
    else {
        if(n<1 || n>1600 || n>(*e)->GetArrayLength(e,data)) return NULL;
        jshort samples[1600];float pcm[1600];
        (*e)->GetShortArrayRegion(e,data,0,n,samples);
        for(int i=0;i<n;i++) pcm[i]=samples[i]/32768.f;
        out=tinyasr_session_push(s,pcm,n);
    }
    if(!out) return NULL;
    jsize len=(jsize)strlen(out);
    jbyteArray result=(*e)->NewByteArray(e,len);
    if(result)(*e)->SetByteArrayRegion(e,result,0,len,(const jbyte*)out);
    return result;
}
void API(end)(JNIEnv *e,jclass cls,jlong s){tinyasr_session_free((void*)(intptr_t)s);}
void API(unload)(JNIEnv *e,jclass cls,jlong m){tinyasr_free((void*)(intptr_t)m);}
