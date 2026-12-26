package io.github.xirba13.planclicker.core

/**
 * Everything the app can tap. "Try 10 times!", "Draw for Free!", "Use now", the XP exchanges, Cat Food and Storage
 * are left out on purpose, so no mistake elsewhere can ask for them.
 */
enum class Target(val label: String) {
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
}

enum class Why {
    WRONG_ITEM, UNKNOWN_NAME, USER_SAID_NO, RESULT_MISSED, WRONG_COUNT, NO_TICKETS, NO_BANNER, NO_BUTTON, STORAGE_FULL,
    NO_REACTION, UNEXPECTED_SCREEN, TIMEOUT,
}

sealed interface Action {
    data object Wait : Action

    data class Tap(val target: Target, val spot: Spot) : Action

    /** [expected] has no reference image yet, so only the user can say whether this is it. See [PlanRunner.answer]. */
    data class AskName(val expected: Item) : Action

    /** The run is over and the screen was left as it is. [message] is written for the user. */
    data class Stop(val why: Why, val message: String) : Action

    /** Every draw of the plan is made. */
    data object Done : Action
}
