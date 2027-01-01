package app.fnsquared.voice;
import java.io.*;

abstract class Recognizer {
    abstract void open(File dir) throws IOException;
    abstract String feed(short[] pcm,int n) throws Exception;
    abstract void reset();
    abstract void close();
}
