package io.github.xirba13.planclicker.core

/**
 * The way through a full storage: all upgrades in it are traded for tickets, and then all cats for NP. Each step goes by a
 * screen that was recognised by its text, as several of the questions have a "Yes".
 */
internal class Cleanup {
    private var upgrades = false
    private var cats = false

    /** Everything is done. What's left is the way back to the banners. */
    var isLeaving = false
        private set

    /** What to tap on this [screen], or null if there is nothing yet. [sure]: it has looked like this for a while. */
    fun next(screen: Screen, blank: Spot, sure: Boolean): Action.Tap? = when (screen) {
        is Screen.StorageFull -> Action.Tap(Target.CLOSE_FULL, screen.ok)
        is Screen.Roll -> screen.storage?.takeIf { !isLeaving }?.let { Action.Tap(Target.OPEN_STORAGE, it) }
        is Screen.Storage -> when {
            !upgrades && screen.useAll != null -> Action.Tap(Target.USE_ALL, screen.useAll)
            !cats && screen.exchangeAll != null -> Action.Tap(Target.EXCHANGE_ALL, screen.exchangeAll)
            // Without anything to do, the buttons are greyed out. But they may also just not be there yet.
            !(upgrades && cats) && !sure -> null
            else -> {
                isLeaving = true
                Action.Tap(Target.LEAVE_STORAGE, screen.back)
            }
        }
        is Screen.UseAll -> when {
            !upgrades && screen.trade != null -> Action.Tap(Target.TRADE_ALL, screen.trade)
            !upgrades && !sure -> null
            else -> {
                upgrades = true // there are none
                Action.Tap(Target.USE_NONE, screen.no)
            }
        }
        is Screen.TradeAll -> {
            upgrades = true
            Action.Tap(Target.CONFIRM_TRADE_ALL, screen.yes)
        }
        Screen.Traded -> Action.Tap(Target.CLOSE_TRADED, blank)
        is Screen.ExchangeAll -> Action.Tap(Target.EXCHANGE_ALL_NP, screen.np)
        is Screen.ExchangeAllConfirm -> {
            cats = true
            Action.Tap(Target.CONFIRM_ALL_NP, screen.yes)
        }
        else -> null
    }
}
