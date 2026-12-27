package io.github.xirba13.planclicker.standin

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import io.github.xirba13.planclicker.core.Banner
import io.github.xirba13.planclicker.core.FakeGame
import io.github.xirba13.planclicker.core.PlanReader
import io.github.xirba13.planclicker.core.Screen
import io.github.xirba13.planclicker.core.Spot
import io.github.xirba13.planclicker.core.Ticket
import java.io.File
import java.util.Properties
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Stands in for the game, to try the app on an emulator without spending tickets. It shows pictures of the game, acts on
 * touches like [FakeGame] does, and logs what they hit. It needs a folder on the phone with the pictures made by
 * `prepare.py`, the plan that the app follows as `plan.json`, and maybe `settings.txt`; see [GameView].
 */
class GameActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (Build.VERSION.SDK_INT >= 28) window.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        setContentView(GameView(this, File("/data/local/tmp/standin")))
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.hide(WindowInsets.Type.systemBars())
            window.insetsController?.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}

/**
 * Settings, one per line: `normal=20`, `lucky=20` and `luckyG=20` (tickets), `banner=np` (the first one on screen),
 * `wrong=2:axe-cat` (the second draw gives an Axe Cat), `full=2` (there the storage is full, until it's emptied),
 * `stored=40` (as many cats as upgrades are in the storage), `space=128` (it holds so many), `stuck=5` (and some can't be
 * exchanged), `greysUseAll=true` ("Use all" can't be touched without upgrades in it),
 * `lost=0.1` (a tenth of all touches do nothing), `slowness=2`, `okFreeze=4000` (for so long "Ok" seems dead),
 * `popup=9000` (when a message comes up) and `seed=1` (for the luck).
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
private class GameView(context: Context, private val folder: File) : View(context) {
    private val settings = Properties().apply { folder.resolve("settings.txt").takeIf { it.exists() }?.reader()?.use(::load) }
    private fun setting(name: String, default: String) = settings.getProperty(name, default).trim()

    private val random = Random(setting("seed", "1").toInt())
    private val lost = setting("lost", "0").toDouble()
    private val wrong = setting("wrong", "").split(":").takeIf { it.size == 2 }?.let { (draw, item) -> mapOf(draw.toInt() - 1 to Banner.item(item)!!) }
    private val game = FakeGame(
        PlanReader.read(folder.resolve("plan.json").readText()),
        Ticket.entries.associateWith { setting(it.key, "20").toInt() }.toMutableMap(),
        Banner.of(setting("banner", "np"))!!,
        surprises = wrong ?: emptyMap(),
        slowness = setting("slowness", "1").toDouble(),
        keepsLateTaps = true,
        okFreeze = setting("okFreeze", "0").toLong(),
        fullAt = setOfNotNull(setting("full", "").toIntOrNull()?.minus(1)),
        space = setting("space", "128").toInt(),
        stored = List(setting("stored", "0").toInt()) { Banner.item(if (it % 2 == 0) "cat" else "study")!! },
        stuck = setting("stuck", "0").toInt(),
        greysUseAll = setting("greysUseAll", "false").toBoolean(),
        random = random,
    ).also { it.popupAt = SystemClock.uptimeMillis() + setting("popup", "999999999").toLong() }

    private val digitsAt = Properties().apply { folder.resolve("digits.txt").reader().use(::load) }
    private val pictures = object : LruCache<String, Bitmap>(24) {
        override fun create(name: String): Bitmap = BitmapFactory.decodeFile(folder.resolve("$name.png").path) ?: error("no picture of $name")
    }

    private val white = Paint().apply { color = Color.argb(170, 255, 255, 255) }
    private var shown = ""
    private var shownSince = 0L
    private var prize = ""
    private var told = Triple(0, 0, 0)

    // The game is as high as the screen, and in the middle of it.
    private val scale get() = height / 900f
    private val left get() = (width - 1600 * scale) / 2

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        game.advance(now)
        tell()
        game.prizeOnScreen?.let { prize = it.id }
        val screen = game.screen()
        val name = when (screen) {
            is Screen.Roll -> "roll-${screen.banner.id}" + screen.tickets!!.let { if (it < 2) "-$it" else "" }
            is Screen.Result -> "result-$prize"
            is Screen.NpOrXp -> "np-or-xp"
            is Screen.NpConfirm -> "np-confirm"
            is Screen.TradeConfirm -> "trade-confirm"
            Screen.Traded -> if (game.isInStorage) "traded-all" else "traded"
            is Screen.StorageFull -> "storage-full"
            is Screen.Sent -> "sent"
            is Screen.Storage -> "storage" + (if (screen.useAll == null) "-no-use" else "") + if (screen.exchangeAll == null) "-no-exchange" else ""
            is Screen.UseAll -> "use-all" + if (screen.trade == null) "-no-trade" else ""
            is Screen.TradeAll -> "trade-all"
            is Screen.ExchangeAll -> "exchange-all"
            is Screen.ExchangeAllConfirm -> "exchange-all-confirm"
            is Screen.Unknown -> if (!screen.inGame) "popup" else if (game.rolls.size > game.putAway.size) "rolling" else "nothing"
        }
        if (name != shown) {
            shown = name
            shownSince = now
        }
        canvas.drawColor(Color.rgb(120, 70, 30))
        canvas.translate(left, 0f)
        canvas.scale(scale, scale)
        canvas.clipRect(0, 0, 1600, 900)
        canvas.drawColor(Color.BLACK)
        // The banner screen comes in from the left, so for a moment only a part of it is there.
        if (screen is Screen.Roll) canvas.clipRect(0f, 0f, (now - shownSince) * 1600f / WIPE_MS, 900f)
        if (name != "nothing") canvas.drawBitmap(pictures[if (name == "rolling") "rolling-${minOf((now - shownSince) / 1_000, 4)}" else name], 0f, 0f, null)
        // Not faded, as that makes no difference to the app.
        if (game.whiteOnScreen) canvas.drawRect(0f, 76f, 1600f, 824f, white)
        if (screen is Screen.Roll) screen.tickets.toString().reversed().forEachIndexed { i, digit ->
            canvas.drawBitmap(pictures["digit-$digit"], digitsAt.getProperty(screen.banner.id).toFloat() - 41 * i - 4, 838f, null)
        }
        postInvalidateDelayed(30)
    }

    override fun onTouchEvent(touch: MotionEvent): Boolean {
        if (touch.actionMasked == MotionEvent.ACTION_CANCEL) Log.i(TAG, "touch cancelled")
        if (touch.actionMasked != MotionEvent.ACTION_UP) return true
        val now = SystemClock.uptimeMillis()
        game.advance(now)
        val spot = Spot(((touch.x - left) / scale).roundToInt(), (touch.y / scale).roundToInt())
        val isLost = random.nextDouble() < lost
        Log.i(TAG, "touch at ${spot.x}, ${spot.y} for ${touch.eventTime - touch.downTime} ms on ${game.nameAt(spot)}" + if (isLost) ", lost" else "")
        if (!isLost) game.tap(now, spot)
        tell()
        return true
    }

    /** Logs what has happened since the last time. */
    private fun tell() {
        game.pressed.drop(told.first).forEach { Log.i(TAG, "pressed $it") }
        // Every line is different, as Android leaves out equal ones.
        game.rolls.withIndex().drop(told.second).forEach { (i, it) -> Log.i(TAG, "rolled ${it.id}, draw ${i + 1}, tickets left ${game.tickets.values.joinToString(" ")}") }
        game.putAway.drop(told.third).forEach { Log.i(TAG, "put away $it, in the storage ${game.storage.size}") }
        told = Triple(game.pressed.size, game.rolls.size, game.putAway.size)
    }

    private companion object {
        const val TAG = "StandIn"
        const val WIPE_MS = 250
    }
}
