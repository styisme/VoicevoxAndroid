package com.styisme.voicevoxport

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 钢琴卷帘（0.14.0，参照 OpenUtau 手机端的布局：左侧键盘、横向时间轴、音符块上直接写歌词）。
 *
 * 交互（单指，触屏优先）：
 * - 空白处按下拖动 = 平移画布；抬起时没怎么动 = 在该格新建音符；
 * - 音符上按下拖动 = 移动（横向改起点、纵向改音高）；按在音符右边缘拖动 = 改时长；
 * - 音符上长按 = 交给 Activity 弹编辑/删除对话框。
 *
 * 不做多指缩放：手机上捏合会和滚动打架，缩放放在顶部的「放大/缩小」按钮里。
 */
class PianoRollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    interface Listener {
        fun onEmptyTap(tick: Int, tone: Int)
        fun onNoteLongPress(index: Int)
        fun onNoteSelected(index: Int)
        fun onScoreChanged()

        /** 调音铅笔：在 [tick] 处把音高偏移改成 [semitone]（相对该处音符的音高）。 */
        fun onPitchEdited(tick: Int, semitone: Double)

        /** 力度铅笔（0.26.0）：在 [tick] 处把音量倍率改成 [gain]（1.0 = 原样）。 */
        fun onVolumeEdited(tick: Int, gain: Double)

        /** 一次「可回退的编辑」要开始了（按下音符、开始画曲线、橡皮擦…）；Activity 在这里压撤销栈。 */
        fun onEditBegin()

        /** 双击音符：快速打开编辑框（比长按 500ms 快）。 */
        fun onNoteDoubleTap(index: Int)

        /** 橡皮擦：删除这些下标（已按降序排好，可以安全 removeAt）。 */
        fun onNotesErased(indices: List<Int>)

        /** 选区变了（数量），Activity 用来更新状态栏/按钮可用性。 */
        fun onSelectionChanged(count: Int)
    }

    /** 编辑工具（0.26.0，对齐 OpenUtau 手机端的「选择/框选/铅笔/橡皮/曲线」）。 */
    enum class Tool { SELECT, BOX, PEN, ERASE, PITCH, VOLUME }

    /** 卷帘底部渲染波形的一条：某段 tick 对应的峰值。 */
    data class WaveChunk(val startTick: Int, val endTick: Int, val peaks: FloatArray)

    var listener: Listener? = null

    /** 乐谱数据由 Activity 持有，这里只引用。 */
    var score: SongScore = SongScore()
        set(value) {
            field = value
            invalidate()
        }

    /** 多选集合（0.26.0）。下标指向 `score.notes`，拖动/移调/删除都作用于整组。 */
    private val selected = linkedSetOf<Int>()

    /** 主选中（最后一次点到的那个）。为了兼容旧调用，赋值等价于「只选这一个」。 */
    var selectedIndex: Int
        get() = selected.lastOrNull() ?: -1
        set(value) {
            selected.clear()
            if (value >= 0) selected.add(value)
            invalidate()
            listener?.onSelectionChanged(selected.size)
        }

    val selectedCount: Int get() = selected.size

    fun selectedNoteIndices(): List<Int> = selected.toList()

    fun clearSelection() {
        if (selected.isEmpty()) return
        selected.clear()
        invalidate()
        listener?.onSelectionChanged(0)
    }

    /** 选中一组（框选/粘贴后用）。 */
    fun selectNotes(indices: Collection<Int>) {
        selected.clear()
        selected.addAll(indices.filter { it in score.notes.indices })
        invalidate()
        listener?.onSelectionChanged(selected.size)
    }

    /**
     * 当前工具（0.26.0）。默认「选择」：点音符选中、空白拖动平移、空白轻点无动作。
     */
    var tool: Tool = Tool.SELECT
        set(value) {
            field = value
            invalidate()
        }

    /** 兼容旧代码：调音模式 == 工具切到 PITCH。 */
    var pitchMode: Boolean
        get() = tool == Tool.PITCH
        set(value) {
            tool = if (value) Tool.PITCH else Tool.SELECT
        }

    /**
     * 吸附网格的分母：8 = 八分音符、16 = 十六分、4 = 四分、0 = 不吸附。
     * 拖动/新建/改时长都按它对齐（OpenUtau 的「磁铁」）。
     */
    var snapDiv: Int = 8
        set(value) {
            field = value.coerceIn(0, 64)
            invalidate()
        }

    /** 新建音符用的时值（tick）：默认半拍，按当前网格向上取整。 */
    fun defaultDuration(): Int {
        val grid = snapTicks()
        val half = (score.tpq / 2).coerceAtLeast(1)
        return ((half + grid / 2) / grid) * grid
    }

    /** 底部渲染波形（0.26.0）：播放时把已合成段的峰值画出来，段落间是否对齐一眼可见。 */
    var renderWaves: List<WaveChunk> = emptyList()
        set(value) { field = value; invalidate() }

    /**
     * 曲线工具的取值范围提示：PITCH 是 ±12 半音，VOLUME 是 0..2 倍。
     */
    var curveHint: String = ""
        set(value) { field = value; invalidate() }

    /** 音频轨的波形块：长度（tick）、峰值（0..1）、标签；空/0 表示当前不是音频轨。 */
    var audioClipTicks: Int = 0
        set(value) { field = value; invalidate() }
    var audioPeaks: FloatArray = FloatArray(0)
        set(value) { field = value; invalidate() }
    var audioLabel: String = ""
        set(value) { field = value; invalidate() }

    /**
     * 播放头位置（tick），< 0 表示不显示。
     *
     * 0.23.0 起带**播放跟进**：给一个 tick 就顺手把画布滚到能看见它的地方，
     * 不然 59 秒的歌播到第 20 秒就得一直手动往右推。
     */
    var playheadTick: Int = -1
        set(value) {
            field = value
            if (value >= 0) ensurePlayheadVisible(value)
            invalidate()
        }

    /**
     * 播放跟进开关（菜单「跟随播放」）。默认开。
     *
     * 用户自己拖动画布后 [FOLLOW_GRACE_MS] 内不抢滚动——边听边看别处的音符是常见操作，
     * 一拖就被拽回播放头会很难用。
     */
    var followPlayhead: Boolean = true

    /** 最近一次用户手动平移/缩放的时间，用来给跟进留一段「别抢」的窗口。 */
    private var lastUserScrollAt = 0L

    // 视图参数
    private var beatWidth = 96f      // 一拍（= tpq tick）的像素宽
    /**
     * 一个半音的行高（可缩放）。
     *
     * 旧版固定 34dp、音域锁死 24..108：一屏只能看到 16 个半音左右，画和声走向时非常局促。
     * 现在默认 22dp（同样屏幕高度能看到 25 个半音），支持双指纵向捏合 / 菜单里的纵向缩放，
     * 最小 9dp（能一眼看完整音域）、最大 64dp（精修单个音的弯音）。
     */
    private var keyHeight = dp(22f)
    private var offsetX = 0f         // 已滚动的 tick（像素换算后的）
    private var offsetTone = 84f     // 视口最上方那一行的音号（带小数 → 滚动是连续的，不再整行跳）
    private val lowTone = 0          // MIDI 全音域，实际可视范围由 keyHeight 决定
    private val highTone = 127
    private val keyboardWidth = dp(46f)

    private val notePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(12f)
        typeface = Typeface.DEFAULT_BOLD
    }
    private val gridPaint = Paint().apply { strokeWidth = 1f }
    private val barPaint = Paint().apply { strokeWidth = dp(1.5f) }
    private val playheadPaint = Paint().apply { strokeWidth = dp(2f) }
    private val pitchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = dp(2f)
        style = Paint.Style.STROKE
    }
    private val pitchDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    // 0.38.0：改从主题取色而不是直接读 @color/md_*。
    // 直接读资源只能拿到「随包绿色基线」，深色模式勉强能靠 values-night 跟上，
    // 但动态取色是运行时套一层主题覆盖、不会改资源本身——那样琴键和音符会留在绿色，
    // 和周围卡片不是一个色系。走 attr 则两条路径都对。
    private fun attrColor(attr: Int, fallback: Int): Int {
        val value = android.util.TypedValue()
        return if (context.theme.resolveAttribute(attr, value, true)) value.data
        else ContextCompat.getColor(context, fallback)
    }

    // nonTransitiveRClass 开着，主题属性不在本模块的 R 里，得从 appcompat 拿
    private val primary by lazy { attrColor(androidx.appcompat.R.attr.colorPrimary, R.color.md_primary) }
    /** 力度曲线用的颜色（和音高曲线区分开）。 */
    private val volumeColor by lazy { attrColor(com.google.android.material.R.attr.colorTertiary, R.color.md_tertiary) }
    private val primaryContainer by lazy {
        attrColor(com.google.android.material.R.attr.colorPrimaryContainer, R.color.md_primary_container)
    }
    private val onPrimaryContainer by lazy {
        attrColor(com.google.android.material.R.attr.colorOnPrimaryContainer, R.color.md_on_primary_container)
    }
    private val surfaceVariant by lazy {
        attrColor(com.google.android.material.R.attr.colorSurfaceVariant, R.color.md_surface_variant)
    }
    private val outline by lazy { attrColor(com.google.android.material.R.attr.colorOutline, R.color.md_outline) }
    private val surface by lazy { attrColor(com.google.android.material.R.attr.colorSurface, R.color.md_surface) }
    private val onPrimary by lazy {
        attrColor(com.google.android.material.R.attr.colorOnPrimary, R.color.md_on_primary)
    }
    private val onSurface by lazy {
        attrColor(com.google.android.material.R.attr.colorOnSurface, R.color.md_on_surface)
    }
    private val onSurfaceVariant by lazy {
        attrColor(com.google.android.material.R.attr.colorOnSurfaceVariant, R.color.md_on_surface_variant)
    }

    init {
        setBackgroundColor(surface)
        // 文字画笔默认跟着 onSurface，深色/动态取色下都不是硬编码的黑
        textPaint.color = onSurface
    }

    // ------------------------------------------------------------------
    // 绘制
    // ------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        drawRows(canvas)
        drawGrid(canvas)
        drawAudioClip(canvas)
        drawNotes(canvas)
        drawPitchCurve(canvas)
        drawVolumeCurve(canvas)
        drawWaveStrip(canvas)
        drawKeyboard(canvas)
        drawSelectionBox(canvas)
        drawPlayhead(canvas)
    }

    private fun drawRows(canvas: Canvas) {
        val rows = (height / keyHeight).toInt() + 2
        val base = kotlin.math.floor(offsetTone).toInt()
        for (row in 0..rows) {
            val tone = base - row
            if (tone < lowTone || tone > highTone) continue
            val top = (offsetTone - tone) * keyHeight
            // C 行（tone % 12 == 0）底色略深，方便数行
            val black = isBlackKey(tone)
            notePaint.color = when {
                black -> adjustAlpha(surfaceVariant, 0.55f)
                tone % 12 == 0 -> adjustAlpha(surfaceVariant, 0.35f)
                else -> surface
            }
            canvas.drawRect(keyboardWidth, top, width.toFloat(), top + keyHeight, notePaint)
        }
    }

    private fun drawGrid(canvas: Canvas) {
        val pxPerTick = beatWidth / score.tpq
        val startTick = (offsetX / pxPerTick).toInt()
        val endTick = ((offsetX + width) / pxPerTick).toInt() + 1
        val quarter = score.tpq
        var tick = (startTick / quarter) * quarter
        while (tick <= endTick) {
            val x = keyboardWidth + tick * pxPerTick - offsetX
            val isBar = (tick / quarter) % 4 == 0
            gridPaint.color = if (isBar) outline else adjustAlpha(outline, 0.45f)
            canvas.drawLine(x, 0f, x, height.toFloat(), if (isBar) barPaint else gridPaint)
            tick += quarter
        }
    }

    private fun drawNotes(canvas: Canvas) {
        val pxPerTick = beatWidth / score.tpq
        // 「+」延音的音高不生效（它只是把前一个音拉长），所以一律画在**前一个非延音音符**的行上：
        // 用户把它拖到别的音高时，看上去也会立刻跳回前音那行，不会被误解成「变调了」。
        var carrier: SongNote? = null
        score.notes.forEachIndexed { index, note ->
            val continuation = note.isContinuation
            val tone = if (continuation) (carrier?.tone ?: note.tone) else note.tone
            if (!continuation) carrier = note
            val x = keyboardWidth + note.position * pxPerTick - offsetX
            val w = note.duration * pxPerTick
            if (x + w < keyboardWidth || x > width) return@forEachIndexed
            val top = (offsetTone - tone) * keyHeight
            if (top < -keyHeight || top > height) return@forEachIndexed
            val rect = RectF(x + 1f, top + 2f, x + w - 1f, top + keyHeight - 2f)
            val selected = index in this@PianoRollView.selected
            if (continuation) {
                // 延音：灰底 + 虚线边框，左边缘切平，看得出「接着上一个音」
                notePaint.style = Paint.Style.FILL
                notePaint.color = if (selected) primary else surfaceVariant
                canvas.drawRoundRect(rect, dp(4f), dp(4f), notePaint)
                notePaint.style = Paint.Style.STROKE
                notePaint.strokeWidth = dp(1f)
                notePaint.pathEffect = DashPathEffect(floatArrayOf(dp(3f), dp(2f)), 0f)
                notePaint.color = if (selected) onPrimary else outline
                canvas.drawRoundRect(rect, dp(4f), dp(4f), notePaint)
                notePaint.pathEffect = null
                notePaint.style = Paint.Style.FILL
            } else {
                notePaint.color = if (selected) primary else primaryContainer
                canvas.drawRoundRect(rect, dp(4f), dp(4f), notePaint)
            }
            // 颤音音标记一个「~」角标，否则看不出来它和普通音的区别
            if (note.vibratoDepth != 0.0 && w > dp(22f)) {
                textPaint.color = if (selected) onPrimary else onPrimaryContainer
                textPaint.textSize = dp(9f)
                canvas.drawText("~", rect.left + dp(3f), rect.top + dp(10f), textPaint)
            }
            // 歌词：假名很短，一格内放得下；太窄就省略
            if (w > dp(14f)) {
                textPaint.color = when {
                    selected -> onPrimary
                    continuation -> outline
                    else -> onPrimaryContainer
                }
                textPaint.textSize = min(dp(13f), keyHeight - dp(10f))
                val label = if (continuation) "＋" else note.lyric.ifEmpty { "ー" }
                val textWidth = textPaint.measureText(label)
                canvas.drawText(label, rect.centerX() - textWidth / 2, rect.centerY() + textPaint.textSize / 3, textPaint)
            }
        }
    }

    /** 音频轨画成一个「音频块」：底色 + 512 点峰值波形 + 名字。 */
    private fun drawAudioClip(canvas: Canvas) {
        if (audioClipTicks <= 0) return
        val pxPerTick = beatWidth / score.tpq
        val left = keyboardWidth + 0f * pxPerTick - offsetX
        val right = keyboardWidth + audioClipTicks * pxPerTick - offsetX
        if (right < keyboardWidth || left > width) return
        val top = dp(8f)
        val bottom = top + dp(64f)
        notePaint.color = adjustAlpha(primaryContainer, 0.9f)
        canvas.drawRoundRect(RectF(maxOf(left, keyboardWidth), top, minOf(right, width.toFloat()), bottom), dp(6f), dp(6f), notePaint)

        val peaks = audioPeaks
        if (peaks.isNotEmpty()) {
            pitchPaint.color = primary
            val clipFrom = maxOf(left, keyboardWidth)
            val clipTo = minOf(right, width.toFloat())
            val centerY = (top + bottom) / 2
            val half = (bottom - top) / 2 - dp(4f)
            var x = clipFrom
            while (x <= clipTo) {
                val ratio = ((x - left) / (right - left)).coerceIn(0f, 1f)
                val peak = peaks[(ratio * (peaks.size - 1)).toInt()]
                canvas.drawLine(x, centerY - peak * half, x, centerY + peak * half, pitchPaint)
                x += dp(2f)
            }
        }
        textPaint.color = onPrimaryContainer
        textPaint.textSize = dp(12f)
        canvas.drawText(audioLabel, maxOf(left, keyboardWidth) + dp(6f), top + dp(16f), textPaint)
    }

    /**
     * 画调音曲线。按 6px 采样折线：曲线本身是线性插值的，采样到 6px 已经看不出折角，
     * 而按帧采样（10.7ms）反而会在长歌上画出几万个点。
     */
    private fun drawPitchCurve(canvas: Canvas) {
        val score = this.score
        if (score.pitchEdit.isEmpty()) return
        val pxPerTick = beatWidth / score.tpq
        pitchPaint.color = primary
        pitchDotPaint.color = primary
        score.notes.forEach { note ->
            val left = keyboardWidth + note.position * pxPerTick - offsetX
            val right = keyboardWidth + (note.position + note.duration) * pxPerTick - offsetX
            if (right < keyboardWidth || left > width) return@forEach
            var previousX = 0f
            var previousY = 0f
            var first = true
            val from = maxOf(left, keyboardWidth)
            val to = minOf(right, width.toFloat())
            var x = from
            while (x <= to) {
                val tick = ((x - keyboardWidth + offsetX) / pxPerTick).roundToInt()
                val semitone = score.semitoneAt(tick)
                val y = (offsetTone.toFloat() - (note.tone + semitone).toFloat()) * keyHeight
                if (!first) canvas.drawLine(previousX, previousY, x, y, pitchPaint)
                previousX = x
                previousY = y
                first = false
                x += dp(6f)
            }
        }
        score.pitchEdit.forEach { point ->
            val x = keyboardWidth + point.position * pxPerTick - offsetX
            if (x < keyboardWidth || x > width) return@forEach
            val note = score.noteAt(point.position)
            val tone = ((note?.tone ?: 60) + point.semitone).toFloat()
            val y = (offsetTone.toFloat() - tone) * keyHeight
            canvas.drawCircle(x, y, dp(3f), pitchDotPaint)
        }
    }

    /**
     * 力度曲线（0.26.0）：画在音符中线上，越高越响。纵向范围 0..2 倍，中线 = 1.0。
     * 用和调音曲线不同的颜色，两条曲线同时开也分得清。
     */
    private fun drawVolumeCurve(canvas: Canvas) {
        val score = this.score
        if (score.volumeEdit.isEmpty()) return
        val pxPerTick = beatWidth / score.tpq
        val sorted = score.volumeEdit.sortedBy { it.position }
        pitchPaint.color = volumeColor
        pitchDotPaint.color = volumeColor
        var previousX = 0f
        var previousY = 0f
        var first = true
        var x = keyboardWidth
        val step = dp(6f)
        while (x <= width) {
            val tick = ((x - keyboardWidth + offsetX) / pxPerTick).roundToInt()
            val note = score.noteAt(tick)
            if (note == null) {
                // 音符之间的空隙不连线，避免把整首画成一条横贯的线
                first = true
                x += step
                continue
            }
            // 每个音符从它的中线起算：+1 倍 → 高一行，-1 倍 → 低一行
            val center = (offsetTone - note.tone) * keyHeight + keyHeight / 2
            val y = center - (score.volumeAt(tick).toFloat() - 1f) * keyHeight
            if (!first) canvas.drawLine(previousX, previousY, x, y, pitchPaint)
            previousX = x
            previousY = y
            first = false
            x += step
        }
        sorted.forEach { point ->
            val px = keyboardWidth + point.position * pxPerTick - offsetX
            if (px < keyboardWidth || px > width) return@forEach
            val note = score.noteAt(point.position) ?: return@forEach
            val y = (offsetTone - note.tone) * keyHeight + keyHeight / 2 -
                ((point.gain.toFloat() - 1f) * keyHeight)
            canvas.drawCircle(px, y, dp(3f), pitchDotPaint)
        }
    }

    /**
     * 渲染波形条（0.26.0）：贴着卷帘底边一条半透明的波形。
     * 只画已渲染过的段，所以边渲染边播时它会从左边一截截长出来。
     */
    private fun drawWaveStrip(canvas: Canvas) {
        val waves = renderWaves
        if (waves.isEmpty()) return
        val pxPerTick = beatWidth / score.tpq.coerceAtLeast(1)
        val strip = dp(26f)
        val top = height - strip
        notePaint.color = adjustAlpha(surface, 0.72f)
        canvas.drawRect(keyboardWidth, top, width.toFloat(), height.toFloat(), notePaint)
        pitchPaint.color = adjustAlpha(primary, 0.75f)
        val center = top + strip / 2
        val half = strip / 2 - dp(2f)
        waves.forEach { chunk ->
            val left = keyboardWidth + chunk.startTick * pxPerTick - offsetX
            val right = keyboardWidth + chunk.endTick * pxPerTick - offsetX
            if (right < keyboardWidth || left > width) return@forEach
            val peaks = chunk.peaks
            if (peaks.isEmpty()) return@forEach
            var x = maxOf(left, keyboardWidth)
            val to = minOf(right, width.toFloat())
            val span = (right - left).coerceAtLeast(1f)
            while (x <= to) {
                val ratio = ((x - left) / span).coerceIn(0f, 1f)
                val peak = peaks[(ratio * (peaks.size - 1)).toInt()]
                canvas.drawLine(x, center - peak * half, x, center + peak * half, pitchPaint)
                x += dp(1.5f)
            }
        }
    }

    /** 框选矩形（只在手指还按着时存在）。 */
    private fun drawSelectionBox(canvas: Canvas) {
        if (!boxSelecting) return
        val rect = RectF(
            minOf(boxStartX, boxEndX),
            minOf(boxStartY, boxEndY),
            maxOf(boxStartX, boxEndX),
            maxOf(boxStartY, boxEndY),
        )
        pitchPaint.color = adjustAlpha(primary, 0.16f)
        canvas.drawRect(rect, pitchPaint)
        pitchPaint.color = primary
        canvas.drawRect(rect, pitchPaint)
    }

    private fun drawKeyboard(canvas: Canvas) {
        val rows = (height / keyHeight).toInt() + 2
        val base = kotlin.math.floor(offsetTone).toInt()
        for (row in 0..rows) {
            val tone = base - row
            if (tone < lowTone || tone > highTone) continue
            val top = (offsetTone - tone) * keyHeight
            val black = isBlackKey(tone)
            // 钢琴键的「黑白」只表示音级，颜色本身仍取主题：
            // 黑键用 outline、白键用 surfaceVariant，动态取色开启时整排键跟着系统色走
            notePaint.color = if (black) outline else surfaceVariant
            canvas.drawRect(0f, top, keyboardWidth - dp(2f), top + keyHeight, notePaint)
            // C4 / C5 之类的行标注一下八度，便于对音
            if (tone % 12 == 0) {
                textPaint.color = onSurfaceVariant
                textPaint.textSize = dp(9f)
                canvas.drawText("C${tone / 12 - 1}", dp(3f), top + keyHeight / 2 + dp(3f), textPaint)
            }
        }
    }

    private fun drawPlayhead(canvas: Canvas) {
        if (playheadTick < 0) return
        val pxPerTick = beatWidth / score.tpq
        val x = keyboardWidth + playheadTick * pxPerTick - offsetX
        if (x < keyboardWidth || x > width) return
        playheadPaint.color = primary
        canvas.drawLine(x, 0f, x, height.toFloat(), playheadPaint)
    }

    // ------------------------------------------------------------------
    // 触摸
    // ------------------------------------------------------------------

    private var mode = Mode.NONE
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragIndex = -1
    private var dragOriginPosition = 0
    private var dragOriginDuration = 0
    private var dragOriginTone = 0

    /** 按下时整组选中的原始位置/音高（多选拖动靠它算增量）。index → [position, tone]。 */
    private val dragOrigins = mutableMapOf<Int, IntArray>()

    private var dragging = false

    /** 双击检测：上一次抬手的时间与音符下标。 */
    private var lastTapAt = 0L
    private var lastTapIndex = -1

    /** 框选矩形（视图坐标）。 */
    private var boxSelecting = false
    private var boxStartX = 0f
    private var boxStartY = 0f
    private var boxEndX = 0f
    private var boxEndY = 0f

    private val longPressRunnable = Runnable {
        if (dragIndex >= 0 && !dragging) {
            listener?.onNoteLongPress(dragIndex)
            mode = Mode.NONE
        }
    }

    private enum class Mode { NONE, SCROLL, MOVE, RESIZE, CURVE, ERASE, BOX }

    /** 吸附到当前网格。`snapDiv == 0` 时原样返回。 */
    fun snapTick(tick: Int): Int {
        val grid = snapTicks()
        if (grid <= 1) return tick.coerceAtLeast(0)
        return ((tick + grid / 2) / grid) * grid
    }

    private fun snapTicks(): Int =
        if (snapDiv <= 0) 1 else (score.tpq / snapDiv).coerceAtLeast(1)

    /** 双指捏合：两个方向分别缩放（横向 = 拍宽，纵向 = 行高）。 */
    private var pinchSpanX = 0f
    private var pinchSpanY = 0f

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    removeCallbacks(longPressRunnable)
                    pinchSpanX = spanX(event)
                    pinchSpanY = spanY(event)
                    mode = Mode.NONE
                    boxSelecting = false
                    dragIndex = -1
                    invalidate()
                    return true
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                pinchSpanX = 0f
                pinchSpanY = 0f
            }
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                lastX = event.x
                lastY = event.y
                dragging = false
                when (tool) {
                    Tool.PITCH, Tool.VOLUME -> {
                        // 一笔 = 一个撤销步：Activity 在这里拍快照，后续每帧改动都归到这一步
                        listener?.onEditBegin()
                        mode = Mode.CURVE
                        paintCurve(event.x, event.y)
                        return true
                    }
                    Tool.ERASE -> {
                        listener?.onEditBegin()
                        mode = Mode.ERASE
                        eraseUnder(event.x, event.y)
                        return true
                    }
                    else -> Unit
                }
                val index = hitNote(event.x, event.y)
                if (index < 0) {
                    if (tool == Tool.BOX) {
                        mode = Mode.BOX
                        boxSelecting = true
                        boxStartX = event.x
                        boxStartY = event.y
                        boxEndX = event.x
                        boxEndY = event.y
                        // 从空白处起框：旧选区先清掉，拖动过程中实时更新
                        selected.clear()
                        listener?.onSelectionChanged(0)
                        invalidate()
                        return true
                    }
                    mode = Mode.SCROLL
                    return true
                }
                // 点在已选中的音符上 → 保留整组；否则改成只选它
                if (index !in selected) {
                    selected.clear()
                    selected.add(index)
                    listener?.onSelectionChanged(selected.size)
                }
                dragIndex = index
                listener?.onNoteSelected(index)
                // 快照必须在按下时拍：等拖完再拍，撤销回去还是拖完的样子
                listener?.onEditBegin()
                dragOrigins.clear()
                selected.forEach { i ->
                    score.notes.getOrNull(i)?.let { dragOrigins[i] = intArrayOf(it.position, it.tone) }
                }
                score.notes.getOrNull(index)?.let {
                    dragOriginPosition = it.position
                    dragOriginDuration = it.duration
                    dragOriginTone = it.tone
                }
                mode = if (selected.size == 1 && isNearRightEdge(index, event.x)) Mode.RESIZE else Mode.MOVE
                postDelayed(longPressRunnable, 500)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2 && pinchSpanX > 1f) {
                    val nextX = spanX(event)
                    val nextY = spanY(event)
                    // 只有某个方向变了 3% 以上才动，避免手指抖动同时改两个轴
                    val minSpan = dp(24f)
                    if (nextX > minSpan && pinchSpanX > minSpan &&
                        Math.abs(nextX / pinchSpanX - 1f) > 0.03f
                    ) {
                        zoom(nextX / pinchSpanX)
                    }
                    if (nextY > minSpan && pinchSpanY > minSpan &&
                        Math.abs(nextY / pinchSpanY - 1f) > 0.03f
                    ) {
                        zoomVertical(nextY / pinchSpanY)
                    }
                    pinchSpanX = nextX
                    pinchSpanY = nextY
                    return true
                }
                val dx = event.x - lastX
                val dy = event.y - lastY
                if (Math.abs(event.x - downX) > dp(6f) || Math.abs(event.y - downY) > dp(6f)) {
                    dragging = true
                    removeCallbacks(longPressRunnable)
                }
                when (mode) {
                    Mode.SCROLL -> {
                        offsetX -= dx
                        offsetTone += dy / keyHeight
                        lastUserScrollAt = SystemClock.uptimeMillis()
                        clampScroll()
                        invalidate()
                    }
                    // 位移从按下点算起（不是每帧增量），吸附才对得准
                    Mode.MOVE -> dragSelection(event.x - downX, event.y - downY)
                    Mode.RESIZE -> dragIndex.takeIf { it >= 0 }?.let { resizeNote(it, event.x - downX) }
                    Mode.CURVE -> paintCurve(event.x, event.y)
                    Mode.ERASE -> eraseUnder(event.x, event.y)
                    Mode.BOX -> {
                        boxEndX = event.x
                        boxEndY = event.y
                        applyBoxSelection()
                    }
                    Mode.NONE -> Unit
                }
                lastX = event.x
                lastY = event.y
                return true
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPressRunnable)
                // 轻点音符：两次同音符、间隔 <300ms 算双击
                if (!dragging && (mode == Mode.MOVE || mode == Mode.RESIZE) && dragIndex >= 0) {
                    val now = SystemClock.uptimeMillis()
                    if (now - lastTapAt < 300L && lastTapIndex == dragIndex) {
                        lastTapAt = 0L
                        lastTapIndex = -1
                        listener?.onNoteDoubleTap(dragIndex)
                    } else {
                        lastTapAt = now
                        lastTapIndex = dragIndex
                    }
                }
                if (mode == Mode.BOX) {
                    boxSelecting = false
                    val moved = Math.abs(boxEndX - boxStartX) > dp(6f) ||
                        Math.abs(boxEndY - boxStartY) > dp(6f)
                    if (!moved) clearSelection() else listener?.onSelectionChanged(selected.size)
                    invalidate()
                }
                // 只有「音符」工具下，轻点空白才新建音符；选择/框选工具下轻点空白是取消选择
                if (mode == Mode.SCROLL && !dragging) {
                    if (tool == Tool.PEN) {
                        val tick = xToTick(event.x)
                        val tone = yToTone(event.y)
                        if (tick >= 0 && tone in lowTone..highTone) listener?.onEmptyTap(snapTick(tick), tone)
                    } else if (tool == Tool.SELECT) {
                        clearSelection()
                    }
                }
                pinchSpanX = 0f
                pinchSpanY = 0f
                if (dragging && (mode == Mode.MOVE || mode == Mode.RESIZE)) listener?.onScoreChanged()
                if (mode == Mode.CURVE || mode == Mode.ERASE) listener?.onScoreChanged()
                mode = Mode.NONE
                dragIndex = -1
                dragOrigins.clear()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPressRunnable)
                boxSelecting = false
                mode = Mode.NONE
                dragIndex = -1
                dragOrigins.clear()
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    /**
     * 曲线铅笔（音高 / 力度共用）。横向按吸附网格取桶，纵向换算成数值：
     * - 音高：相对该处音符偏移多少半音（±12）；
     * - 力度：相对音符中线多少个行高（0..2 倍）。
     */
    private fun paintCurve(x: Float, y: Float) {
        val score = this.score
        val step = when {
            snapDiv > 0 -> snapTicks()
            else -> (score.tpq / 16).coerceAtLeast(1)
        }
        val tick = (xToTick(x) / step) * step
        val note = score.noteAt(tick) ?: return
        if (tool == Tool.VOLUME) {
            val center = (offsetTone - note.tone) * keyHeight + keyHeight / 2
            val gain = 1.0 + (center - y) / keyHeight
            listener?.onVolumeEdited(tick, (Math.round(gain * 100) / 100.0).coerceIn(0.0, 2.0))
        } else {
            val toneF = offsetTone - y / keyHeight
            val semitone = ((toneF - note.tone) * 10).roundToInt() / 10.0
            if (semitone < -12.0 || semitone > 12.0) return
            listener?.onPitchEdited(tick, semitone.coerceIn(-12.0, 12.0))
        }
        invalidate()
    }

    /** 橡皮：手指划到哪个音符就删哪个。 */
    private fun eraseUnder(x: Float, y: Float) {
        val index = hitNote(x, y)
        if (index < 0) return
        listener?.onNotesErased(listOf(index))
        invalidate()
    }

    /** 整组拖动：以主音符为基准吸附，其余音符跟着同一个增量（保留相对节奏）。 */
    private fun dragSelection(dxTotal: Float, dyTotal: Float) {
        val primaryOrigin = dragOrigins[dragIndex] ?: return
        val pxPerTick = beatWidth / score.tpq
        val rawTicks = (dxTotal / pxPerTick).roundToInt()
        val toneDelta = (-dyTotal / keyHeight).roundToInt()
        var tickDelta = rawTicks
        if (snapDiv > 0) {
            val grid = snapTicks()
            val snapped = ((primaryOrigin[0] + rawTicks + grid / 2) / grid) * grid
            tickDelta = snapped - primaryOrigin[0]
        }
        // 整组一起限位，别让最左的音被单独卡住、相对节奏散掉
        val minPosition = dragOrigins.values.minOf { it[0] }
        tickDelta = tickDelta.coerceAtLeast(-minPosition)
        val minTone = dragOrigins.values.minOf { it[1] }
        val maxTone = dragOrigins.values.maxOf { it[1] }
        val toneShift = toneDelta.coerceIn(lowTone - minTone, highTone - maxTone)
        dragOrigins.forEach { (index, origin) ->
            val note = score.notes.getOrNull(index) ?: return@forEach
            note.position = origin[0] + tickDelta
            note.tone = origin[1] + toneShift
        }
        dragOriginPosition = primaryOrigin[0] + tickDelta
        dragOriginTone = primaryOrigin[1] + toneShift
        invalidate()
    }

    /** 改时长：右边缘拖动，按网格吸附，最少一格。 */
    private fun resizeNote(index: Int, dxTotal: Float) {
        val note = score.notes.getOrNull(index) ?: return
        val pxPerTick = beatWidth / score.tpq
        val raw = (dxTotal / pxPerTick).roundToInt()
        val grid = snapTicks()
        val end = note.position + dragOriginDuration + raw
        val snappedEnd = if (snapDiv > 0) ((end + grid / 2) / grid) * grid else end
        val minDuration = if (snapDiv > 0) grid else (score.tpq / 16).coerceAtLeast(1)
        note.duration = (snappedEnd - note.position).coerceAtLeast(minDuration)
        invalidate()
    }

    /** 框选：和矩形相交的音符都选上（按 tick 区间 + 音高行判定）。 */
    private fun applyBoxSelection() {
        val pxPerTick = beatWidth / score.tpq
        val left = minOf(boxStartX, boxEndX)
        val right = maxOf(boxStartX, boxEndX)
        val top = minOf(boxStartY, boxEndY)
        val bottom = maxOf(boxStartY, boxEndY)
        val fromTick = ((left - keyboardWidth + offsetX) / pxPerTick).toInt()
        val toTick = ((right - keyboardWidth + offsetX) / pxPerTick).toInt()
        val highTone = kotlin.math.ceil(offsetTone - top / keyHeight).toInt()
        val lowToneAt = kotlin.math.floor(offsetTone - bottom / keyHeight).toInt()
        val next = linkedSetOf<Int>()
        score.notes.forEachIndexed { index, note ->
            val noteLeft = note.position
            val noteRight = note.position + note.duration
            if (noteRight >= fromTick && noteLeft <= toTick && note.tone in lowToneAt..highTone) {
                next.add(index)
            }
        }
        if (next != selected) {
            selected.clear()
            selected.addAll(next)
            listener?.onSelectionChanged(selected.size)
            invalidate()
        }
    }

    // ------------------------------------------------------------------
    // 命中测试与坐标
    // ------------------------------------------------------------------

    private fun hitNote(x: Float, y: Float): Int {
        val pxPerTick = beatWidth / score.tpq
        for (index in score.notes.indices.reversed()) {
            val note = score.notes[index]
            val left = keyboardWidth + note.position * pxPerTick - offsetX
            val right = left + note.duration * pxPerTick
            val top = (offsetTone - note.tone) * keyHeight
            if (x in left..right && y >= top && y <= top + keyHeight) return index
        }
        return -1
    }

    private fun isNearRightEdge(index: Int, x: Float): Boolean {
        val note = score.notes.getOrNull(index) ?: return false
        val pxPerTick = beatWidth / score.tpq
        val right = keyboardWidth + (note.position + note.duration) * pxPerTick - offsetX
        return right - x < dp(16f)
    }

    private fun xToTick(x: Float): Int {
        val pxPerTick = beatWidth / score.tpq
        val tick = ((x - keyboardWidth + offsetX) / pxPerTick).roundToInt()
        return tick.coerceAtLeast(0)
    }

    private fun yToTone(y: Float): Int =
        kotlin.math.floor(offsetTone - y / keyHeight).toInt().coerceIn(lowTone, highTone)

    fun tickOfPlayhead(): Int = playheadTick

    /**
     * 视口左侧（键盘右沿）对应的 tick —— 「从当前位置开始播」就是以它为起点。
     *
     * 之所以不用播放头或选中音符：用户滚到某一段再按播放是最自然的意图表达，
     * 而播放头在停播后是 -1，选中音符也不一定存在。
     */
    fun tickAtLeftEdge(): Int = xToTick(keyboardWidth)

    private fun clampScroll() {
        offsetX = offsetX.coerceAtLeast(0f)
        // 上下各留两行的余量：滚到顶/底也不至于让目标音贴边看不见
        val visible = height / keyHeight
        val top = (highTone + 2).toFloat()
        val bottom = (lowTone - 2).toFloat() + visible
        offsetTone = offsetTone.coerceIn(bottom.coerceAtMost(top), top)
    }

    /**
     * 播放跟进：播放头跑出视口就把画布滚过去。
     *
     * 横向用「翻页」而不是「贴边」——越界时把播放头放到视口左侧 25%，
     * 否则每 40ms 只挪几个像素，整首歌画面一直在抖。
     * 纵向跟着当前音符的音高走：主歌副歌音域差得大时，不用手动上下找。
     */
    private fun ensurePlayheadVisible(tick: Int) {
        if (!followPlayhead) return
        if (width <= 0 || height <= 0) return
        if (SystemClock.uptimeMillis() - lastUserScrollAt < FOLLOW_GRACE_MS) return
        val pxPerTick = beatWidth / score.tpq.coerceAtLeast(1)
        val contentWidth = (width - keyboardWidth).coerceAtLeast(dp(1f))
        val margin = dp(24f)
        val x = tick * pxPerTick - offsetX
        if (x > contentWidth - margin || x < 0f) {
            offsetX = (tick * pxPerTick - contentWidth * 0.25f).coerceAtLeast(0f)
        }
        val note = score.noteAt(tick) ?: return
        val top = (offsetTone - note.tone) * keyHeight
        val pad = keyHeight * 1.5f
        if (top < pad || top + keyHeight > height - pad) {
            // 把当前音高挪到视口正中
            offsetTone = note.tone + (height / 2f) / keyHeight - 0.5f
            clampScroll()
        }
    }

    /** 把视口移到某个 tick 附近（播放跟进、导入后定位用）。 */
    fun scrollToTick(tick: Int) {
        val pxPerTick = beatWidth / score.tpq
        offsetX = (tick * pxPerTick - (width - keyboardWidth) / 3f).coerceAtLeast(0f)
        invalidate()
    }

    /**
     * 纵向缩放：以视口中心那个音为锚点加减行高。
     * `factor > 1` 放大（看得少、看得清），`< 1` 缩小（看得多）。
     */
    fun zoomVertical(factor: Float) {
        val anchor = offsetTone - (height / 2f) / keyHeight
        keyHeight = (keyHeight * factor).coerceIn(dp(9f), dp(64f))
        offsetTone = anchor + (height / 2f) / keyHeight
        clampScroll()
        invalidate()
    }

    /** 「一屏装下所有音符」：按当前乐谱的音域自动选行高并居中。 */
    fun fitNotesVertically() {
        val notes = score.notes
        if (notes.isEmpty() || height <= 0) return
        val lowest = notes.minOf { it.tone }
        val highest = notes.maxOf { it.tone }
        val span = (highest - lowest + 3).coerceAtLeast(6)
        keyHeight = (height / span.toFloat()).coerceIn(dp(9f), dp(64f))
        offsetTone = (highest + lowest) / 2f + (height / 2f) / keyHeight
        clampScroll()
        invalidate()
    }

    fun zoom(factor: Float) {
        beatWidth = (beatWidth * factor).coerceIn(dp(32f), dp(320f))
        invalidate()
    }

    private fun spanX(event: MotionEvent): Float =
        Math.abs(event.getX(0) - event.getX(1))

    private fun spanY(event: MotionEvent): Float =
        Math.abs(event.getY(0) - event.getY(1))

    private fun isBlackKey(tone: Int): Boolean = when (tone % 12) {
        1, 3, 6, 8, 10 -> true
        else -> false
    }

    private fun adjustAlpha(color: Int, alpha: Float): Int =
        Color.argb((Color.alpha(color) * alpha).toInt(), Color.red(color), Color.green(color), Color.blue(color))

    private companion object {
        /** 用户手动平移后多久内不抢滚动（和朗读页的 auto_follow 用同一套手感）。 */
        const val FOLLOW_GRACE_MS = 2500L
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
