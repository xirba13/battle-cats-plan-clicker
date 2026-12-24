package io.github.xirba13.planclicker.core

/**
 * Whether the game is in front, so that a tap lands on it and on nothing else. That takes two sources, as neither is
 * enough. Android tells which app opened a window last, but it can be a small one beside the game. And the pictures
 * show the game, but they are always a little old.
 */
class Front(private val games: Set<String>) {
    enum class Place {
        /** Taps reach the game. */
        THERE,

        /** Not there yet, or perhaps just covered: don't tap. */
        UNSURE,

        /** It was there, and the user went on to something else. */
        LEFT,
    }

    /** The app whose window came up last, unless the pictures have shown since then that the game is still there. */
    private var last: String? = null
    private var openedMs = Long.MIN_VALUE / 2
    private var isShown = false
    private var wasSeen = false
    private var seenSince: Long? = null
    private var unseenSince: Long? = null

    /** An [app] has opened a window, or got back to one. */
    @Synchronized
    fun opened(app: String, timeMs: Long) {
        last = app
        openedMs = timeMs
        isShown = false
        seenSince = null
        unseenSince = null
    }

    /** To be asked once more right before a tap, as [opened] can come at any moment. */
    @Synchronized
    fun isThere(timeMs: Long): Boolean = isShown || last in games && timeMs - openedMs >= SETTLE_MS

    /**
     * [isGame]: the newest picture shows one of the game's screens that the reader knows. Only one that was taken after
     * a window has opened, at [pictureMs], can tell that it doesn't cover the game. If the pictures are stuck, none does.
     */
    @Synchronized
    fun look(timeMs: Long, isGame: Boolean, pictureMs: Long): Place {
        if (isGame && pictureMs > openedMs) {
            unseenSince = null
            seenSince = seenSince ?: timeMs
            wasSeen = true
        } else {
            seenSince = null
            unseenSince = unseenSince ?: timeMs
        }
        if (seenSince.isFor(BACK_MS, timeMs)) isShown = true
        return when {
            isThere(timeMs) -> Place.THERE
            // Someone who looks at the notifications hasn't left.
            last !in games && last != SYSTEM && wasSeen && unseenSince.isFor(LEFT_MS, timeMs) -> Place.LEFT
            else -> Place.UNSURE
        }
    }

    private fun Long?.isFor(ms: Long, now: Long) = this != null && now - this >= ms

    private companion object {
        /** Android's own windows: notifications, quick settings, volume. */
        const val SYSTEM = "com.android.systemui"

        /** A window that closes can still take touches for a moment. */
        const val SETTLE_MS = 500L

        /** Another app that opens covers the game much sooner than this. */
        const val BACK_MS = 2_000L
        const val LEFT_MS = 2_000L
    }
}
