package io.github.xirba13.planclicker.core

/** A point on the phone's screen, in pixels. */
data class Spot(val x: Int, val y: Int)

/**
 * How well the name on screen matches a reference, from 0 to 1. [banner] is set when the game writes the item this
 * way on that banner only: Lucky Ticket G shows "XP 500000", the others "500000 XP".
 */
data class NameMatch(val item: String, val score: Double, val banner: Banner? = null)

/** What the game is showing. Every [Spot] is where to tap, not just where something was found. */
sealed interface Screen {
    /** An animation, a change of screen or anything else. [inGame]: the game's top bar is there and not darkened. */
    data class Unknown(val inGame: Boolean) : Screen

    /**
     * The banner screen. [tryOnce] is null while the button is greyed out, [tickets] when they can't be read.
     * [gapX] lies between the two roll buttons, where a tap does nothing. With one ticket left there is only the
     * right one, and the gap is beside it. [tryTen] is "Try 10 times!": with fewer tickets it says another number, and
     * then it's null. [storage] is the fridge.
     */
    data class Roll(
        val banner: Banner,
        val tabs: Map<Banner, Spot>,
        val tryOnce: Spot?,
        val tickets: Int?,
        val gapX: Int?,
        val tryTen: Spot? = null,
        val storage: Spot? = null,
    ) : Screen

    /**
     * A prize. [names] has every known name, best match first. [okX] is how far the "Ok" button reaches. [isPressed]: that
     * button is just being tapped, so it looks different, and nothing is known about the others.
     */
    data class Result(
        val names: List<NameMatch>,
        val ok: Spot,
        val okX: IntRange,
        val exchange: Spot?,
        val trade: Spot?,
        val isPressed: Boolean = false,
    ) : Screen

    /** "Exchange for NP or XP?" */
    data class NpOrXp(val np: Spot) : Screen

    /** "This will be exchanged for NP. Are you sure?" */
    data class NpConfirm(val yes: Spot) : Screen

    /** "Trade maxed-out Capsules?" */
    data class TradeConfirm(val yes: Spot) : Screen

    /** "Traded 1 capsule toward a Rare Ticket!", or as many as there were in the storage. Closed by a tap anywhere. */
    data object Traded : Screen

    /** "Sent to Cat Storage", after "Ok" on a cat or an upgrade that was drawn alone. */
    data class Sent(val ok: Spot) : Screen

    /**
     * "Unable to draw a Cat Capsule as there is no more space in the Cat Storage." It comes up instead of the roll, and
     * no ticket is used. For 10 draws at once, 10 spaces have to be free.
     */
    data class StorageFull(val ok: Spot) : Screen

    /** The Cat Storage. [useAll] and [exchangeAll] are null while they're greyed out, as when it's empty. */
    data class Storage(val useAll: Spot?, val exchangeAll: Spot?, val back: Spot) : Screen

    /**
     * "All capsules present in Storage will be activated." The "Yes" there would use up the upgrades, so it isn't even
     * told. [trade] is "Trade for Ticket", if it's there.
     */
    data class UseAll(val trade: Spot?, val no: Spot) : Screen

    /** "All maxed-out Capsules will be traded to receive Rare Ticket(s). Are you sure?" */
    data class TradeAll(val yes: Spot) : Screen

    /** "Everything will be exchanged. Do you want NP or XP?" */
    data class ExchangeAll(val np: Spot) : Screen

    /** "All units in Storage will be exchanged for NP. Are you sure?" */
    data class ExchangeAllConfirm(val yes: Spot) : Screen
}

/** One look at the phone's screen. [blank] is a point with no button on any of the known screens. */
data class Look(val timeMs: Long, val screen: Screen, val blank: Spot)
