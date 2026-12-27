package io.github.xirba13.planclicker.core

/** What the name on screen says about the prize that a draw should give. */
internal sealed interface Verdict {
    data object Expected : Verdict
    data class Other(val item: Item) : Verdict

    /** The name matches nothing known, and the expected item has no reference image to compare with. */
    data object NoReference : Verdict
    data object Unreadable : Verdict
}

internal fun judge(screen: Screen.Result, draw: Draw): Verdict {
    val names = screen.names.filter { draw.banner.item(it.item) != null && (it.banner == null || it.banner == draw.banner) }
    // If it's none of this banner's, the user may have drawn from another one.
    val item = clearest(names) ?: clearest(screen.names.filter { it.item != draw.item.id })
    return when {
        item == draw.item.id -> Verdict.Expected
        item != null -> Verdict.Other(checkNotNull(Banner.item(item)))
        screen.names.isNotEmpty() && names.none { it.item == draw.item.id } -> Verdict.NoReference
        else -> Verdict.Unreadable
    }
}

/** The item whose name matches well, and clearly better than any other. */
private fun clearest(names: List<NameMatch>): String? {
    val best = names.firstOrNull() ?: return null
    val second = names.firstOrNull { it.item != best.item }?.score ?: 0.0
    return best.item.takeIf { best.score >= MIN_SCORE && best.score - second >= MIN_LEAD }
}

/** The name that's on screen, if it can be read. It's always the same one for the same prize. */
internal val Screen.Result.name: String? get() = names.firstOrNull { it.score >= MIN_SCORE }?.item

internal fun Plan.title(draw: Draw): String = "Draw ${draws.indexOf(draw) + 1} (${draw.pos})"

/** What to say when a [draw] gave another item. [isOneOfTen]: ten were made at once. */
internal fun Plan.wrong(draw: Draw, given: Item, isOneOfTen: Boolean): String {
    val elsewhere = if (draw.banner.item(given.id) == null) ", which isn't on the ${draw.banner.label} banner" else ""
    val atOnce = if (isOneOfTen) " \"Try 10 times!\" makes 10 draws at once, so the 10 tickets are gone." else ""
    return "${title(draw)} should be ${draw.item.name}, but the game gave ${given.name}$elsewhere.$atOnce"
}

/** What to say when the user saw that the draws at these [places], counted from 0, gave something else. */
internal fun Plan.wrongByUser(places: List<Int>): String {
    val draw = draws[places[0]]
    return if (places.size == 1) "${title(draw)} should be ${draw.item.name}, and you said it wasn't."
    else "Draws ${numbers(places)} should give what's in the plan, and you said they didn't."
}

/** For which kind of prize the game asks this, or has just traded it. Null if it's another screen. */
internal val Screen.asksAbout: ItemKind?
    get() = when (this) {
        is Screen.NpOrXp, is Screen.NpConfirm -> ItemKind.CAT
        is Screen.TradeConfirm, Screen.Traded -> ItemKind.UPGRADE
        else -> null
    }

/** What to say when the storage is full, in the modes that don't touch it. */
internal fun Mode.storageFull(): String =
    if (makesTens) "The Cat Storage is too full for the next draws. Leave at least 10 empty spaces in it and start again."
    else "The Cat Storage is full, so the game can't draw anything. Leave at least one empty space in it and start again."

/** Such as "4 to 10", or "3, 5 and 6". The [places] are counted from 0. */
fun numbers(places: List<Int>): String = when {
    places.size > 2 && places.last() - places.first() == places.size - 1 -> "${places.first() + 1} to ${places.last() + 1}"
    places.size > 1 -> places.dropLast(1).joinToString { "${it + 1}" } + " and ${places.last() + 1}"
    else -> "${places.first() + 1}"
}

/** On phones the right name scores 0.989 or more, and the closest wrong one 0.921. */
private const val MIN_SCORE = 0.95
private const val MIN_LEAD = 0.03
