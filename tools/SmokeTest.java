import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import jp.hiroshiba.voicevoxcore.AccelerationMode;
import jp.hiroshiba.voicevoxcore.AudioQuery;
import jp.hiroshiba.voicevoxcore.CharacterMeta;
import jp.hiroshiba.voicevoxcore.StyleMeta;
import jp.hiroshiba.voicevoxcore.blocking.Onnxruntime;
import jp.hiroshiba.voicevoxcore.blocking.OpenJtalk;
import jp.hiroshiba.voicevoxcore.blocking.Synthesizer;
import jp.hiroshiba.voicevoxcore.blocking.VoiceModelFile;

/**
 * 桌面 JVM 冒烟测试：用和 Android 端 App 完全相同的调用顺序跑一遍，
 * 证明「词典 + .vvm + 参数调整 + 合成」这条链在逻辑上是对的，
 * 这样 Android 端剩下的变量就只有 JNI 的 ABI 与路径问题。
 *
 * 用法：java -cp ... SmokeTest <open_jtalk_dic_dir> <model.vvm> <out.wav> [styleId]
 */
public final class SmokeTest {
    public static void main(String[] args) throws Exception {
        Path dictDir = Paths.get(args[0]);
        Path modelPath = Paths.get(args[1]);
        Path out = Paths.get(args[2]);
        int styleId = args.length > 3 ? Integer.parseInt(args[3]) : 1;

        long t0 = System.nanoTime();
        String ortSo = System.getenv("ORT_SO");
        Onnxruntime ort = Onnxruntime.loadOnce().filename(ortSo).perform();
        System.out.println("[ok] onnxruntime: " + ort.supportedDevices());

        OpenJtalk openJtalk = new OpenJtalk(dictDir.toAbsolutePath().toString());
        System.out.println("[ok] open jtalk dict: " + dictDir);

        Synthesizer synth = Synthesizer.builder(ort, openJtalk)
                .accelerationMode(AccelerationMode.CPU)
                .cpuNumThreads(2)
                .build();
        System.out.println("[ok] synthesizer built, gpuMode=" + synth.isGpuMode());

        try (VoiceModelFile model = new VoiceModelFile(modelPath.toAbsolutePath().toString())) {
            synth.loadVoiceModel(model).perform();
        }
        System.out.println("[ok] model loaded: " + modelPath.getFileName());

        CharacterMeta[] metas = synth.metas();
        System.out.println("[ok] characters=" + metas.length);
        for (CharacterMeta c : metas) {
            StringBuilder sb = new StringBuilder("     " + c.name + " (uuid=" + c.speakerUuid + "):");
            for (StyleMeta s : c.styles) {
                sb.append(' ').append(s.name).append('=').append(s.id);
            }
            System.out.println(sb);
        }

        AudioQuery q = synth.createAudioQuery("こんにちは、Android移植版のテストです。", styleId);
        q.speedScale = 1.15;
        q.pitchScale = 0.02;
        q.intonationScale = 1.1;
        q.outputSamplingRate = 24000;
        q.outputStereo = false;
        byte[] wav = synth.synthesis(q, styleId).perform();

        Files.write(out, wav);
        double seconds = (wav.length - 44) / 24000.0 / 2.0;
        System.out.printf("[ok] wav=%d bytes (%.2fs) -> %s%n", wav.length, seconds, out.toAbsolutePath());
        System.out.printf("[ok] total %.0f ms%n", (System.nanoTime() - t0) / 1e6);
        if (wav.length < 4096) {
            throw new IllegalStateException("output too small, synthesis likely failed");
        }
    }
}