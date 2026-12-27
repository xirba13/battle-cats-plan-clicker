package io.github.xirba13.planclicker.core

/**
 * How the app makes the draws. [makesTens]: ten at once, wherever the plan has ten in a row. [exchanges]: every prize is
 * exchanged right away, and the storage is never touched. The app saves a mode by its place here, so new ones go last.
 */
enum class Mode(val makesTens: Boolean, val exchanges: Boolean) {
    ONE_BY_ONE(makesTens = false, exchanges = true),

    /** All prizes go to the storage, which is emptied when it's full. */
    TEN_BY_TEN(makesTens = true, exchanges = false),
    TEN_EXCHANGED(makesTens = true, exchanges = true);

    fun allows(target: Target) = (makesTens || !target.isForTen) && (!exchanges || !target.isForStorage)
}

/**
 * Everything the app can tap. "Draw for Free!", "Use now", the XP exchanges and Cat Food are left out on purpose, so no
 * mistake elsewhere can ask for them. The rest is refused where [Mode.allows] says no.
 */
enum class Target(val label: String, val isForTen: Boolean = false, val isForStorage: Boolean = false) {
    TAB("the banner's tab"),
    TRY_ONCE("\"Try once!\""),
    SKIP("anywhere to skip the animation"),
    EXCHANGE("\"Exchange for NP/XP\""),
    EXCHANGE_NP("\"Exchange for NP\""),
    CONFIRM_NP("\"Yes\""),
    TRADE("\"Trade for Ticket\""),
    CONFIRM_TRADE("\"Yes\""),
    CLOSE_TRADED("anywhere to close the message"),
    OK("\"Ok\""),
    TRY_TEN("\"Try 10 times!\"", isForTen = true),
    CLOSE_SENT("\"Ok\""),
    CLOSE_FULL("\"Ok\"", isForStorage = true),
    OPEN_STORAGE("\"Storage\"", isForStorage = true),
    USE_ALL("\"Use all\"", isForStorage = true),
    TRADE_ALL("\"Trade for Ticket\"", isForStorage = true),
    USE_NONE("\"No\"", isForStorage = true),
    CONFIRM_TRADE_ALL("\"Yes\"", isForStorage = true),
    EXCHANGE_ALL("\"Exchange all for NP/XP\"", isForStorage = true),
    EXCHANGE_ALL_NP("\"Exchange for NP\"", isForStorage = true),
    CONFIRM_ALL_NP("\"Yes\"", isForStorage = true),
    LEAVE_STORAGE("the arrow back", isForStorage = true),
}

enum class Why {
    WRONG_ITEM, UNKNOWN_NAME, USER_SAID_NO, RESULT_MISSED, WRONG_COUNT, NO_TICKETS, NO_BANNER, NO_BUTTON, STORAGE_FULL,
    NO_REACTION, UNEXPECTED_SCREEN, TIMEOUT,
}

sealed interface Action {
    data object Wait : Action

    data class Tap(val target: Target, val spot: Spot) : Action

    /** [expected] has no reference image yet, so only the user can say whether this is it. See [Follower.answer]. */
    data class AskName(val expected: Item) : Action

    /**
     * The prizes of the draws at these [places] in the plan, counted from 0, were closed before the app could read them. So
     * only the user can say whether they were the expected ones. See [Follower.answer].
     */
    data class AskPrizes(val places: List<Int>) : Action

    /** The run is over and the screen was left as it is. [message] is written for the user. */
    data class Stop(val why: Why, val message: String) : Action

    /** Every draw of the plan is made. */
    data object Done : Action
}
