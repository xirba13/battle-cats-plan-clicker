package io.github.xirba13.planclicker.core

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/** The file can't be used. [message] is written for the user. */
class PlanException(message: String) : Exception(message)

/**
 * Reads the file made by the site's "Export for auto-clicker" button. Everything is checked here, before any ticket
 * is at risk, so the rest of the app can trust a [Plan].
 */
object PlanReader {
    private const val FORMAT = "battle-cats-normal-gacha-plan"
    private const val VERSION = 1L
    private const val MAX_SEED = 0xFFFFFFFFL
    private const val MAX_TICKETS = 9999L // the site's own limit

    fun read(text: String): Plan {
        val root = try {
            Json.parseToJsonElement(text.removePrefix("\uFEFF")) as? JsonObject
        } catch (e: SerializationException) {
            null
        }
        if (root == null || root.text("format") != FORMAT) {
            throw PlanException("This isn't a plan from the gacha explorer. Use the file its \"Export for auto-clicker\" button downloads.")
        }
        val version = root.number("version", 1..Long.MAX_VALUE) ?: damaged("it has no version")
        if (version > VERSION) throw PlanException("This plan comes from a newer version of the site. Update this app to use it.")

        val start = root["start"] as? JsonObject ?: damaged("it has no starting point")
        val lastItem = start.text("lastItem") ?: ""
        if (lastItem.isNotEmpty() && Banner.item(lastItem) == null) damaged("its last item, \"$lastItem\", is unknown")

        val rows = root["draws"] as? JsonArray ?: damaged("it has no draws")
        if (rows.isEmpty()) throw PlanException("This plan has no draws left.")
        val draws = rows.mapIndexed { i, row -> draw(i + 1, row) }
        val uses = tickets(root["uses"])
        if (Ticket.entries.any { t -> draws.count { it.banner.ticket == t } != uses[t] }) {
            damaged("its draws don't add up to the tickets it says it uses")
        }

        return Plan(
            // The app opens it, so it has to be a web page and nothing else.
            link = root.text("link")?.takeIf { it.startsWith("https://") || it.startsWith("http://") } ?: "",
            seed = start.number("seed", 0..MAX_SEED) ?: damaged("it has no starting seed"),
            lastItem = lastItem,
            tickets = tickets(start["tickets"]),
            draws = draws,
        )
    }

    private fun draw(number: Int, row: JsonElement): Draw {
        val o = row as? JsonObject ?: damaged("draw $number isn't readable")
        val pos = o.text("pos")?.takeIf { it.isNotBlank() } ?: damaged("draw $number has no position")
        val bannerId = o.text("banner") ?: damaged("draw $number has no banner")
        val itemId = o.text("item") ?: damaged("draw $number has no item")
        val banner = Banner.of(bannerId)
            ?: throw PlanException("Draw $number ($pos) uses the banner \"$bannerId\", which this app doesn't know.")
        val item = banner.item(itemId)
            ?: throw PlanException("Draw $number ($pos) expects \"$itemId\", which this app doesn't know on ${banner.label}.")
        val seed = o.number("seed", 0..MAX_SEED) ?: damaged("draw $number has no seed")
        return Draw(pos, banner, item, seed, target = (o["target"] as? JsonPrimitive)?.booleanOrNull == true)
    }

    private fun tickets(element: JsonElement?): Map<Ticket, Int> {
        val o = element as? JsonObject ?: damaged("its ticket numbers are missing")
        return Ticket.entries.associateWith { t ->
            (o.number(t.key, 0..MAX_TICKETS) ?: damaged("its number of ${t.label} tickets is missing")).toInt()
        }
    }

    private fun JsonObject.text(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun JsonObject.number(key: String, range: LongRange): Long? =
        (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull?.takeIf { it in range }

    private fun damaged(why: String): Nothing =
        throw PlanException("This plan file is damaged: $why. Export it again.")
}
