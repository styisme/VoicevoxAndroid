package com.styisme.voicevoxport

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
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
    }

    var listener: Listener? = null

    /** 乐谱数据由 Activity 持有，这里只引用。 */
    var score: SongScore = SongScore()
        set(value) {
            field = value
            invalidate()
        }

    var selectedIndex: Int = -1
        set(value) {
            field = value
            invalidate()
        }

    /**
     * 调音模式：开启后手指变成铅笔，横向拖动在音符上画音高曲线。
     * 纵向的像素高度决定「相对音符音高升/降多少半音」，范围 ±12。
     */
    var pitchMode: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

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
        color = Color.BLACK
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

    private val primary by lazy { ContextCompat.getColor(context, R.color.md_primary) }
    private val primaryContainer by lazy { ContextCompat.getColor(context, R.color.md_primary_container) }
    private val onPrimaryContainer by lazy { ContextCompat.getColor(context, R.color.md_on_primary_container) }
    private val surfaceVariant by lazy { ContextCompat.getColor(context, R.color.md_surface_variant) }
    private val outline by lazy { ContextCompat.getColor(context, R.color.md_outline) }
    private val surface by lazy { ContextCompat.getColor(context, R.color.md_surface) }

    init {
        setBackgroundColor(surface)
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
        drawKeyboard(canvas)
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
        score.notes.forEachIndexed { index, note ->
            val x = keyboardWidth + note.position * pxPerTick - offsetX
            val w = note.duration * pxPerTick
            if (x + w < keyboardWidth || x > width) return@forEachIndexed
            val top = (offsetTone - note.tone) * keyHeight
            if (top < -keyHeight || top > height) return@forEachIndexed
            val rect = RectF(x + 1f, top + 2f, x + w - 1f, top + keyHeight - 2f)
            val selected = index == selectedIndex
            notePaint.color = if (selected) primary else primaryContainer
            canvas.drawRoundRect(rect, dp(4f), dp(4f), notePaint)
            if (selected) {
                notePaint.color = primary
                canvas.drawRoundRect(rect, dp(4f), dp(4f), notePaint)
            }
            // 歌词：假名很短，一格内放得下；太窄就省略
            if (w > dp(14f)) {
                textPaint.color = if (selected) Color.WHITE else onPrimaryContainer
                textPaint.textSize = min(dp(13f), keyHeight - dp(10f))
                val label = note.lyric.ifEmpty { "ー" }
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

    private fun drawKeyboard(canvas: Canvas) {
        val rows = (height / keyHeight).toInt() + 2
        val base = kotlin.math.floor(offsetTone).toInt()
        for (row in 0..rows) {
            val tone = base - row
            if (tone < lowTone || tone > highTone) continue
            val top = (offsetTone - tone) * keyHeight
            val black = isBlackKey(tone)
            notePaint.color = if (black) 0xFF202020.toInt() else Color.WHITE
            canvas.drawRect(0f, top, keyboardWidth - dp(2f), top + keyHeight, notePaint)
            // C4 / C5 之类的行标注一下八度，便于对音
            if (tone % 12 == 0) {
                textPaint.color = Color.DKGRAY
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
    private var dragging = false
    private val longPressRunnable = Runnable {
        if (dragIndex >= 0 && !dragging) {
            listener?.onNoteLongPress(dragIndex)
            mode = Mode.NONE
        }
    }

    private enum class Mode { NONE, SCROLL, MOVE, RESIZE, PITCH }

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
                    dragIndex = -1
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
                if (pitchMode) {
                    mode = Mode.PITCH
                    paintPitch(event.x, event.y)
                    return true
                }
                val index = hitNote(event.x, event.y)
                dragIndex = index
                mode = when {
                    index < 0 -> Mode.SCROLL
                    isNearRightEdge(index, event.x) -> Mode.RESIZE
                    else -> Mode.MOVE
                }
                if (index >= 0) {
                    selectedIndex = index
                    listener?.onNoteSelected(index)
                    score.notes.getOrNull(index)?.let {
                        dragOriginPosition = it.position
                        dragOriginDuration = it.duration
                        dragOriginTone = it.tone
                    }
                    postDelayed(longPressRunnable, 500)
                }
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
                    Mode.MOVE -> dragIndex.takeIf { it >= 0 }?.let { moveNote(it, dx, dy) }
                    Mode.RESIZE -> dragIndex.takeIf { it >= 0 }?.let { resizeNote(it, dx) }
                    Mode.PITCH -> paintPitch(event.x, event.y)
                    Mode.NONE -> Unit
                }
                lastX = event.x
                lastY = event.y
                return true
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPressRunnable)
                if (mode == Mode.SCROLL && !dragging) {
                    val tick = xToTick(event.x)
                    val tone = yToTone(event.y)
                    if (tick >= 0 && tone in lowTone..highTone) listener?.onEmptyTap(tick, tone)
                }
                pinchSpanX = 0f
                pinchSpanY = 0f
                if (dragging && mode != Mode.SCROLL) listener?.onScoreChanged()
                if (mode == Mode.PITCH) listener?.onScoreChanged()
                mode = Mode.NONE
                dragIndex = -1
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPressRunnable)
                mode = Mode.NONE
                dragIndex = -1
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    /** 铅笔：把一个 1/16 拍的格子设成某个半音偏移（同一格重复画就覆盖）。 */
    private fun paintPitch(x: Float, y: Float) {
        val score = this.score
        val step = (score.tpq / 16).coerceAtLeast(1)
        val tick = (xToTick(x) / step) * step
        val note = score.noteAt(tick) ?: return
        val toneF = offsetTone - y / keyHeight
        val semitone = ((toneF - note.tone) * 10).roundToInt() / 10.0
        if (semitone < -12.0 || semitone > 12.0) return
        listener?.onPitchEdited(tick, semitone.coerceIn(-12.0, 12.0))
        invalidate()
    }

    private fun moveNote(index: Int, dx: Float, dy: Float) {
        val note = score.notes.getOrNull(index) ?: return
        val pxPerTick = beatWidth / score.tpq
        val tickDelta = (dx / pxPerTick).roundToInt()
        val toneDelta = (-dy / keyHeight).roundToInt()
        if (tickDelta != 0) {
            dragOriginPosition += tickDelta
            note.position = dragOriginPosition.coerceAtLeast(0)
            if (dragOriginPosition != note.position) dragOriginPosition = note.position
        }
        if (toneDelta != 0) {
            dragOriginTone += toneDelta
            note.tone = dragOriginTone.coerceIn(lowTone, highTone)
            if (dragOriginTone != note.tone) dragOriginTone = note.tone
        }
        invalidate()
    }

    private fun resizeNote(index: Int, dx: Float) {
        val note = score.notes.getOrNull(index) ?: return
        val pxPerTick = beatWidth / score.tpq
        val delta = (dx / pxPerTick).roundToInt()
        if (delta != 0) {
            dragOriginDuration += delta
            note.duration = dragOriginDuration.coerceAtLeast(score.tpq / 8)
            if (dragOriginDuration != note.duration) dragOriginDuration = note.duration
        }
        invalidate()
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
