package io.github.xirba13.planclicker

import android.content.Context
import android.graphics.Bitmap
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import io.github.xirba13.planclicker.PlanStore.Trouble
import io.github.xirba13.planclicker.core.Action
import io.github.xirba13.planclicker.core.Draw
import io.github.xirba13.planclicker.core.Follower
import io.github.xirba13.planclicker.core.Front
import io.github.xirba13.planclicker.core.Item
import io.github.xirba13.planclicker.core.Look
import io.github.xirba13.planclicker.core.Plan
import io.github.xirba13.planclicker.core.PlanRunner
import io.github.xirba13.planclicker.core.Screen
import io.github.xirba13.planclicker.core.TenWatcher
import io.github.xirba13.planclicker.core.Timing
import io.github.xirba13.planclicker.core.Why
import io.github.xirba13.planclicker.vision.Picture
import io.github.xirba13.planclicker.vision.Reading
import io.github.xirba13.planclicker.vision.ScreenReader
import java.io.File

/** What to show over the game. */
sealed interface Status {
    /**
     * [draw] is the next one, or when [checked], the last one: its result was the expected one, and has to be put away.
     * [arriving]: the user has to open the banner screen first. [emptying]: the storage was full. [lost]: for a while
     * the screen hasn't been one that the reader knows, like a message of the game.
     */
    data class Watching(
        val draw: Draw, val number: Int, val checked: Boolean, val due: Action.Tap?, val arriving: Boolean, val emptying: Boolean, val lost: Boolean,
    ) : Status

    /** Is the name on [picture] the one of [expected]? To be answered with [Watcher.answer]. */
    class Question(val expected: Item, val picture: Picture?) : Status {
        override fun toString() = "Question(${expected.id})"
    }

    /** Did the draws at all these [places] in the plan, counted from 0, give what they should? Also for [Watcher.answer]. */
    data class Missed(val places: List<Int>) : Status

    /**
     * [message] is null when every draw of the plan is done. [unconfirmed]: another ticket was used on a draw whose
     * result wasn't the expected one, or wasn't seen. [inDoubt]: maybe one was. [unchecked]: how many draws the next run
     * can go on with, as long as nothing was [wrong].
     */
    data class Ended(val message: String?, val unconfirmed: Boolean, val inDoubt: Boolean, val unchecked: Int, val wrong: Boolean) : Status
}

/**
 * Follows the plan: looks at the screen a few times a second, on its own thread, and tells [show] what has changed. When
 * it [taps], it also does what the plan needs, as long as the game is in front. Otherwise that's up to the user.
 */
class Watcher(
    private val context: Context,
    private val projection: MediaProjection,
    private val plan: Plan,
    private val store: PlanStore,
    private val taps: Boolean,
    private val show: (Status) -> Unit,
) {
    private val thread = HandlerThread("reader").apply { start() }
    private val handler = Handler(thread.looper)
    private val runner: Follower = when {
        taps -> PlanRunner(plan, store.done, Timing(), store.tickets, store.mode, store.unchecked)
        store.mode.makesTens -> TenWatcher(plan, store.done, store.tickets, store.unchecked, store.mode)
        else -> PlanRunner(plan, store.done, Timing.WATCHING, store.tickets)
    }
    private val front = Front(GAMES)
    private lateinit var capture: ScreenCapture
    private lateinit var reader: ScreenReader

    private var picture: Picture? = null
    private var pictureAt = 0L
    private val stopPicture = File(context.getExternalFilesDir(null), "last-stop.png")
    private var reading: Reading? = null
    private var knownAt = -LOST_MS // until the game has been seen
    private var shown: Status? = null
    private var asking = false
    private var ended = false

    @Volatile
    private var stopping = false

    // How far apart the looks are. On a slow phone, a quick player can close a prize between two of them.
    private var lookedAt = 0L
    private var looks = 0
    private var pictures = 0
    private var apart = 0L
    private var farthest = 0L

    fun start() = onThread {
        Log.i(TAG, "start: ${store.mode}, ${if (taps) "tapping" else "watching"}, ${store.done} of ${plan.draws.size} done, ${store.unchecked} unchecked")
        stopPicture.delete()
        capture = ScreenCapture(context, projection)
        reader = ScreenReader(store.references())
        if (taps) TapService.onOpened = { app -> front.opened(app, SystemClock.elapsedRealtime()) }
        look()
    }

    /** The user's answer to [Status.Question] or [Status.Missed]. */
    fun answer(isExpected: Boolean) = onThread {
        if (!asking || ended) return@onThread
        asking = false
        val name = (shown as? Status.Question)?.expected?.takeIf { isExpected }
        if (name != null) reader.namePicture()?.let {
            store.learn(name.id, plan.draws[runner.number - 1].banner, it)
            reader = ScreenReader(store.references())
        }
        runner.answer(isExpected)
        lookedAt = 0 // the answer took its time
        look()
    }

    /** Ends the run with a [message] for the user. From this moment on there are no more taps. */
    fun stop(message: String) {
        stopping = true
        onThread { end(message) }
    }

    private fun onThread(delayMs: Long = 0, work: () -> Unit) {
        val safely = Runnable {
            try {
                work()
            } catch (e: Exception) {
                Log.e(TAG, "stopped", e)
                end(context.getString(R.string.failed, e.toString()))
            }
        }
        handler.postDelayed(safely, delayMs)
    }

    private fun look() {
        if (ended) return
        val now = SystemClock.elapsedRealtime()
        if (lookedAt > 0) {
            val gap = now - lookedAt
            looks++
            apart += gap
            farthest = maxOf(farthest, gap)
            if (gap > 1_000) Log.w(TAG, "saw nothing for $gap ms")
        }
        lookedAt = now
        capture.next()?.let {
            picture = it
            pictureAt = now
            pictures++
            val before = reading?.screen
            reading = reader.read(it)
            if (reading?.screen?.javaClass != before?.javaClass) Log.i(TAG, "screen: ${reading?.screen?.let(::describe)}")
        }
        val seen = reading
        if (seen != null) {
            val isGame = seen.screen != Screen.Unknown(inGame = false)
            if (isGame) knownAt = now
            val place = if (taps) front.look(now, isGame, pictureAt) else Front.Place.THERE
            if (taps && TapService.current == null) return end(context.getString(R.string.taps_turned_off))
            if (place == Front.Place.LEFT) return end(context.getString(R.string.game_left))
            // While something else may be in front, the loop doesn't get to ask for a tap.
            if (place == Front.Place.THERE && !stopping) when (val action = runner.look(Look(now, seen.screen, seen.blank))) {
                is Action.AskName -> ask(Status.Question(action.expected, reader.nameBoxPicture()))
                is Action.AskPrizes -> ask(Status.Missed(action.places))
                is Action.Stop -> return end(action.message, action.why)
                Action.Done -> return end(null)
                is Action.Tap -> if (taps) tap(action)
                Action.Wait -> Unit
            }
        }
        if (runner.done != store.done || runner.tickets != store.tickets || runner.unchecked != store.unchecked) save()
        if (asking) return // goes on after the answer
        val arriving = runner.arriving && seen?.screen !is Screen.Roll
        val number = runner.number
        tell(Status.Watching(plan.draws[number - 1], number, runner.isChecked, runner.due, arriving, runner.emptying, lost = now - knownAt > LOST_MS))
        onThread(delayMs = (now + EVERY_MS - SystemClock.elapsedRealtime()).coerceAtLeast(10), ::look)
    }

    /** Dropped if the user has just left or stopped. To the loop that's a tap that got lost. */
    private fun tap(action: Action.Tap) {
        val made = !stopping && front.isThere(SystemClock.elapsedRealtime()) && TapService.current?.tap(action.spot) == true
        Log.i(TAG, "tap ${action.target} at ${action.spot.x}, ${action.spot.y}" + if (made) "" else ", dropped")
    }

    private fun save() = store.save(runner.done, runner.tickets, runner.unchecked)

    private fun ask(question: Status) {
        asking = true
        tell(question)
    }

    private fun tell(status: Status) {
        if (status == shown) return
        shown = status
        Log.i(TAG, "status: $status")
        show(status)
    }

    private fun end(message: String?, why: Why? = null) {
        if (ended) return
        ended = true
        TapService.onOpened = null
        Log.i(TAG, "$looks looks, $pictures pictures, ${apart / maxOf(1, looks)} ms apart, $farthest ms at most")
        val inDoubt = taps && runner.inDoubt
        save()
        store.trouble = when {
            why == Why.WRONG_ITEM -> Trouble.WRONG
            runner.unchecked > 0 -> Trouble.NONE // the next run goes on with those
            runner.unconfirmed || inDoubt -> Trouble.UNSEEN
            else -> Trouble.NONE
        }
        // The screen that made the loop stop tells what went wrong, or what the reader still has to learn. When the user
        // stops or leaves, it can show another app, and that's nobody's business.
        if (why != null) picture?.let { last -> stopPicture.outputStream().use { last.toBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) } }
        if (::capture.isInitialized) capture.close()
        projection.stop()
        tell(Status.Ended(message, runner.unconfirmed, inDoubt, runner.unchecked, wrong = why == Why.WRONG_ITEM))
        thread.quitSafely()
    }

    private fun describe(screen: Screen) = when (screen) {
        is Screen.Result -> "Result " + screen.names.take(2).joinToString { "${it.item} %.3f".format(it.score) }
        else -> screen.toString()
    }

    companion object {
        private const val TAG = "PlanClicker"
        private const val EVERY_MS = 150L
        private const val LOST_MS = 6_000L

        /** The game, in English, and this project's stand-in for it. */
        val GAMES = setOf("jp.co.ponos.battlecatsen", "io.github.xirba13.planclicker.standin")
    }
}
