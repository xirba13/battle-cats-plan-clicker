package io.github.xirba13.planclicker.vision

import io.github.xirba13.planclicker.core.Banner
import io.github.xirba13.planclicker.core.FakeGame
import io.github.xirba13.planclicker.core.ItemKind
import io.github.xirba13.planclicker.core.Layout
import io.github.xirba13.planclicker.core.Plan
import io.github.xirba13.planclicker.core.Screen
import io.github.xirba13.planclicker.core.Spot
import io.github.xirba13.planclicker.core.Ticket
import java.io.File
import kotlin.math.abs

/**
 * Real screenshots, and what each one shows. The pictures aren't part of this project: [folder] has to hold the files
 * named in `screenshots.tsv`. Runs on a PC and on a phone, which each [open] them their own way. [prepare] can still
 * change them, to try screens of other sizes.
 */
class Screenshots(
    private val folder: File,
    private val reader: ScreenReader,
    private val open: (File) -> Picture,
    private val prepare: (Picture) -> Picture = { it },
) {
    private val layouts = mapOf(
        "emulator" to Layout("emulator", 0, 1600),
        "internet/Catseyes capsules.png" to Layout("internet", 0, 1600),
        "internet/Catfruit capsules.jpeg" to Layout("internet", 109, 1840),
        "internet/Result Epic Catfruit.webp" to Layout("internet", 75, 1825),
        "redmi note 12 pro 5g" to Layout("redmi note 12", 126, 1875),
        "redmi note 8t" to Layout("redmi note 8t", 101, 1850),
        "samsung s26" to Layout("s26", 127, 1823),
    )

    private var lowest = 1.0
    private var lead = 1.0
    private val times = sortedMapOf<String, MutableList<Double>>()
    private var count = 0

    /** What to be proud of, or worried about, after [problems]. */
    val summary: String
        get() = "%d screenshots, lowest right name %.3f, smallest lead %.3f, median ms to read: ".format(count, lowest, lead) +
            times.map { (kind, ms) -> "$kind %.0f".format(ms.sorted()[ms.size / 2]) }

    /** Everything the reader gets wrong. Every spot it offers must also be on the right button. */
    fun problems(): List<String> = checkNotNull(javaClass.getResource("/screenshots.tsv")).readText().lines().filter { it.isNotEmpty() }
        .flatMap { line -> line.split("\t").let { (path, shown) -> check(path, shown).map { "$path should be $shown: $it" } } }

    private fun screen(path: String): Picture {
        val picture = open(folder.resolve(path))
        return when {
            // These include the emulator window's frame.
            path.startsWith("emulator/") -> picture.rows(1600, 900, left = 1, top = 40)
            // The top 769 rows of a screen 1080 high.
            path.endsWith("Catfruit capsules.jpeg") -> picture.rows(picture.width, 1080)
            else -> picture
        }
    }

    private fun Picture.rows(width: Int, height: Int, left: Int = 0, top: Int = 0) = Picture(width, height).also {
        for (y in 0 until minOf(height, this.height - top)) {
            val from = (top + y) * this.width + left
            pixels.copyInto(it.pixels, y * width, from, from + width)
        }
    }

    private fun check(path: String, shown: String): List<String> {
        val problems = mutableListOf<String>()
        val picture = prepare(screen(path))
        val start = System.nanoTime()
        val (screen, blank) = reader.read(picture)
        times.getOrPut(shown.substringBefore(" ")) { mutableListOf() } += (System.nanoTime() - start) / 1e6
        count++
        val height = picture.height

        // The pretend game thinks in units of a screen 900 px high.
        fun units(spot: Spot) = Spot(spot.x * 900 / height, spot.y * 900 / height)
        fun on(button: String, spot: Spot?, game: FakeGame) {
            val name = spot?.let { game.nameAt(units(it)) }
            if (name != button) problems += "$button is said to be at $spot, where there is $name"
        }
        val layout = layouts[path] ?: layouts.getValue(path.substringBefore("/"))
        fun game(banner: Banner = Banner.NORMAL_PLUS, tickets: Int = 20, missing: Set<Banner> = emptySet()) = FakeGame(
            Plan("", 0, "", emptyMap(), emptyList()),
            Ticket.entries.associateWith { if (it == banner.ticket) tickets else 5 }.toMutableMap(),
            banner, layout, missingTabs = missing, stored = listOf(Banner.item("cat")!!, Banner.item("study")!!),
        )

        val words = shown.split(" ")
        when (words[0]) {
            "unknown" -> if (screen != Screen.Unknown(inGame = false)) problems += "$screen"
            // Without its bottom part, this one is a banner screen that isn't there yet.
            "part" -> if (screen != Screen.Unknown(inGame = true)) problems += "$screen"
            "roll" -> {
                val banner = Banner.of(words[1])!!
                if (screen !is Screen.Roll || screen.banner != banner || screen.tickets != words[2].toInt()) return listOf("$screen")
                // A tab is missing in some, and the pretend game leaves out Lucky at 0 tickets.
                val tabs = screen.tabs.keys
                val game = game(banner, maxOf(1, words[2].toInt()), Banner.entries.toSet() - tabs)
                if (!tabs.containsAll(listOf(Banner.NORMAL_PLUS, Banner.CATSEYE, banner))) problems += "tabs $tabs"
                for ((b, spot) in screen.tabs) on("tab ${b.id}", spot, game)
                if (words[2] == "0") {
                    if (screen.tryOnce != null) problems += "a \"Try once!\""
                } else {
                    on("Try once!", screen.tryOnce, game)
                    if (words[2].toInt() >= 10) on("Try 10 times!", screen.tryTen, game) else if (screen.tryTen != null) problems += "a \"Try 10 times!\""
                    on("Storage", screen.storage, game)
                    val gap = screen.gapX?.let { units(Spot(it, 0)).x } ?: return problems + "no gap"
                    for (x in gap - 8..gap + 8) for (y in 675..815) if (game.nameAt(Spot(x, y)) != null) problems += "no gap at $x, $y"
                    if (abs(gap - (layout.right - 375)) > 3) problems += "gap at $gap"
                }
                if (game.nameAt(units(blank)) != null) problems += "not blank: $blank"
            }
            "result" -> {
                val best = (screen as? Screen.Result)?.names?.firstOrNull() ?: return listOf("$screen")
                val item = if (words[1] == "?") null else Banner.item(words[1])!!
                if (item == null) {
                    if (best.score > 0.5) problems += "taken for $best"
                } else {
                    if (best.item != item.id) problems += "$best"
                    lowest = minOf(lowest, best.score)
                    lead = minOf(lead, best.score - screen.names.first { it.item != item.id }.score)
                }
                val game = game().also { it.show(item ?: Banner.CATFRUIT.item("epic-catfruit")!!) }
                val kind = item?.kind ?: ItemKind.ITEM
                on("Ok", screen.ok, game)
                for (x in listOf(screen.okX.first, screen.okX.last)) on("Ok", screen.ok.copy(x = x), game)
                if (kind == ItemKind.CAT) on("Exchange for NP/XP", screen.exchange, game) else if (screen.exchange != null) problems += "an exchange"
                if (kind == ItemKind.UPGRADE) on("Trade for Ticket", screen.trade, game) else if (screen.trade != null) problems += "a trade"
                if (game.nameAt(units(blank)) != null) problems += "not blank: $blank"
                val box = reader.nameBoxPicture()!!
                val green = Grey(box.width, box.height, ByteArray(box.pixels.size) { (box.pixels[it] shr 8).toByte() })
                if (green.best(greyFromPng(reader.namePicture()!!)).score < 0.98) problems += "the name isn't in the picture of its box"
            }
            "np-or-xp" -> {
                val game = game().also { it.show(Banner.item("cat")!!, "Exchange for NP/XP") }
                if (screen is Screen.NpOrXp) on("Exchange for NP", screen.np, game) else problems += "$screen"
            }
            "np-confirm" -> {
                val game = game().also { it.show(Banner.item("cat")!!, "Exchange for NP/XP", "Exchange for NP") }
                if (screen is Screen.NpConfirm) on("Yes, for NP", screen.yes, game) else problems += "$screen"
            }
            "trade-confirm" -> {
                val game = game().also { it.show(Banner.item("study")!!, "Trade for Ticket") }
                if (screen is Screen.TradeConfirm) on("Yes, trade", screen.yes, game) else problems += "$screen"
            }
            "traded" -> {
                if (screen != Screen.Traded) problems += "$screen"
                // A late tap can still hit what's behind the message.
                val game = game().also { if (path.contains("/10/")) it.showStorage() else it.backToBanners() }
                if (game.nameAt(units(blank)) != null) problems += "not blank: $blank"
            }
            "storage-full" -> if (screen is Screen.StorageFull) on("Ok, it's full", screen.ok, game().also { it.showFull() }) else problems += "$screen"
            "sent" -> if (screen is Screen.Sent) on("Ok, sent", screen.ok, game().also { it.showSent() }) else problems += "$screen"
            "storage" -> {
                val game = game().also { it.showStorage() }
                if (screen !is Screen.Storage) return listOf("$screen")
                on("Use all", screen.useAll, game)
                on("Exchange all", screen.exchangeAll, game)
                on("arrow back", screen.back, game)
                if (game.nameAt(units(blank)) != null) problems += "not blank: $blank"
            }
            "use-all" -> {
                val game = game().also { it.showStorage("Use all") }
                if (screen !is Screen.UseAll) return listOf("$screen")
                on("Trade all", screen.trade, game)
                on("No, use none", screen.no, game)
            }
            "trade-all" -> if (screen is Screen.TradeAll) on("Yes, trade all", screen.yes, game().also { it.showStorage("Use all", "Trade all") }) else problems += "$screen"
            "exchange-all" -> if (screen is Screen.ExchangeAll) on("Exchange all for NP", screen.np, game().also { it.showStorage("Exchange all") }) else problems += "$screen"
            "exchange-all-confirm" -> {
                val game = game().also { it.showStorage("Exchange all", "Exchange all for NP") }
                if (screen is Screen.ExchangeAllConfirm) on("Yes, all for NP", screen.yes, game) else problems += "$screen"
            }
            else -> error(shown)
        }
        return problems
    }
}
