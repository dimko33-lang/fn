// Streaming GigaAM v4 INT8, same four graphs and feature layout as src/streaming.py.
#include <jni.h>
#include <onnxruntime_cxx_api.h>
#include <algorithm>
#include <cmath>
#include <fstream>
#include <memory>
#include <string>
#include <vector>
using namespace std;
namespace {
using Values=vector<Ort::Value>;
struct Graph {
    Ort::Session session{nullptr};
    vector<string> names;
    vector<const char*> inputs,outputs;
    Graph(Ort::Env& env,const string& path,int threads){
        Ort::SessionOptions options;
        options.SetIntraOpNumThreads(threads).SetInterOpNumThreads(1);
        options.AddConfigEntry("session.intra_op.allow_spinning","0");
        options.DisableCpuMemArena();
        session=Ort::Session(env,path.c_str(),options);
        Ort::AllocatorWithDefaultOptions allocator;
        size_t n=session.GetInputCount(),m=session.GetOutputCount();names.reserve(n+m);
        for(size_t i=0;i<n;++i){names.emplace_back(session.GetInputNameAllocated(i,allocator).get());inputs.push_back(names.back().c_str());}
        for(size_t i=0;i<m;++i){names.emplace_back(session.GetOutputNameAllocated(i,allocator).get());outputs.push_back(names.back().c_str());}
    }
    Values run(const Values& x){
        if(x.size()!=inputs.size())throw runtime_error("graph inputs");
        return session.Run(Ort::RunOptions{nullptr},inputs.data(),x.data(),x.size(),outputs.data(),outputs.size());
    }
};
template<typename T> Ort::Value tensor(vector<int64_t> shape,T fill=0){
    Ort::AllocatorWithDefaultOptions alloc;
    auto t=Ort::Value::CreateTensor<T>(alloc,shape.data(),shape.size());
    fill_n(t.template GetTensorMutableData<T>(),t.GetTensorTypeAndShapeInfo().GetElementCount(),fill);return t;
}
void zeros(Graph& graph,Values& v){
    while(v.size()<graph.inputs.size()){
        auto type=graph.session.GetInputTypeInfo(v.size());
        v.push_back(tensor<float>(type.GetTensorTypeAndShapeInfo().GetShape()));
    }
}
struct Giga {
    Ort::Env env{ORT_LOGGING_LEVEL_ERROR,"FnVoice"};
    Graph front,step,decoder,joint;
    Values f,s,d,j;
    vector<string> pieces;
    string text;
    vector<float> audio;
    static constexpr int frames=32,hop=160,window=320,block=hop*frames;
    const bool multilingual;
    const int blank,channels;
    // Fixed 20ms Hann DFT and 64 triangular mel filters at 16 kHz.
    float re[161][320],im[161][320],mel[64][161];
    Giga(const string& path,bool dev,bool multi):front(env,path+"/frontend.onnx",1),step(env,path+"/step.onnx",3),
            decoder(env,path+(dev?"/dev/decoder.onnx":"/decoder.onnx"),1),joint(env,path+(dev?"/dev/joint.onnx":"/joint.onnx"),1),
            multilingual(multi),blank(multi?4026:1024),channels(multi?1024:768){
        if(step.inputs.size()!=step.outputs.size()+(multi?2:1))throw runtime_error("graph layout");
        ifstream file(path+"/pieces.txt");string line;
        while(getline(file,line)){
            for(size_t p;(p=line.find("▁"))!=string::npos;)line.replace(p,3," ");
            pieces.push_back(line);
        }
        if(pieces.size()!=blank)throw runtime_error("pieces");
        double edges[66];
        for(int i=0;i<66;i++)edges[i]=700*(pow(1+8000./700,i/65.)-1);
        for(int k=0;k<=160;k++){
            for(int t=0;t<window;t++){
                double phi=2*M_PI*t/window,hann=.5-.5*cos(phi);
                re[k][t]=hann*cos(phi*k);im[k][t]=hann*sin(phi*k);
            }
            for(int i=0;i<64;i++)mel[i][k]=max(0.,min((k*50-edges[i])/(edges[i+1]-edges[i]),(edges[i+2]-k*50)/(edges[i+2]-edges[i+1])));
        }
    }
    void predict(int id){
        d[0]=tensor<int64_t>({1,1},id);d=decoder.run(d);
        copy_n(d[0].GetTensorData<float>(),320,j[1].GetTensorMutableData<float>());
    }
    void reset(){
        audio.clear();text.clear();f.clear();s.clear();d.clear();j.clear();
        f.push_back(tensor<float>({1,64,frames}));f.push_back(tensor<int64_t>({1}));zeros(front,f);
        s.emplace_back(nullptr);s.emplace_back(nullptr);s.push_back(tensor<int64_t>({1},frames/4));
        s.push_back(tensor<int64_t>({1}));s.push_back(tensor<int64_t>({1}));
        if(multilingual){
            if(step.names.at(5)!="language_vector")throw runtime_error("missing language input");
            s.push_back(tensor<float>({1,32}));s.back().GetTensorMutableData<float>()[0]=1; // auto
        }
        zeros(step,s);
        d.emplace_back(nullptr);d.push_back(tensor<float>({1,1,320}));d.push_back(tensor<float>({1,1,320}));
        j.push_back(tensor<float>({1,channels,1}));j.push_back(tensor<float>({1,320,1}));predict(blank);
    }
    void process(int n){
        auto feat=f[0].GetTensorMutableData<float>();fill_n(feat,64*frames,0.f);
        for(int frame=0;frame<n;++frame){
            float spec[161];const float* x=audio.data()+frame*hop;
            for(int k=0;k<=160;k++){
                double r=0,b=0;
                for(int t=0;t<window;t++){r+=re[k][t]*x[t];b+=im[k][t]*x[t];}
                spec[k]=r*r+b*b;
            }
            for(int m=0;m<64;m++){
                float energy=0;for(int k=0;k<=160;k++)energy+=mel[m][k]*spec[k];
                feat[m*frames+frame]=logf(clamp(energy,1e-9f,1e9f));
            }
        }
        *f[1].GetTensorMutableData<int64_t>()=n;
        auto pre=front.run(f);
        s[0]=std::move(pre[0]);s[1]=std::move(pre[1]);
        for(size_t i=2;i<f.size();i++)f[i]=std::move(pre[i]);
        auto encoded=step.run(s);
        s[3]=std::move(encoded[2]);s[4]=std::move(encoded[3]);
        const size_t firstCache=multilingual?6:5;
        for(size_t i=firstCache;i<s.size();i++)s[i]=std::move(encoded.at(i-firstCache+4));
        int64_t count=*encoded[1].GetTensorData<int64_t>();
        auto shape=encoded[0].GetTensorTypeAndShapeInfo().GetShape();
        if(shape.size()!=3 || shape[1]!=channels || count>shape[2])throw runtime_error("encoder shape");
        const float* enc=encoded[0].GetTensorData<float>();
        for(int i=0;i<count;i++){
            auto frame=j[0].GetTensorMutableData<float>();
            for(int k=0;k<channels;k++)frame[k]=enc[k*shape[2]+i];
            for(int r=0;r<10;r++){
                auto result=joint.run(j);const float* scores=result[0].GetTensorData<float>();
                if(result[0].GetTensorTypeAndShapeInfo().GetElementCount()!=size_t(blank+1))throw runtime_error("vocabulary size");
                int token=max_element(scores,scores+blank+1)-scores;
                if(token==blank)break;
                text+=pieces[token];predict(token);
            }
        }
    }
    void feed(const short* pcm,int count){
        if(pcm){for(int i=0;i<count;i++)audio.push_back(pcm[i]/32768.f);}
        else audio.insert(audio.end(),block,0.f);
        while(audio.size()>=block+hop){process(frames);audio.erase(audio.begin(),audio.begin()+block);}
        if(!pcm){int n=int(audio.size()/hop)-1;if(n>0)process(n);audio.clear();}
    }
};
}
#define API(name) extern "C" JNIEXPORT name JNICALL
API(jlong) Java_app_fnsquared_voice_Giga_openNative(JNIEnv* e,jclass,jstring path,jboolean dev,jboolean multi){
    const char* dir=e->GetStringUTFChars(path,nullptr);if(!dir)return 0;
    Giga* g=nullptr;try {g=new Giga(dir,dev,multi);}catch(...){}
    e->ReleaseStringUTFChars(path,dir);return reinterpret_cast<jlong>(g);
}
API(jboolean) Java_app_fnsquared_voice_Giga_resetNative(JNIEnv*,jclass,jlong id){
    try{reinterpret_cast<Giga*>(id)->reset();return true;}catch(...){return false;}
}
API(jbyteArray) Java_app_fnsquared_voice_Giga_feedNative(JNIEnv* e,jclass,jlong id,jshortArray pcm,jint count){
    try{
        auto& g=*reinterpret_cast<Giga*>(id);size_t prior=g.text.size();jshort data[1600];
        if(pcm){if(count<1||count>1600||count>e->GetArrayLength(pcm))return nullptr;e->GetShortArrayRegion(pcm,0,count,data);}
        g.feed(pcm?data:nullptr,count);
        jsize size=(pcm && prior==g.text.size())?0:g.text.size();
        auto result=e->NewByteArray(size);
        if(result && size)e->SetByteArrayRegion(result,0,size,reinterpret_cast<const jbyte*>(g.text.data()));
        return result;
    }catch(...){return nullptr;}
}
API(void) Java_app_fnsquared_voice_Giga_freeNative(JNIEnv*,jclass,jlong id){delete reinterpret_cast<Giga*>(id);}
