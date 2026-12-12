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
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 轨道泳道视图（0.46.0，对齐 OpenUtau 手机端的「每轨一行」）。
 *
 * 钢琴卷帘只负责**当前轨**的音符；这份视图把**所有轨**摊成横向泳道，共享同一条时间轴：
 * - 歌唱轨：一行音符条（按起止 tick 画成小方块，能一眼看出段落疏密）；
 * - 音频轨：一行波形块，可左右拖动改起点（`SongTrack.audioOffsetTicks`），
 *   从此音频不再画在卷帘顶部、也不再和音符挤在同一块画布上；
 * - 左侧 46dp 和卷帘键盘同宽，所以上下两条视图的拍线是对齐的；
 * - 点一行 = 切当前轨，长按 = 开这条轨的设置；横向拖动时把位移交给卷帘，
 *   两个视图的滚动位置因此一直一致。
 *
 * 最多显示 4 行；轨更多时底部提示「还有 N 条」，切轨仍可用顶部轨道条。
 */
class TrackLanesView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    interface Listener {
        /** 点某一行：把这条轨设为当前轨。 */
        fun onSelectTrack(index: Int)

        /** 长按某一行：打开轨道设置。 */
        fun onTrackLongPress(index: Int)

        /** 横向拖动（像素位移，正 = 手指往左，内容要往后走）：交给卷帘平移。 */
        fun onPanBy(dx: Float)

        /** 开始拖音频块：先压一个撤销步。 */
        fun onAudioOffsetBegin(index: Int)

        /** 音频块拖动结束：标脏、刷新轨道条。 */
        fun onAudioOffsetChanged(index: Int)
    }

    var listener: Listener? = null

    var tracks: List<SongTrack> = emptyList()
        set(value) {
            field = value
            activeIndex = activeIndex.coerceIn(0, (value.size - 1).coerceAtLeast(0))
            invalidate()
        }

    var activeIndex: Int = 0
        set(value) {
            field = value
            invalidate()
        }

    var tempo: Double = 120.0
        set(value) {
            field = value
            invalidate()
        }

    var tpq: Int = 480
        set(value) {
            field = value.coerceAtLeast(1)
            invalidate()
        }

    var playheadTick: Int = -1
        set(value) {
            field = value
            invalidate()
        }

    /** 和卷帘共用的横向视口：像素偏移 + 一拍宽度。 */
    private var offsetX = 0f
    private var beatWidth = 96f

    fun setViewport(offsetPx: Float, beatWidthPx: Float) {
        offsetX = offsetPx.coerceAtLeast(0f)
        beatWidth = beatWidthPx
        invalidate()
    }

    private val rowHeight = dp(38f)
    private val inset = dp(46f)
    private val maxRows = 4

    private val surface by lazy { attrColor(com.google.android.material.R.attr.colorSurface, R.color.md_surface) }
    private val surfaceVariant by lazy {
        attrColor(com.google.android.material.R.attr.colorSurfaceVariant, R.color.md_surface_variant)
    }
    private val primary by lazy { attrColor(com.google.android.material.R.attr.colorPrimary, R.color.md_primary) }
    private val primaryContainer by lazy {
        attrColor(com.google.android.material.R.attr.colorPrimaryContainer, R.color.md_primary_container)
    }
    private val onPrimaryContainer by lazy {
        attrColor(com.google.android.material.R.attr.colorOnPrimaryContainer, R.color.md_on_primary_container)
    }
    private val onSurface by lazy {
        attrColor(com.google.android.material.R.attr.colorOnSurface, R.color.md_on_surface)
    }
    private val onSurfaceVariant by lazy {
        attrColor(com.google.android.material.R.attr.colorOnSurfaceVariant, R.color.md_on_surface_variant)
    }
    private val outline by lazy { attrColor(com.google.android.material.R.attr.colorOutline, R.color.md_outline) }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = dp(1f) }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(11f)
        typeface = Typeface.DEFAULT_BOLD
    }

    init {
        setBackgroundColor(surface)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val rows = tracks.size.coerceIn(1, maxRows)
        val height = (rows * rowHeight).toInt()
        setMeasuredDimension(width, height)
    }

    // ------------------------------------------------------------------
    // 绘制
    // ------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (tracks.isEmpty()) {
            textPaint.color = onSurfaceVariant
            textPaint.textSize = dp(12f)
            canvas.drawText("没有轨道", inset + dp(8f), rowHeight / 2 + dp(4f), textPaint)
            return
        }
        val pxPerTick = beatWidth / tpq
        drawGrid(canvas, pxPerTick)
        tracks.take(maxRows).forEachIndexed { index, track ->
            val top = index * rowHeight
            drawRow(canvas, track, index, top, pxPerTick)
        }
        if (tracks.size > maxRows) {
            textPaint.color = onSurfaceVariant
            textPaint.textSize = dp(10f)
            canvas.drawText(
                "还有 ${tracks.size - maxRows} 条轨（用顶部轨道条切换）",
                inset + dp(6f),
                height - dp(4f),
                textPaint,
            )
        }
        drawPlayhead(canvas, pxPerTick)
    }

    private fun drawGrid(canvas: Canvas, pxPerTick: Float) {
        val startTick = (offsetX / pxPerTick).toInt()
        val endTick = ((offsetX + width) / pxPerTick).toInt() + 1
        var tick = (startTick / tpq) * tpq
        while (tick <= endTick) {
            val x = inset + tick * pxPerTick - offsetX
            val isBar = (tick / tpq) % 4 == 0
            linePaint.color = if (isBar) adjustAlpha(outline, 0.8f) else adjustAlpha(outline, 0.35f)
            canvas.drawLine(x, 0f, x, height.toFloat(), linePaint)
            tick += tpq
        }
    }

    private fun drawRow(canvas: Canvas, track: SongTrack, index: Int, top: Float, pxPerTick: Float) {
        val active = index == activeIndex
        fillPaint.color = if (active) adjustAlpha(primaryContainer, 0.30f) else surface
        canvas.drawRect(0f, top, width.toFloat(), top + rowHeight, fillPaint)
        linePaint.color = adjustAlpha(outline, 0.5f)
        canvas.drawLine(0f, top + rowHeight, width.toFloat(), top + rowHeight, linePaint)

        if (track.isAudio) drawAudioLane(canvas, track, top, pxPerTick) else drawNoteLane(canvas, track, top, pxPerTick)

        // 左侧固定列：序号 + 名字（不随横向滚动跑掉）
        fillPaint.color = if (active) surfaceVariant else surface
        canvas.drawRect(0f, top, inset, top + rowHeight, fillPaint)
        textPaint.color = if (active) primary else onSurfaceVariant
        textPaint.textSize = dp(11f)
        canvas.drawText("${index + 1}", dp(6f), top + dp(15f), textPaint)
        textPaint.color = if (active) onSurface else onSurfaceVariant
        textPaint.textSize = dp(9f)
        val tag = buildString {
            append(if (track.isAudio) "♪" else "歌")
            if (track.mute) append(" M")
            if (track.solo) append(" S")
        }
        canvas.drawText(tag, dp(6f), top + dp(30f), textPaint)
        linePaint.color = adjustAlpha(outline, 0.5f)
        canvas.drawLine(inset, top, inset, top + rowHeight, linePaint)

        if (active) {
            linePaint.color = primary
            linePaint.strokeWidth = dp(2f)
            canvas.drawLine(0f, top + dp(1f), width.toFloat(), top + dp(1f), linePaint)
            linePaint.strokeWidth = dp(1f)
        }
    }

    /** 歌唱轨：每个音一根小条，看得出句子在哪、密不密。 */
    private fun drawNoteLane(canvas: Canvas, track: SongTrack, top: Float, pxPerTick: Float) {
        val notes = track.score.notes
        if (notes.isEmpty()) return
        fillPaint.color = primaryContainer
        val barTop = top + dp(12f)
        val barBottom = top + rowHeight - dp(10f)
        notes.forEach { note ->
            val left = inset + note.position * pxPerTick - offsetX
            val right = inset + (note.position + note.duration) * pxPerTick - offsetX
            if (right < inset || left > width) return@forEach
            canvas.drawRoundRect(
                RectF(max(left, inset), barTop, min(right, width.toFloat()), barBottom),
                dp(3f), dp(3f), fillPaint,
            )
        }
    }

    /** 音频轨：一块波形，可拖动改起点；左缘固定、右缘跟着长度走。 */
    private fun drawAudioLane(canvas: Canvas, track: SongTrack, top: Float, pxPerTick: Float) {
        val startTick = track.audioOffsetTicks.coerceAtLeast(0)
        val lengthTicks = SongTrack.secondsToTicks(track.audioSeconds, tempo, tpq).coerceAtLeast(1)
        val left = inset + startTick * pxPerTick - offsetX
        val right = inset + (startTick + lengthTicks) * pxPerTick - offsetX
        if (right < inset || left > width) return
        val from = max(left, inset)
        val to = min(right, width.toFloat())
        fillPaint.color = adjustAlpha(primaryContainer, 0.85f)
        canvas.drawRoundRect(RectF(from, top + dp(5f), to, top + rowHeight - dp(5f)), dp(5f), dp(5f), fillPaint)

        val peaks = track.peaks
        if (peaks.isNotEmpty() && right > left) {
            fillPaint.color = primary
            val centerY = top + rowHeight / 2
            val half = rowHeight / 2 - dp(9f)
            var x = from
            while (x <= to) {
                val ratio = ((x - left) / (right - left)).coerceIn(0f, 1f)
                val peak = peaks[(ratio * (peaks.size - 1)).toInt()]
                canvas.drawLine(x, centerY - peak * half, x, centerY + peak * half, fillPaint)
                x += dp(2f)
            }
        }
        textPaint.color = onPrimaryContainer
        textPaint.textSize = dp(10f)
        val name = if (track.name.length > 10) track.name.take(10) + "…" else track.name
        canvas.drawText(name, from + dp(5f), top + dp(14f), textPaint)
    }

    private fun drawPlayhead(canvas: Canvas, pxPerTick: Float) {
        if (playheadTick < 0) return
        val x = inset + playheadTick * pxPerTick - offsetX
        if (x < inset || x > width) return
        linePaint.color = primary
        linePaint.strokeWidth = dp(2f)
        canvas.drawLine(x, 0f, x, height.toFloat(), linePaint)
        linePaint.strokeWidth = dp(1f)
    }

    // ------------------------------------------------------------------
    // 交互
    // ------------------------------------------------------------------

    private enum class Mode { NONE, PAN, CLIP }

    private var mode = Mode.NONE
    private var downX = 0f
    private var lastX = 0f
    private var row = -1
    private var dragging = false
    private var clipOriginTick = 0

    private val longPress = Runnable {
        if (row in tracks.indices && !dragging) {
            mode = Mode.NONE
            listener?.onTrackLongPress(row)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val pxPerTick = beatWidth / tpq
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                row = (event.y / rowHeight).toInt().coerceIn(0, (tracks.size - 1).coerceAtLeast(0))
                downX = event.x
                lastX = event.x
                dragging = false
                val track = tracks.getOrNull(row)
                mode = if (
                    track != null && track.isAudio && !track.mute &&
                    withinAudioClip(track, event.x, pxPerTick)
                ) {
                    clipOriginTick = track.audioOffsetTicks.coerceAtLeast(0)
                    listener?.onAudioOffsetBegin(row)
                    Mode.CLIP
                } else {
                    Mode.PAN
                }
                postDelayed(longPress, 450)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(event.x - downX) > dp(6f)) {
                    dragging = true
                    removeCallbacks(longPress)
                }
                if (!dragging) return true
                when (mode) {
                    Mode.PAN -> {
                        listener?.onPanBy(event.x - lastX)
                        lastX = event.x
                    }
                    Mode.CLIP -> {
                        val track = tracks.getOrNull(row) ?: return true
                        val grid = (tpq / 8).coerceAtLeast(1)
                        val delta = ((event.x - downX) / pxPerTick).roundToInt()
                        val snapped = ((clipOriginTick + delta + grid / 2) / grid) * grid
                        track.audioOffsetTicks = snapped.coerceAtLeast(0)
                        invalidate()
                    }
                    Mode.NONE -> Unit
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                if (!dragging && event.actionMasked == MotionEvent.ACTION_UP) {
                    if (row in tracks.indices) listener?.onSelectTrack(row)
                }
                if (mode == Mode.CLIP && dragging) listener?.onAudioOffsetChanged(row)
                mode = Mode.NONE
                dragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun withinAudioClip(track: SongTrack, x: Float, pxPerTick: Float): Boolean {
        val start = inset + track.audioOffsetTicks * pxPerTick - offsetX
        val len = SongTrack.secondsToTicks(track.audioSeconds, tempo, tpq).coerceAtLeast(1)
        val end = start + len * pxPerTick
        return x in start..end && x >= inset
    }

    // ------------------------------------------------------------------
    // 颜色
    // ------------------------------------------------------------------

    private fun attrColor(attr: Int, fallback: Int): Int {
        val typed = context.obtainStyledAttributes(intArrayOf(attr))
        return try {
            typed.getColor(0, ContextCompat.getColor(context, fallback))
        } finally {
            typed.recycle()
        }
    }

    private fun adjustAlpha(color: Int, alpha: Float): Int =
        Color.argb((Color.alpha(color) * alpha).toInt(), Color.red(color), Color.green(color), Color.blue(color))

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
