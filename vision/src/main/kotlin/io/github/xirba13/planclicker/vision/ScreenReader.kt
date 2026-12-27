package io.github.xirba13.planclicker.vision

import io.github.xirba13.planclicker.core.Banner
import io.github.xirba13.planclicker.core.NameMatch
import io.github.xirba13.planclicker.core.Screen
import io.github.xirba13.planclicker.core.Spot
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What one picture of the screen shows, and a point on it without any button. */
data class Reading(val screen: Screen, val blank: Spot)

/**
 * Says what the game is showing. It works on the screen scaled to 900 px high: the game scales by height only, so
 * there every button has the same size and height on all phones, and just its x has to be searched.
 *
 * Not for use from several threads at once.
 */
class ScreenReader(private val references: References) {
    private var name: Grey? = null
    private var nameBox: Picture? = null

    /** [picture] is the whole screen. */
    fun read(picture: Picture): Reading {
        name = null
        nameBox = null
        val blank = Spot(picture.width / 2, picture.height * 240 / Scaled.HEIGHT)
        if (picture.width < picture.height || picture.height < Scaled.HEIGHT / 3) return Reading(Screen.Unknown(false), blank)
        val frame = Frame(Scaled(picture), Scaled.HEIGHT.toDouble() / picture.height)
        return Reading(frame.screen(), frame.blankInStorage() ?: blank)
    }

    /** The name on the last screen read, as a PNG file for [References.learn]. Null if there wasn't any. */
    fun namePicture(): ByteArray? = name?.toPng()

    /** The same for people, as it looks in the game. The references are cut tightly, some even through a letter. */
    fun nameBoxPicture(): Picture? = nameBox

    /** Where a mark was found. It isn't [lit] when greyed out or behind a dialog. */
    private class Found(val x: Int, val y: Int, val lit: Boolean)

    private inner class Frame(private val shown: Scaled, private val scale: Double) {
        private val found = HashMap<Mark, Found?>()

        fun screen(): Screen = when {
            lit(Mark.EXCHANGE_NP) && lit(Mark.CLOSE) -> Screen.NpOrXp(spot(Mark.EXCHANGE_NP))
            lit(Mark.YES) && lit(Mark.CLOSE) -> Screen.NpConfirm(spot(Mark.YES))
            lit(Mark.YES_TRADE) && find(Mark.TRADE)?.lit == false -> Screen.TradeConfirm(spot(Mark.YES_TRADE))
            lit(Mark.TRADED) -> Screen.Traded
            lit(Mark.OK) -> result(find(Mark.OK)!!)
            lit(Mark.STORAGE) -> roll() ?: unknown()
            lit(Mark.STORAGE_FULL) && lit(Mark.MESSAGE_OK) -> Screen.StorageFull(spot(Mark.MESSAGE_OK))
            lit(Mark.SENT) && lit(Mark.MESSAGE_OK) -> Screen.Sent(spot(Mark.MESSAGE_OK))
            find(Mark.TITLE_STORAGE) != null -> storage() ?: unknown()
            else -> unknown()
        }

        /** There the middle is full of things that open when touched. But not the bar below, beside the arrow back. */
        fun blankInStorage(): Spot? {
            if (lit(Mark.TRADED)) find(Mark.TITLE_STORAGE) // that message comes up in both places
            return found[Mark.TITLE_STORAGE]?.let { spot(it.x + 222, 862) }
        }

        /** Behind the questions in the storage, its title is dark. Each has a "Yes", so the text has to be the right one. */
        private fun storage(): Screen? = when {
            lit(Mark.TITLE_STORAGE) -> if (!lit(Mark.BACK)) null else Screen.Storage(
                useAll = if (lit(Mark.USE_ALL)) spot(Mark.USE_ALL) else null,
                exchangeAll = if (lit(Mark.EXCHANGE_ALL)) spot(Mark.EXCHANGE_ALL) else null,
                back = spot(Mark.BACK),
            )
            lit(Mark.ACTIVATED) && lit(Mark.NO) -> Screen.UseAll(if (lit(Mark.TRADE_ALL)) spot(Mark.TRADE_ALL) else null, spot(Mark.NO))
            lit(Mark.RECEIVE) && lit(Mark.YES_TRADE_ALL) -> Screen.TradeAll(spot(Mark.YES_TRADE_ALL))
            lit(Mark.TRADED_ALL) -> Screen.Traded
            lit(Mark.EVERYTHING) && lit(Mark.EXCHANGE_ALL_NP) -> Screen.ExchangeAll(spot(Mark.EXCHANGE_ALL_NP))
            lit(Mark.UNITS) && lit(Mark.NP) && lit(Mark.YES_EXCHANGE_ALL) -> Screen.ExchangeAllConfirm(spot(Mark.YES_EXCHANGE_ALL))
            else -> null
        }

        private fun unknown(): Screen {
            val inGame = lit(Mark.TITLE_CAT) || lit(Mark.TITLE_LUCKY)
            return (if (inGame) pressedResult() else null) ?: Screen.Unknown(inGame)
        }

        /** "Ok" looks different while it's tapped. But it's always at the same distance from the middle, and so is the name. */
        private fun pressedResult(): Screen.Result? {
            val ok = Found(shown.width / 2 + 482, 758, lit = true)
            val names = nameLine(ok)?.let(::names)?.takeIf { it.first().score > MIN_NAME } ?: return null
            return Screen.Result(names, spot(ok.x, ok.y), okX(ok), exchange = null, trade = null, isPressed = true)
        }

        private fun result(ok: Found): Screen.Result {
            val line = nameLine(ok).also { name = it }
            if (line != null) nameBox = max(0, ok.x - 728).let { shown.pixels(it until it + 500, ok.y - 50 until ok.y + 40).toPicture() }
            return Screen.Result(
                if (line == null) emptyList() else names(line),
                spot(ok.x, ok.y),
                okX(ok),
                exchange = if (lit(Mark.EXCHANGE)) spot(Mark.EXCHANGE) else null,
                trade = if (lit(Mark.TRADE)) spot(Mark.TRADE) else null,
            )
        }

        private fun names(line: Grey) = references.names.map { NameMatch(it.item, similarity(line, it.picture), it.banner) }.sortedByDescending { it.score }

        private fun okX(ok: Found) = spot(ok.x - OK_REACH, 0).x..spot(ok.x + OK_REACH, 0).x

        /** The chosen tab has a yellow or a magenta ring. While one banner wipes over another there can be none or two. */
        private fun roll(): Screen.Roll? {
            val tabs = TABS.keys.filter { find(it) != null }
            val chosen = tabs.filter { hasRing(find(it)!!) }
            if (chosen.size != 1) return null
            val once = find(Mark.TRY_ONCE)
            // Two ways to tell where the gap between the roll buttons is. If they disagree, neither is used.
            val gap = find(Mark.INFO)?.let { it.x - 327 }?.takeIf { once != null && (abs(once.x + 183 - it) <= 8 || abs(once.x - 196 - it) <= 8) }
            val tickets = tickets()
            // With fewer tickets the button says how many, and "3" isn't that different from "10". So both have to fit.
            val ten = if (tickets != null && tickets >= 10 && lit(Mark.TEN)) find(Mark.TEN) else null
            return Screen.Roll(
                TABS.getValue(chosen.single()),
                tabs.associate { TABS.getValue(it) to spot(it) },
                tryOnce = if (once?.lit == true) spot(once.x, 750) else null,
                tickets = tickets,
                gapX = gap?.let { spot(it, 0).x },
                tryTen = ten?.let { spot(it.x, 750) },
                storage = spot(Mark.STORAGE),
            )
        }

        private fun hasRing(tab: Found) = shown.pixels(tab.x - 45 until tab.x + 45, 83 until 88)
            .share { isYellow(it) || isMagenta(it) } > 0.6

        private fun Pixels.isYellow(i: Int) = red(i) > 190 && green(i) > 180 && blue(i) < 100
        private fun Pixels.isMagenta(i: Int) = red(i) > 170 && green(i) < 100 && blue(i) > 170

        private fun lit(mark: Mark) = find(mark)?.lit == true

        private fun spot(mark: Mark) = find(mark)!!.let { spot(it.x, it.y) }

        private fun spot(x: Int, y: Int) = Spot((x / scale).roundToInt(), (y / scale).roundToInt())

        /** Searched only when asked for, and only once. */
        private fun find(mark: Mark): Found? {
            if (mark !in found) found[mark] = search(mark)
            return found[mark]
        }

        private fun search(mark: Mark): Found? {
            val picture = references.marks.getValue(mark)
            // At a quarter of the size, then around the best places at half, and around the best of those at full size.
            // Until then only the place counts. On every screenshot, the right one is the best from the beginning.
            val rows = picture.quarterTop - SLACK / 4..picture.quarterTop + SLACK / 4
            val places = shown.quarter(rows.first until rows.last + picture.quarter.height).candidates(picture.quarter, rows, MIN_QUARTER, count = 3)
            val top = mark.top - SLACK
            val rough = places.map { around(picture.half, it * 2, 3, top / 2..top / 2 + SLACK + 1, size = 2) }
                .maxByOrNull { it.score }?.takeIf { it.score > MIN_ROUGH } ?: return null
            val best = around(picture.full, rough.x * 2, 2, max(top, rough.y * 2 - 2)..min(top + 2 * SLACK, rough.y * 2 + 2), size = 1)
            if (best.score <= MIN_MARK) return null
            val x = best.x + picture.full.width / 2
            val y = best.y + picture.full.height / 2
            // Text and outlines are bright while a button is lit. Behind a dialog nothing is.
            return Found(x, y, lit = shown.pixels(x - 40 until x + 40, y - 25 until y + 25).share { brightest(it) >= 200 } > 0.1)
        }

        /** The best place for [part] in [rows] and up to [reach] to either side of [x], all in pixels of this [size]. */
        private fun around(part: Grey, x: Int, reach: Int, rows: IntRange, size: Int): Place {
            val left = max(0, x - reach)
            val right = min(shown.width / size, x + reach + part.width)
            val place = shown.grey(left, rows.first, right - left, rows.last - rows.first + part.height, size).best(part)
            return Place(left + place.x, rows.first + place.y, place.score)
        }

        /** The number in the black pill at the bottom. Null when any digit isn't clear. */
        private fun tickets(): Int? = PILL_ROWS.firstNotNullOfOrNull { (row, toDigit) ->
            blackEnds(row).firstNotNullOfOrNull { number(it - toDigit) }
        }

        /** Where the black parts of a [row] end that are as long as the pill. */
        private fun blackEnds(row: Int): List<Int> {
            val line = shown.pixels(0 until shown.width, row..row)
            val ends = mutableListOf<Int>()
            var start = 0
            for (x in 0..line.width) {
                if (x < line.width && line.brightest(x) < 45) continue
                if (x - start in 151..209) ends += x
                start = x + 1
            }
            return ends
        }

        /** The number whose last digit begins at [x]. */
        private fun number(x: Int): Int? {
            var number = 0
            for (i in 0..3) {
                val digit = digit(x - 41 * i)
                // The fourth place is on the ticket's picture, so there only a clear digit counts.
                if (digit == NO_DIGIT && i > 0 || digit == UNCLEAR && i == 3) break
                if (digit == NO_DIGIT || digit == UNCLEAR) return null
                number += digit * listOf(1, 10, 100, 1000)[i]
            }
            return number
        }

        private fun digit(left: Int): Int {
            val cell = shown.pixels(left - 4 until left + 38, 838 until 892)
            if (cell.width < 42) return UNCLEAR
            // Digits run from yellow to orange: a lot of red and no blue.
            val red = ByteArray(cell.size) { (if (cell.blue(it) < 110) cell.red(it) else 0).toByte() }
            if (red.count { (it.toInt() and 0xFF) > 150 } < 0.05 * red.size) return NO_DIGIT
            val picture = Grey(cell.width, cell.height, red)
            val scores = references.digits.map { picture.best(it).score }
            val order = scores.indices.sortedByDescending { scores[it] }
            return if (scores[order[0]] >= 0.93 && scores[order[0]] - scores[order[1]] >= 0.03) order[0] else UNCLEAR
        }

        /** The first line of text in the name box, which is left of the "Ok" button. */
        private fun nameLine(ok: Found): Grey? {
            val left = max(0, ok.x - 700)
            val top = ok.y - 50
            val box = shown.pixels(left until ok.x - 95, top until ok.y + 45)
            val white = BooleanArray(box.size) { box.darkest(it) > 140 && box.brightest(it) - box.darkest(it) < 45 }
            // Letters: neither specks nor the frame, and not the picture at the left or the frame at the right.
            val letters = blobs(white, box.width).filter {
                it.width < 45 && it.height in 4..44 && it.area > 8 && it.centreX > 70 && it.centreX < 535
            }
            val first = letters.filter { it.height >= 14 }.minOfOrNull { it.y } ?: return null
            val line = letters.filter { it.centreY >= first - 4 && it.centreY <= first + 28 }
            if (line.isEmpty()) return null
            val from = max(0, line.minOf { it.x } - 2)
            val to = min(box.width, line.maxOf { it.x + it.width } + 2)
            val y = max(0, first - 2)
            return shown.grey(left + from, top + y, to - from, min(first + 30, box.height) - y)
        }
    }

    /** The width alone tells "Cat" from "Tank Cat", which the comparison would find inside it. */
    private fun similarity(line: Grey, name: Grey): Double {
        if (abs(line.width - name.width) > 8) return 0.0
        val sorted = IntArray(line.pixels.size) { line.pixels[it].toInt() and 0xFF }.also { it.sort() }
        val middle = (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
        val canvas = Grey(max(line.width, name.width) + 12, 44)
        canvas.pixels.fill(middle.toByte())
        canvas.put(6, 6, line)
        // Both are cut 2 px above their first letter, so a name fits there or not at all.
        return canvas.best(name.part(0, 2, name.width, min(28, name.height) - 2), rows = 8 - SLACK..8 + SLACK).score
    }

    private companion object {
        /**
         * Rows that cross the pill above or below its digits, where it's black from end to end, and how far the last
         * digit begins from the end there. The pill is round, so every row has its own distance.
         */
        val PILL_ROWS = listOf(839 to 47, 838 to 45, 840 to 49, 891 to 43, 892 to 41)
        /** Rounding moves a mark by a pixel or two. */
        const val SLACK = 4
        /** On all phones the right place scores 0.95 or more, and the best wrong one 0.76. */
        const val MIN_MARK = 0.85
        const val MIN_ROUGH = 0.6
        /** There the right place scores 0.63 or more. */
        const val MIN_QUARTER = 0.4
        const val OK_REACH = 100
        const val MIN_NAME = 0.95
        const val NO_DIGIT = -1
        const val UNCLEAR = -2
    }
}
