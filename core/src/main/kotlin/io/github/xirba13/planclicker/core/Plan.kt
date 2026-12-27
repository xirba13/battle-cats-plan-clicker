package io.github.xirba13.planclicker.core

/** One roll of the plan. [seed] is the game's seed right after it. */
data class Draw(val pos: String, val banner: Banner, val item: Item, val seed: Long, val target: Boolean)

/** A plan exported by Battle Cats Normal Gacha Explorer, already checked by [PlanReader]. */
data class Plan(
    val link: String,
    val seed: Long,
    val lastItem: String,
    val tickets: Map<Ticket, Int>,
    val draws: List<Draw>,
) {
    /**
     * The site's link for carrying on after the first [done] draws: same settings, with the seed, last item and
     * tickets as they are then. Null if the plan came without a link.
     */
    fun linkAfter(done: Int): String? {
        if (link.isEmpty()) return null
        val (site, hash) = link.split("#", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        val spent = draws.take(done).groupingBy { it.banner.ticket }.eachCount()
        val last = if (done > 0) draws[done - 1].item.id else lastItem
        val now = buildMap {
            put("s", (if (done > 0) draws[done - 1].seed else seed).toString())
            if (last.isNotEmpty()) put("last", last)
            put("t", Ticket.entries.joinToString(".") { "${(tickets[it] ?: 0) - (spent[it] ?: 0)}" })
        }
        val kept = hash.split("&").filter { it.isNotEmpty() && it.substringBefore("=") !in setOf("s", "last", "t") }
        return "$site#" + (now.map { "${it.key}=${it.value}" } + kept).joinToString("&")
    }

    /** Whether the draws from [place] on, counted from 0, can be made at once: [TEN] in a row on the same banner. */
    fun areTenAt(place: Int): Boolean =
        draws.subList(place, minOf(place + TEN, draws.size)).let { ten -> ten.size == TEN && ten.all { it.banner == ten[0].banner } }

    /** How many times that is so for what's left after the first [done] draws. */
    fun tensAfter(done: Int): Int {
        var place = done
        var tens = 0
        while (place < draws.size) if (areTenAt(place)) { tens++; place += TEN } else place++
        return tens
    }

    companion object {
        const val TEN = 10
    }
}
