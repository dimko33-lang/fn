package app.fnsquared.voice;

/** Fixed +12 dB with block peak protection, not a gate or speech detector.
 * Uses only the PCM block AudioRecord has already delivered. One instance per take. */
final class MicInput {
    static final String KEY="quietSpeechTrial";
    private double gain=4;
    void apply(short[] samples,int n){
        if(n<=0)return;
        int peak=1;
        for(int i=0;i<n;i++)peak=Math.max(peak,Math.abs((int)samples[i]));
        // Never clip or attenuate the original. Back off immediately, recover over ~0.6s.
        double limit=Math.max(1,Math.min(4,30000.0/peak));
        gain=Math.min(gain,limit);
        double next=Math.min(limit,gain+3.0*n/9600);
        double step=(next-gain)/n;
        for(int i=0;i<n;i++){
            gain+=step;
            samples[i]=(short)Math.round(samples[i]*gain);
        }
        gain=next;
    }
}
