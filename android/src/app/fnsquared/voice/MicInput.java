package app.fnsquared.voice;

/** Fixed +12 dB with block peak protection, not a gate or speech detector.
 * Uses only the PCM block AudioRecord has already delivered. One instance per take. */
final class MicInput {
    static final String KEY="quietSpeechTrial";
    private double gain=4;
    static int segments(int peak){
        if(peak<=0)return 0;
        return Math.max(0,Math.min(40,(int)Math.ceil(40+20*Math.log10(peak/32768.0)/1.5)));
    }
    static int peak(short[] samples,int n){
        int peak=0;
        for(int i=0;i<n;i++)peak=Math.max(peak,Math.abs((int)samples[i]));
        return peak;
    }
    int apply(short[] samples,int n){
        if(n<=0)return 0;
        int peak=Math.max(1,peak(samples,n));
        // Never clip or attenuate the original. Back off immediately, recover over ~0.6s.
        double limit=Math.max(1,Math.min(4,30000.0/peak));
        gain=Math.min(gain,limit);
        double next=Math.min(limit,gain+3.0*n/9600);
        double step=(next-gain)/n;
        int output=0;
        for(int i=0;i<n;i++){
            gain+=step;
            samples[i]=(short)Math.round(samples[i]*gain);
            output=Math.max(output,Math.abs((int)samples[i]));
        }
        gain=next;
        return output;
    }
}
