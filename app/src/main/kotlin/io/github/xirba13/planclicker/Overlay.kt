package io.github.xirba13.planclicker

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import io.github.xirba13.planclicker.core.Action
import io.github.xirba13.planclicker.core.Target
import io.github.xirba13.planclicker.databinding.CardBinding
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * What floats over the game: a bar with the next step and the stop button, an arrow at the button to tap, and a card
 * for questions. The app's own pictures of the screen show all of it, so it stays off the places where the reader
 * looks: the bar is in the empty middle of the game's title bar, and the arrow beside its button.
 *
 * With [staysOn] the screen doesn't turn off while the bar is there, as nobody may be touching it.
 */
@SuppressLint("SetTextI18n")
class Overlay(service: Context, private val staysOn: Boolean, onStop: () -> Unit) {
    private val display = service.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
    private val context = ContextThemeWrapper(
        if (Build.VERSION.SDK_INT >= 30) service.createDisplayContext(display).createWindowContext(LayoutParams.TYPE_APPLICATION_OVERLAY, null) else service,
        R.style.Theme_PlanClicker,
    )
    private val windows = context.getSystemService(WindowManager::class.java)
    private val screen = Point()

    /** The game is always 900 units high. */
    private val unit get() = min(screen.x, screen.y) / 900f

    private val first = TextView(context)
    private val second = TextView(context)
    private val stop = TextView(context)
    private val bar = LinearLayout(context)
    private val marker = Marker(context)
    private val card = CardBinding.inflate(LayoutInflater.from(context))
    private val shown = mutableSetOf<View>()
    private var due: Action.Tap? = null

    init {
        for (line in listOf(first, second)) {
            line.setTextColor(Color.WHITE)
            line.maxLines = 1
            line.ellipsize = TextUtils.TruncateAt.END
            line.includeFontPadding = false
        }
        second.setTextColor(Color.rgb(255, 214, 102))
        second.paint.isFakeBoldText = true
        stop.setText(R.string.stop)
        stop.setTextColor(Color.WHITE)
        stop.gravity = Gravity.CENTER
        stop.setBackgroundColor(Color.rgb(179, 38, 30))
        stop.setOnClickListener { onStop() }
        // As soon as the finger is down: a tap by the app would end the touch, and it would never become a click.
        stop.setOnTouchListener { button, touch -> if (touch.actionMasked == MotionEvent.ACTION_DOWN) button.performClick() else false }
        val lines = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(first)
            addView(second)
        }
        bar.addView(lines, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        bar.addView(stop)
        bar.clipToOutline = true
    }

    fun say(what: String, next: String) {
        first.text = what
        second.text = next
        placeBar()
    }

    /** Points at the button of [tap], or at nothing. */
    fun pointAt(tap: Action.Tap?) {
        due = tap
        placeMarker()
    }

    /** Asks for a choice, with the bar and the arrow gone. */
    fun ask(message: String, picture: Bitmap?, first: Int, second: Int?, onChoice: (isFirst: Boolean) -> Unit) {
        hide(bar)
        pointAt(null)
        card.message.text = message
        card.picture.isVisible = picture != null
        picture?.let(card.picture::setImageBitmap)
        card.first.setText(first)
        card.second.isVisible = second != null
        second?.let(card.second::setText)
        card.first.setOnClickListener { hide(card.root); onChoice(true) }
        card.second.setOnClickListener { hide(card.root); onChoice(false) }
        placeCard()
    }

    /** To be called when the screen has turned. */
    fun followRotation() {
        for ((view, place) in listOf(bar to ::placeBar, marker to ::placeMarker, card.root to ::placeCard)) if (view in shown) place()
    }

    fun close() {
        for (view in shown.toList()) hide(view)
    }

    private fun measure() {
        @Suppress("DEPRECATION") // its replacement needs Android 11, and gives the same
        display.getRealSize(screen)
    }

    private fun placeBar() {
        measure()
        val u = unit
        first.setTextSize(TypedValue.COMPLEX_UNIT_PX, 24 * u)
        second.setTextSize(TypedValue.COMPLEX_UNIT_PX, 27 * u)
        stop.setTextSize(TypedValue.COMPLEX_UNIT_PX, 28 * u)
        stop.layoutParams = LinearLayout.LayoutParams((130 * u).roundToInt(), LinearLayout.LayoutParams.MATCH_PARENT)
        (first.parent as View).setPadding((16 * u).roundToInt(), 0, (8 * u).roundToInt(), 0)
        bar.background = GradientDrawable().apply {
            setColor(Color.argb(225, 20, 24, 32))
            cornerRadius = 14 * u
        }
        val landscape = screen.x > screen.y
        val width = (740 * u).roundToInt()
        val centre = screen.x / 2 - if (landscape) (50 * u).roundToInt() else 0
        place(bar, centre - width / 2, ((if (landscape) 5 else 100) * u).roundToInt(), width, (64 * u).roundToInt(), touchable = true)
    }

    private fun placeMarker() {
        val tap = due ?: return hide(marker)
        measure()
        val u = unit
        marker.shape = when (tap.target) {
            Target.TAB -> Marker.Shape.UP
            Target.SKIP, Target.CLOSE_TRADED -> Marker.Shape.RING
            else -> Marker.Shape.DOWN
        }
        val size = 100 * u
        // The arrow's tip, or the ring's middle, in units from the top. Not on the buttons' texts: those are read.
        val y = when (tap.target) {
            Target.TAB -> 176
            Target.TRY_ONCE, Target.TRY_TEN -> 655
            Target.EXCHANGE, Target.TRADE, Target.OPEN_STORAGE -> 682
            Target.EXCHANGE_NP, Target.CONFIRM_NP, Target.OK -> 692
            Target.CONFIRM_TRADE, Target.CLOSE_SENT, Target.CLOSE_FULL -> 538
            Target.USE_ALL, Target.EXCHANGE_ALL -> 830
            Target.TRADE_ALL, Target.USE_NONE, Target.EXCHANGE_ALL_NP, Target.CONFIRM_ALL_NP -> 495
            Target.CONFIRM_TRADE_ALL -> 688
            Target.LEAVE_STORAGE -> 755
            Target.SKIP, Target.CLOSE_TRADED -> (tap.spot.y / u).roundToInt()
        } * u
        val top = when (marker.shape) {
            Marker.Shape.UP -> y
            Marker.Shape.DOWN -> y - size
            Marker.Shape.RING -> y - size / 2
        }
        place(marker, (tap.spot.x - size / 2).roundToInt(), top.roundToInt(), size.roundToInt(), size.roundToInt(), touchable = false)
    }

    private fun placeCard() {
        measure()
        val density = context.resources.displayMetrics.density
        val width = min(screen.x - 32 * density, 460 * density).roundToInt()
        place(card.root, (screen.x - width) / 2, (90 * unit).roundToInt(), width, LayoutParams.WRAP_CONTENT, touchable = true)
    }

    /** Shows [view] with its top left corner at a point of the screen, notch and system bars included. */
    private fun place(view: View, left: Int, top: Int, width: Int, height: Int, touchable: Boolean) {
        val params = (view.layoutParams as? LayoutParams) ?: LayoutParams().apply {
            type = LayoutParams.TYPE_APPLICATION_OVERLAY
            format = PixelFormat.TRANSLUCENT
            gravity = Gravity.TOP or Gravity.LEFT
            flags = LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS
            if (staysOn && view == bar) flags = flags or LayoutParams.FLAG_KEEP_SCREEN_ON
            if (!touchable) {
                flags = flags or LayoutParams.FLAG_NOT_TOUCHABLE
                alpha = 0.8f // Android blocks taps through anything less transparent
            }
            if (Build.VERSION.SDK_INT >= 30) {
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        params.x = left
        params.y = top
        params.width = width
        params.height = height
        if (shown.add(view)) windows.addView(view, params) else windows.updateViewLayout(view, params)
    }

    private fun hide(view: View) {
        if (shown.remove(view)) windows.removeView(view)
    }

    /** An arrow whose tip touches the edge of the view, or a ring. */
    private class Marker(context: Context) : View(context) {
        enum class Shape { UP, DOWN, RING }

        var shape = Shape.DOWN
            set(value) {
                if (field != value) invalidate()
                field = value
            }

        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(230, 0, 126) }
        private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
        }
        private val arrow = Path()

        override fun onDraw(canvas: Canvas) {
            val s = width / 100f
            if (shape == Shape.RING) {
                edge.strokeWidth = 22 * s
                canvas.drawCircle(50 * s, 50 * s, 36 * s, edge)
                edge.strokeWidth = 12 * s
                edge.color = fill.color
                canvas.drawCircle(50 * s, 50 * s, 36 * s, edge)
                edge.color = Color.WHITE
                return
            }
            if (shape == Shape.UP) canvas.rotate(180f, 50 * s, 50 * s)
            arrow.rewind()
            arrow.moveTo(50 * s, 96 * s)
            for ((x, y) in listOf(12 to 52, 34 to 52, 34 to 6, 66 to 6, 66 to 52, 88 to 52)) arrow.lineTo(x * s, y * s)
            arrow.close()
            canvas.drawPath(arrow, fill)
            edge.strokeWidth = 6 * s
            canvas.drawPath(arrow, edge)
        }
    }
}
