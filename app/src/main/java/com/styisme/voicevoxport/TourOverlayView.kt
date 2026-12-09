package com.styisme.voicevoxport

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import kotlin.math.max

/**
 * 盖在真实页面上的引导层：半透明遮罩 + 抠出目标控件的洞 + 指示圈 + 气泡。
 *
 * 坐标全在容器（`android.R.id.content`）坐标系里算，不碰屏幕坐标——
 * 这样状态栏、刘海、导航栏怎么变都不会让洞和控件错位。
 *
 * 触摸只做两件事：命中洞里就把事件转发给真实控件（用户点的是真的那个按钮），
 * 其余位置吞掉，防止误触别处把页面状态弄乱。
 */
class TourOverlayView(
    context: Context,
    private val container: ViewGroup,
    private val steps: List<TourStep>,
    private val pageIndex: Int,
    private val single: Boolean,
) : FrameLayout(context) {

    private val host: Activity? = context as? Activity

    private var index = 0
    private var target: View? = null
    private var hole = RectF()
    private var progressing = false
    private var placed = false

    private val cornerPx = dp(14f)
    // M3 的 scrim 用不透明黑，压低到七成：既要压住页面，也要让人看得见底下大概是哪一屏
    private val dimPaint = Paint().apply { color = 0xB3000000.toInt() }
    private val clearPaint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }
    // 兜底色是本应用的绿色基线主色；这里以前留的是 MD3 默认紫 #6750A4，
    // 主题属性缺失时会突然出现一圈紫环，和整页绿色对不上。
    private val accent: Int = MaterialColors.getColor(
        context, com.google.android.material.R.attr.colorPrimary, 0xFF2E6B45.toInt()
    )
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accent
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
    }
    private val pulsePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }

    private var pulse = 0f
    private var pulsing = false

    private val bubble: View =
        LayoutInflater.from(context).inflate(R.layout.view_tour_bubble, this, false)
    private val stepLabel = bubble.findViewById<TextView>(R.id.tourStep)
    private val titleText = bubble.findViewById<TextView>(R.id.tourTitle)
    private val bodyText = bubble.findViewById<TextView>(R.id.tourBody)
    private val nextButton = bubble.findViewById<MaterialButton>(R.id.tourNext)
    private val skipButton = bubble.findViewById<TextView>(R.id.tourSkip)
    private val tapHint = bubble.findViewById<TextView>(R.id.tourTapHint)

    init {
        setWillNotDraw(false)
        isClickable = true
        // 遮罩本身就是一层窗口内容，气泡跟着一起加进来
        addView(bubble)
        nextButton.setOnClickListener { advance() }
        skipButton.setOnClickListener { stopTour() }
    }

    /** 目标会随软键盘、滚动移动：跟着重量，而不是只量一次。 */
    private val follow = object : Runnable {
        override fun run() {
            if (parent == null) return
            measureHole()
            placeBubble()
            invalidate()
            postDelayed(this, 400)
        }
    }

    fun start() {
        postDelayed(follow, 400)
        if (steps.isEmpty()) {
            finish()
            return
        }
        showStep(0)
    }

    private fun showStep(i: Int) {
        if (i >= steps.size) {
            finish()
            return
        }
        index = i
        progressing = false
        val step = steps[i]
        val view = container.findViewById<View>(step.targetId)
        if (view == null || !view.isShown) {
            // 这一页没有这个控件（版本差异、权限不同）：跳过，不要让用户面对一个空遮罩
            showStep(i + 1)
            return
        }
        target = view
        stepLabel.text = getStringFmt(R.string.tour_step_of, i + 1, steps.size)
        titleText.setText(step.titleRes)
        bodyText.setText(step.bodyRes)
        val isLast = i == steps.size - 1
        nextButton.visibility = if (step.mode == TourMode.SHOW) View.VISIBLE else View.GONE
        // 最后一步不再写「开始用吧」：这一段结束要去下一页，按钮得说清去哪儿
        nextButton.text = if (!isLast) {
            getStringFmt(R.string.tour_next)
        } else if (single) {
            getStringFmt(R.string.tour_done)
        } else {
            val nextTitle = GuideTour.nextTitleRes(pageIndex)
            if (nextTitle != null) {
                getStringFmt(R.string.tour_next_station, resources.getString(nextTitle))
            } else {
                getStringFmt(R.string.tour_tour_done)
            }
        }
        tapHint.visibility = if (step.mode == TourMode.TAP) View.VISIBLE else View.GONE
        pulsing = step.mode == TourMode.TAP
        // 0.39.1：目标可能滚出了视口（设置页的「本地 API」在长页面很靠下）。
        // 遮罩会吞掉所有手势，用户自己滑不动，所以这里替他把目标滚进来，
        // 否则洞和气泡都会落在屏幕外，看着就是「卡死」。
        bringIntoView(view)
        addressTarget()
    }

    /**
     * 把目标滚进视口——只在它真的在视口外时才滚，已经看得见就别让页面莫名其妙跳一下。
     *
     * `requestRectangleOnScreen` 交给最近的可滚动父容器（设置页是 NestedScrollView），
     * 滚动动画走完再量一次洞；没有可滚动父容器时它自己就是空操作。
     */
    private fun bringIntoView(view: View) {
        val here = Rect()
        view.getDrawingRect(here)
        val measured = try {
            container.offsetDescendantRectToMyCoords(view, here)
            true
        } catch (_: IllegalArgumentException) {
            false
        }
        val margin = dp(96f)
        if (!measured || !TourGeometry.needsScroll(
                here.top.toFloat(), here.bottom.toFloat(), height, margin,
            )
        ) {
            return
        }
        // requestRectangleOnScreen 要的是控件自己的坐标系，不是容器坐标
        val request = Rect()
        view.getDrawingRect(request)
        request.inset(0, -margin.toInt())
        view.requestRectangleOnScreen(request, true)
        // 滚动是平滑的：400 ms 的跟随循环会兜底，这里先补一次近点的重排
        postDelayed({
            measureHole()
            placeBubble()
            invalidate()
        }, 320)
    }

    /** 等目标完成布局再量洞的位置：动画、软键盘、滚动都会改它，所以每帧重算。 */
    private fun addressTarget() {
        if (target == null) return
        if (!placed) {
            // 首次显示时页面可能还在做入场动画，等一帧避免洞框在旧位置
            post {
                measureHole()
                placeBubble()
                invalidate()
            }
        } else {
            measureHole()
            placeBubble()
            invalidate()
        }
    }

    private fun measureHole() {
        val view = target ?: return
        val rect = Rect()
        view.getDrawingRect(rect)
        try {
            container.offsetDescendantRectToMyCoords(view, rect)
        } catch (_: IllegalArgumentException) {
            // 目标不在这个容器的子树里（极少见），退回屏幕坐标相减
            val screen = IntArray(2)
            val self = IntArray(2)
            view.getLocationOnScreen(screen)
            container.getLocationOnScreen(self)
            val left = screen[0] - self[0]
            val top = screen[1] - self[1]
            rect.set(left, top, left + view.width, top + view.height)
        }
        val pad = dp(6f)
        hole.set(
            rect.left - pad,
            rect.top - pad,
            rect.right + pad,
            rect.bottom + pad
        )
    }

    /** 气泡放洞的下方；下面放不下就放上方，最后夹回容器内。 */
    private fun placeBubble() {
        val widthSpec = MeasureSpec.makeMeasureSpec(dp(300f).toInt(), MeasureSpec.EXACTLY)
        bubble.measure(widthSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val h = bubble.measuredHeight
        val w = bubble.measuredWidth
        val gap = dp(16f)

        // 洞可能在视口外（目标还没滚到位 / 太长滚不动）：落点一律夹回容器内，
        // 否则气泡会被排到屏幕外，用户点不到「下一步」，整页看着就是卡住
        val top = TourGeometry.bubbleTop(
            holeTop = hole.top,
            holeBottom = hole.bottom,
            bubbleHeight = h,
            containerHeight = height,
            gap = gap,
        )
        val left = (width - w) / 2f
        val lp = bubble.layoutParams as FrameLayout.LayoutParams
        lp.gravity = android.view.Gravity.TOP or android.view.Gravity.START
        lp.leftMargin = left.toInt()
        lp.topMargin = max(0, top.toInt())
        bubble.layoutParams = lp
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val save = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
        if (hole.width() > 0f) {
            // CLEAR 只能作用在 saveLayer 里，直接画会把窗口下面的内容一起擦掉
            canvas.drawRoundRect(hole, cornerPx, cornerPx, clearPaint)
        }
        canvas.restoreToCount(save)

        if (hole.width() > 0f) {
            canvas.drawRoundRect(hole, cornerPx, cornerPx, ringPaint)
            if (pulsing) {
                val cx = hole.centerX()
                val cy = hole.centerY()
                val base = max(hole.width(), hole.height()) / 2f + dp(4f)
                val radius = base + pulse * dp(14f)
                pulsePaint.alpha = (90 * (1f - pulse)).toInt()
                canvas.drawCircle(cx, cy, radius, pulsePaint)
                pulse += 0.02f
                if (pulse >= 1f) pulse = 0f
                postInvalidateOnAnimation()
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP && !progressing) {
            val step = steps.getOrNull(index)
            if (step != null && step.mode == TourMode.TAP) {
                val hit = RectF(hole)
                hit.inset(-dp(10f), -dp(10f))
                if (hit.contains(event.x, event.y)) {
                    forwardTap(event.x, event.y)
                    advance()
                }
            }
        }
        return true
    }

    /**
     * 把这一下转发给真实控件，而不是替它 performClick。
     *
     * 差别在于下拉框：performClick 不会让 AutoCompleteTextView 展开列表，
     * 真发 DOWN/UP 才会——用户看到的是自己点开的效果，而不是我们模拟出来的。
     */
    private fun forwardTap(x: Float, y: Float) {
        val view = target ?: return
        val local = IntArray(2)
        val self = IntArray(2)
        view.getLocationOnScreen(local)
        container.getLocationOnScreen(self)
        val lx = x + self[0] - local[0]
        val ly = y + self[1] - local[1]
        val now = android.os.SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, lx, ly, 0)
        val up = MotionEvent.obtain(now, now + 60, MotionEvent.ACTION_UP, lx, ly, 0)
        view.dispatchTouchEvent(down)
        view.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
    }

    private fun advance() {
        if (progressing) return
        progressing = true
        if (index + 1 >= steps.size) {
            finish()
        } else {
            showStep(index + 1)
        }
    }

    /** 本段走完：交给 GuideTour 决定去下一页还是回对话页。 */
    private fun finish() {
        pulsing = false
        removeCallbacks(follow)
        val parent = parent as? ViewGroup ?: return
        parent.removeView(this)
        val activity = host ?: return
        GuideTour.onSegmentFinished(activity, pageIndex, single)
    }

    /** 用户按「跳过引导」：整条导览到此为止，不再带他去下一页。 */
    private fun stopTour() {
        pulsing = false
        removeCallbacks(follow)
        GuideTour.release()
        (parent as? ViewGroup)?.removeView(this)
        // 初次设置里跳过之后还有第 5 页要走，得让人回去；平时跳过就留在原地
        host?.let { GuideTour.onSkipped(it) }
    }

    private fun getStringFmt(resId: Int, vararg args: Any): String = resources.getString(resId, *args)

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
