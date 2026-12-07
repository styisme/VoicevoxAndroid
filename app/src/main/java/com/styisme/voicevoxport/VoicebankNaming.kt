package com.styisme.voicevoxport

/**
 * 导入声库时的文件名处理（0.31.0）。
 *
 * 单独抽出来是因为这里是**唯一**一段不碰 Android API 的逻辑，可以在 JVM 单测里跑：
 * 文件名要来自 `content://` 的 `DISPLAY_NAME`，而那玩意儿什么都可能有——
 * 中文名、带路径的 `primary:Download/x.vvm`、没有后缀的 `document`、甚至只有个空串。
 * 落到磁盘前必须收拾干净，否则要么被当成别的文件，要么直接抛 `FileNotFoundException`。
 */
object VoicebankNaming {

    /** 声库后缀：CORE 只认这个。 */
    const val EXTENSION = ".vvm"

    /** 文件名主体的长度上限。太长的中文名在某些文件系统上会超 255 字节。 */
    private const val MAX_BASE = 64

    /** 各平台文件系统的保留字符；斜杠和反斜杠必须先干掉，否则会跑出目录。 */
    private const val ILLEGAL = "/\\:*?\"<>|"

    /**
     * 把 provider 给的名字收拾成一个能落盘的 `.vvm` 文件名。
     *
     * @param rawName `DISPLAY_NAME` 或 URI 末段，可能为 null
     * @param fallbackStamp 原名收拾完为空时用的时间戳（传入而不是取 `System.currentTimeMillis()`，便于测试）
     */
    fun normalize(rawName: String?, fallbackStamp: Long = 0L): String {
        // provider 有时把整条路径塞进 DISPLAY_NAME（`primary:Download/a.vvm`）
        val raw = rawName.orEmpty()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .substringAfterLast(':')
            .trim()

        val cleaned = buildString {
            raw.forEach { ch ->
                when {
                    ch == '/' || ch == '\\' || ch in ILLEGAL -> append('_')
                    ch.code < 0x20 -> append('_')
                    else -> append(ch)
                }
            }
        }.trim()

        // 去掉真正的 .vvm 后缀（大小写不敏感），剩下的才是名字主体
        val base = if (cleaned.endsWith(EXTENSION, ignoreCase = true)) {
            cleaned.dropLast(EXTENSION.length)
        } else {
            cleaned
        }.trim().trimEnd('.')

        if (base.isEmpty()) return "voicebank-$fallbackStamp$EXTENSION"

        // 只截主体，后缀一定留着 —— 截断了名字还能靠后缀认出它是声库
        val head = if (base.length > MAX_BASE) base.take(MAX_BASE) else base
        return head + EXTENSION
    }

    /**
     * 这个名字是否与内置/官方声库重名。
     *
     * 官方包（`0.vvm` 等）一旦被自定义声库覆盖，引擎下次启动会因为文件里的 model id 变了
     * 而和内置 `s0.vvm` 的 id 冲突；目录表也会把用户的文件当成「官方包已安装」。
     * 所以这类名字一律拒绝，让用户改个名再导。
     */
    fun isReserved(name: String, reserved: Collection<String>): Boolean =
        reserved.any { it.equals(name, ignoreCase = true) }
}
