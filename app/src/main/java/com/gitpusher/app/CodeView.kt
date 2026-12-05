package com.gitpusher.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.EditText
import android.widget.OverScroller
import com.gitpusher.app.core.TokenKind
import com.gitpusher.app.core.findAll
import com.gitpusher.app.core.highlight
import kotlin.math.abs

private class CodeSpan(color: Int) : ForegroundColorSpan(color)
private class FoundSpan(color: Int) : BackgroundColorSpan(color)

private const val HIGHLIGHT_LIMIT = 150_000
private const val MAX_FOUND_SPANS = 500

/**
 * A plain Android text editor with a line number gutter and syntax colours. The platform widget is
 * used because it stays usable with long files and scrolls in both directions by itself.
 */
class CodeView(context: Context) : EditText(context) {
    var fileName = ""
    var onChanged: (String) -> Unit = {}
    private var query = ""
    private var ignoreCase = true
    private var loading = false
    private val density = resources.displayMetrics.density
    private val number = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF6E7681.toInt(); typeface = Typeface.MONOSPACE; textAlign = Paint.Align.RIGHT }
    private val gutter = Paint().apply { color = 0xFF161B22.toInt() }
    private val paintLater = Runnable { colour() }
    private var wrapped = true
    private var applied = false
    private val scroller = OverScroller(context)
    private val config = ViewConfiguration.get(context)
    private var speed: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false
    private var sideways = false
    private var longestLine = -1f

    init {
        typeface = Typeface.MONOSPACE
        textSize = 13f
        setTextColor(0xFFC9D1D9.toInt())
        setBackgroundColor(0xFF0D1117.toInt())
        highlightColor = 0x663B82F6
        gravity = Gravity.TOP or Gravity.LEFT
        textDirection = View.TEXT_DIRECTION_LTR
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        // The text is kept by the app; saving a large field in the activity state would crash.
        isSaveEnabled = false
        isVerticalScrollBarEnabled = true
        number.textSize = 11f * resources.displayMetrics.scaledDensity
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable) {
                longestLine = -1f
                if (loading) return
                onChanged(s.toString())
                removeCallbacks(paintLater)
                postDelayed(paintLater, 250)
            }
        })
    }

    fun load(value: String) {
        loading = true
        setText(value)
        loading = false
        longestLine = -1f
        scroller.forceFinished(true)
        updateGutter()
        colour()
    }

    fun wrap(on: Boolean) {
        if (on == wrapped && applied) return
        applied = true
        wrapped = on
        longestLine = -1f
        setHorizontallyScrolling(!on)
        if (on) scrollTo(0, scrollY)
        requestLayout()
        invalidate()
    }

    fun search(text: String, caseless: Boolean) {
        if (text == query && caseless == ignoreCase) return
        query = text
        ignoreCase = caseless
        colour()
    }

    /** Selects the match and scrolls it into view without opening the keyboard. */
    fun show(start: Int, length: Int) {
        val end = start + length
        if (start < 0 || end > (text?.length ?: 0)) return
        setSelection(start, end)
        post { bringPointIntoView(start) }
    }

    /** How far the text can be moved sideways: the width of the longest line, not just the visible ones. */
    private fun maxX(): Int {
        if (wrapped) return 0
        if (longestLine < 0) longestLine = text?.toString().orEmpty().split('\n').sortedByDescending { it.length }.take(20)
            .maxOfOrNull { paint.measureText(it.replace("\t", "    ")) } ?: 0f
        return maxOf(0, (longestLine + totalPaddingLeft + totalPaddingRight - width).toInt())
    }

    private fun maxY() = maxOf(0, (layout?.height ?: 0) + totalPaddingTop + totalPaddingBottom - height)

    // The platform field scrolls both ways at once and only as far as the visible lines reach. Here a
    // swipe is locked to the direction it starts in, so sideways stays sideways, with a fling.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val tracker = speed ?: VelocityTracker.obtain().also { speed = it }
        tracker.addMovement(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scroller.forceFinished(true)
                parent?.requestDisallowInterceptTouchEvent(true)
                downX = event.x; downY = event.y; lastX = event.x; lastY = event.y
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                val dy = event.y - downY
                // A finger held still first is selecting text: that stays with the platform.
                val held = event.eventTime - event.downTime >= ViewConfiguration.getLongPressTimeout()
                if (!dragging && !held && event.pointerCount == 1 && maxOf(abs(dx), abs(dy)) > config.scaledTouchSlop) {
                    dragging = true
                    sideways = !wrapped && abs(dx) > abs(dy)
                    lastX = event.x; lastY = event.y
                    val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                    super.onTouchEvent(cancel)
                    cancel.recycle()
                }
                if (dragging) {
                    if (sideways) scrollTo((scrollX + lastX - event.x).toInt().coerceIn(0, maxX()), scrollY)
                    else scrollTo(scrollX, (scrollY + lastY - event.y).toInt().coerceIn(0, maxY()))
                    lastX = event.x; lastY = event.y
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasDragging = dragging
                dragging = false
                if (wasDragging && event.actionMasked == MotionEvent.ACTION_UP) {
                    tracker.computeCurrentVelocity(1000, config.scaledMaximumFlingVelocity.toFloat())
                    val vx = if (sideways) -tracker.xVelocity.toInt() else 0
                    val vy = if (sideways) 0 else -tracker.yVelocity.toInt()
                    if (maxOf(abs(vx), abs(vy)) > config.scaledMinimumFlingVelocity) {
                        scroller.fling(scrollX, scrollY, vx, vy, 0, maxOf(maxX(), scrollX), 0, maxOf(maxY(), scrollY))
                        postInvalidateOnAnimation()
                    }
                }
                tracker.recycle()
                speed = null
                if (wasDragging) return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollTo(scroller.currX, scroller.currY)
            postInvalidateOnAnimation()
        }
    }

    private fun colour() {
        val editable = text ?: return
        editable.getSpans(0, editable.length, CodeSpan::class.java).forEach(editable::removeSpan)
        editable.getSpans(0, editable.length, FoundSpan::class.java).forEach(editable::removeSpan)
        val value = editable.toString()
        if (value.length <= HIGHLIGHT_LIMIT) highlight(value, fileName).forEach {
            val tone = when (it.kind) {
                TokenKind.KEYWORD -> 0xFFFF7B72
                TokenKind.STRING -> 0xFFA5D6FF
                TokenKind.COMMENT -> 0xFF8B949E
                TokenKind.NUMBER -> 0xFF79C0FF
                TokenKind.MARK -> 0xFF7EE787
            }.toInt()
            editable.setSpan(CodeSpan(tone), it.start, it.end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        findAll(value, query, ignoreCase).take(MAX_FOUND_SPANS).forEach {
            editable.setSpan(FoundSpan(0x66E3B341), it, it + query.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun updateGutter() {
        val lines = (text?.count { it == '\n' } ?: 0) + 1
        val width = (number.measureText("0".repeat(maxOf(2, lines.toString().length))) + 14 * density).toInt()
        val side = (6 * density).toInt()
        if (paddingLeft != width + side) setPadding(width + side, side, side, side)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val layout = layout ?: return
        val value = text ?: return
        val width = paddingLeft - 6 * density
        // Drawn over the text, so lines scrolled sideways pass underneath.
        canvas.drawRect(scrollX.toFloat(), scrollY.toFloat(), scrollX + width, (scrollY + height).toFloat(), gutter)
        val first = layout.getLineForVertical(maxOf(0, scrollY - totalPaddingTop))
        val last = layout.getLineForVertical(scrollY + height)
        var line = 1
        for (i in 0 until layout.getLineStart(first)) if (value[i] == '\n') line++
        for (row in first..last) {
            val start = layout.getLineStart(row)
            // Wrapped continuations of a line get no number.
            if (start == 0 || value[start - 1] == '\n') {
                canvas.drawText(line.toString(), scrollX + width - 6 * density, (layout.getLineBaseline(row) + totalPaddingTop).toFloat(), number)
            }
            val end = layout.getLineEnd(row)
            if (end > 0 && value[end - 1] == '\n') line++
        }
    }

    override fun onTextChanged(text: CharSequence?, start: Int, lengthBefore: Int, lengthAfter: Int) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter)
        // Called during construction too, before the paints exist.
        @Suppress("SENSELESS_COMPARISON")
        if (number != null) updateGutter()
    }
}
