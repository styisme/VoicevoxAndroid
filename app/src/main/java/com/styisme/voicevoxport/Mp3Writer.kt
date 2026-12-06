package com.styisme.voicevoxport

import de.sciss.jump3r.mp3.BitStream
import de.sciss.jump3r.mp3.GainAnalysis
import de.sciss.jump3r.mp3.ID3Tag
import de.sciss.jump3r.mp3.Lame
import de.sciss.jump3r.mp3.LameGlobalFlags
import de.sciss.jump3r.mp3.MPEGMode
import de.sciss.jump3r.mp3.Presets
import de.sciss.jump3r.mp3.Quantize
import de.sciss.jump3r.mp3.QuantizePVT
import de.sciss.jump3r.mp3.Reservoir
import de.sciss.jump3r.mp3.Takehiro
import de.sciss.jump3r.mp3.VBRTag
import de.sciss.jump3r.mp3.Version
import de.sciss.jump3r.mpg.Common
import de.sciss.jump3r.mpg.Interface
import de.sciss.jump3r.mpg.MPGLib
import java.io.Closeable
import java.io.OutputStream

/**
 * MP3 编码器（0.27.0）。
 *
 * Android 没有内置的 MP3 **编码**器：`MediaCodec` 只有 `audio/mpeg` 的解码器，
 * AOSP 里不存在 MPEG-1/2 Layer III 的编码实现，所以不能像 WAV 那样「写个文件头再倒 PCM」。
 * 这里用 [jump3r](https://github.com/Sciss/jump3r)——LAME 3.98.4 的纯 Java 移植，
 * 不依赖 NDK、不依赖 `javax.sound`，APK 里多 350 KB，产出的就是真正的 LAME 码流。
 *
 * 采样率沿用工程内部的 24 kHz：LAME 会自动选 MPEG-2 Layer III（24 kHz 属于 LSF），
 * 128 kbps 立体声。MPEG-2 的码率上限是 160 kbps，所以 [bitRate] 超过 160 会被 LAME 夹回去。
 *
 * 用法：`write()` 一直喂「交织 16bit LE 立体声」，结束时 [close]，不要漏（内部会 flush 尾巴）。
 */
class Mp3Writer(
    private val out: OutputStream,
    private val sampleRate: Int = 24000,
    bitRate: Int = 128,
) : Closeable {

    private val lame = Lame()
    private val gfp: LameGlobalFlags

    private val left = IntArray(MAX_FRAMES)
    private val right = IntArray(MAX_FRAMES)
    private val buffer: ByteArray

    private var written = 0L
    private var closed = false

    /** 已经写出的字节数（编码器内部还有未落盘的尾巴，[close] 之后才是最终值）。 */
    val bytes: Long get() = written

    init {
        // jump3r 的模块装配照抄它自己的 `LameEncoder`：少接一条线，`lame_init_params` 里就是 NPE。
        val ga = GainAnalysis()
        val bs = BitStream()
        val presets = Presets()
        val qupvt = QuantizePVT()
        val qu = Quantize()
        val vbr = VBRTag()
        val ver = Version()
        val id3 = ID3Tag()
        val reservoir = Reservoir()
        val takehiro = Takehiro()
        val mpg = MPGLib()
        val intf = Interface()
        val common = Common()

        lame.setModules(ga, bs, presets, qupvt, qu, vbr, ver, id3, mpg)
        bs.setModules(ga, mpg, ver, vbr)
        id3.setModules(bs, ver)
        presets.setModules(lame)
        qu.setModules(bs, reservoir, qupvt, takehiro)
        qupvt.setModules(takehiro, reservoir, lame.enc.psy)
        reservoir.setModules(bs)
        takehiro.setModules(qupvt)
        vbr.setModules(lame, bs, ver)
        mpg.setModules(intf, common)
        intf.setModules(vbr, common)

        gfp = lame.lame_init()
        gfp.num_channels = 2
        gfp.in_samplerate = sampleRate
        gfp.brate = bitRate.coerceIn(32, 160)
        gfp.mode = MPEGMode.STEREO
        gfp.quality = 2
        gfp.bWriteVbrTag = false
        id3.id3tag_init(gfp)
        gfp.write_id3tag_automatic = false

        val result = lame.lame_init_params(gfp)
        require(result >= 0) { "MP3 编码器初始化失败（LAME 返回 $result）" }
        buffer = ByteArray((1.25 * MAX_FRAMES + 7200).toInt())
    }

    /**
     * 写入一块「交织 16bit LE 立体声」PCM。
     *
     * @param pcm 交错存放的样本：`L0 L1 R0 R1 ...`（小端）
     * @param samples 每声道的采样数（不是字节数、也不是总数）
     */
    fun write(pcm: ByteArray, samples: Int) {
        if (closed) throw IllegalStateException("MP3 writer already closed")
        var offset = 0
        var remaining = samples
        while (remaining > 0) {
            val count = minOf(remaining, MAX_FRAMES)
            for (i in 0 until count) {
                val base = offset + i * 4
                left[i] = ((pcm[base + 1].toInt() shl 8) or (pcm[base].toInt() and 0xFF)).toShort().toInt()
                right[i] = ((pcm[base + 3].toInt() shl 8) or (pcm[base + 2].toInt() and 0xFF)).toShort().toInt()
            }
            val got = lame.lame_encode_buffer_int(gfp, left, right, count, buffer, 0, buffer.size)
            if (got < 0) throw IllegalStateException("MP3 编码失败（LAME 返回 $got）")
            if (got > 0) {
                out.write(buffer, 0, got)
                written += got
            }
            offset += count * 4
            remaining -= count
        }
    }

    /** flush 掉编码器里的尾巴并关闭下游流。重复调用是安全的。 */
    override fun close() {
        if (closed) return
        closed = true
        runCatching {
            val tail = lame.lame_encode_flush(gfp, buffer, 0, buffer.size)
            if (tail > 0) {
                out.write(buffer, 0, tail)
                written += tail
            }
            out.flush()
        }
        runCatching { out.close() }
    }

    private companion object {
        /** LAME 建议每次喂的量级；一块 4096 足够小，也不会让 `lame_encode_buffer_int` 反复搬内存。 */
        const val MAX_FRAMES = 4096
    }
}
