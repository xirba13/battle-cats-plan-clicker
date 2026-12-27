package io.github.xirba13.planclicker

import android.content.Context
import androidx.core.content.edit
import io.github.xirba13.planclicker.core.Banner
import io.github.xirba13.planclicker.core.Mode
import io.github.xirba13.planclicker.core.Plan
import io.github.xirba13.planclicker.core.PlanException
import io.github.xirba13.planclicker.core.PlanReader
import io.github.xirba13.planclicker.core.Ticket
import io.github.xirba13.planclicker.vision.References
import java.io.File

/** The plan in use, how far it got, and the names that the user confirmed. All of it survives a restart. */
class PlanStore(context: Context) {
    private val file = File(context.filesDir, "plan.json")
    private val names = File(context.filesDir, "names")
    private val progress = context.getSharedPreferences("progress", Context.MODE_PRIVATE)
    private val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** What has to be settled before another run can go on with the plan. */
    enum class Trouble {
        NONE,

        /** The next draw may have been made already, and only the user can tell what it gave. */
        UNSEEN,

        /** The game gave something else, so the rest of the plan won't come true. */
        WRONG,
    }

    /** Draws whose result was seen and is the expected one. */
    val done: Int get() = progress.getInt("done", 0)

    /** How many tickets there should be now, as far as that's known. */
    val tickets: Map<Ticket, Int>
        get() = Ticket.entries.filter { progress.contains(it.key) }.associateWith { progress.getInt(it.key, 0) }

    /** How many draws after the [done] ones were made, or may have been, whose prizes the next run can still check. */
    val unchecked: Int get() = progress.getInt("unchecked", 0)

    var trouble: Trouble
        get() = Trouble.entries[progress.getInt("trouble", 0)]
        set(value) = progress.edit { putInt("trouble", value.ordinal) }

    /** How the last run ended, for the user. */
    var outcome: String?
        get() = progress.getString("outcome", null)
        set(value) = progress.edit { putString("outcome", value) }

    /** Whether the user last chose to have the app tap, and not only watch. */
    var taps: Boolean
        get() = settings.getBoolean("taps", false)
        set(value) = settings.edit { putBoolean("taps", value) }

    /** How the app makes the draws, or suggests to make them. */
    var mode: Mode
        get() = Mode.entries[settings.getInt("mode", Mode.ONE_BY_ONE.ordinal)]
        set(value) = settings.edit { putInt("mode", value.ordinal) }

    fun save(done: Int, tickets: Map<Ticket, Int>, unchecked: Int) = progress.edit {
        putInt("done", done)
        putInt("unchecked", unchecked)
        for ((kind, left) in tickets) putInt(kind.key, left)
    }

    /** The draws that the next run would have to settle: those that are [unchecked], or the one that only the user saw. */
    val open: Int get() = if (trouble == Trouble.UNSEEN) maxOf(1, unchecked) else unchecked

    /** The user has seen whether the [open] draws of the [plan] were made. If so, they gave what they should. */
    fun settle(plan: Plan, areMade: Boolean) {
        val kind = plan.draws[done].banner.ticket
        if (areMade) save(done + open, tickets[kind]?.let { mapOf(kind to it - open) } ?: emptyMap(), unchecked = 0) else save(done, emptyMap(), unchecked = 0)
        trouble = Trouble.NONE
    }

    fun plan(): Plan? = if (!file.exists()) null else try {
        PlanReader.read(file.readText())
    } catch (e: PlanException) {
        null // from another version of this app
    }

    /** Replaces the plan. Throws [PlanException] and keeps the old one when [text] isn't a good plan. */
    fun use(text: String) {
        PlanReader.read(text)
        file.writeText(text)
        startOver()
    }

    fun startOver() = progress.edit { clear() }

    /** Keeps the picture of a name that the user confirmed. It counts only on the same banner, as names can differ. */
    fun learn(item: String, banner: Banner, png: ByteArray) {
        names.mkdirs()
        File(names, "$item@${banner.id}.png").writeBytes(png)
    }

    /** The pictures that come with the app, and the ones the user confirmed. */
    fun references(): References = References().also { all ->
        for (picture in names.listFiles().orEmpty()) {
            val (item, banner) = picture.nameWithoutExtension.split("@").takeIf { it.size == 2 } ?: continue
            Banner.of(banner)?.takeIf { it.item(item) != null }?.let { all.learn(item, it, picture.readBytes()) }
        }
    }

    /** Whether a name can be told from the others without asking the user. */
    fun knows(item: String, banner: Banner): Boolean = References.isBundled(item, banner) || File(names, "$item@${banner.id}.png").exists()
}
