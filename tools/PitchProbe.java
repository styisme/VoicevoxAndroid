import java.nio.file.*;
import jp.hiroshiba.voicevoxcore.*;
import jp.hiroshiba.voicevoxcore.blocking.*;

public final class PitchProbe {
    public static void main(String[] a) throws Exception {
        double ps = Double.parseDouble(a[3]);
        double sp = Double.parseDouble(a[4]);
        Onnxruntime ort = Onnxruntime.loadOnce().filename(System.getenv("ORT_SO")).perform();
        OpenJtalk oj = new OpenJtalk(Paths.get(a[0]).toAbsolutePath().toString());
        Synthesizer s = Synthesizer.builder(ort, oj).cpuNumThreads(2).build();
        try (VoiceModelFile m = new VoiceModelFile(Paths.get(a[1]).toAbsolutePath().toString())) {
            s.loadVoiceModel(m).perform();
        }
        AudioQuery q = s.createAudioQuery("ああああああああああ", 1);   // 纯元音，便于测 F0
        q.pitchScale = ps;
        q.speedScale = sp;
        q.outputSamplingRate = 24000;
        q.outputStereo = false;
        byte[] wav = s.synthesis(q, 1).perform();
        Files.write(Paths.get(a[2]), wav);
        System.out.println("ps=" + ps + " sp=" + sp + " bytes=" + wav.length);
    }
}
