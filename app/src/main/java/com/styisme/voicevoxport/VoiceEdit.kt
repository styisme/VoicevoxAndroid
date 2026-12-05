package com.styisme.voicevoxport

/** 编辑器里展示的一个音节（mora）。pause 音节会被标出来，但不参与音高编辑。 */
data class MoraInfo(
    val text: String,
    val pitchHz: Double,
    val lengthMs: Double,
    val isPause: Boolean,
    /** 在 `VoiceEdit` 的逐音节表里用的下标；pause 为 -1（不参与编辑）。 */
    val editIndex: Int = -1,
)

/**
 * 一条消息上的「手动编辑」结果。
 *
 * 为什么单独提出来：VOICEVOX 的合成入口是 `AudioQuery`，逐音节音高/时长都能直接写；
 * 这些偏移必须**跟着卡片走**（存草稿、导出、批量应用），所以做成不可变值对象，
 * 而不是散在 Activity 里的几个数组。
 */
data class VoiceEdit(
    /** 整句音高偏移，单位半音（+12 = 高一个八度）。 */
    val pitchSemitones: Double = 0.0,
    /** 整句时长倍数（1.0 = 原速；只影响音节长度，不影响语速换算）。 */
    val lengthScale: Double = 1.0,
    /** 逐音节额外音高偏移（半音），key = 音节序号。 */
    val moraPitch: Map<Int, Double> = emptyMap(),
    /** 逐音节额外时长倍率，key = 音节序号。 */
    val moraLength: Map<Int, Double> = emptyMap(),
) {
    val isEmpty: Boolean
        get() = pitchSemitones == 0.0 && lengthScale == 1.0 &&
            moraPitch.isEmpty() && moraLength.isEmpty()

    /** 表面上看不出改动、但语义上是「手动编辑过」——手动编辑过的卡片要整句合成，下标才对得上。 */
    val isEdited: Boolean get() = !isEmpty

    fun withPitch(semitones: Double) = copy(pitchSemitones = semitones)
    fun withLength(scale: Double) = copy(lengthScale = scale)

    fun setMoraPitch(index: Int, semitones: Double): VoiceEdit =
        copy(moraPitch = if (semitones == 0.0) moraPitch - index else moraPitch + (index to semitones))

    fun setMoraLength(index: Int, scale: Double): VoiceEdit =
        copy(moraLength = if (scale == 1.0) moraLength - index else moraLength + (index to scale))

    companion object {
        val NONE = VoiceEdit()
    }
}