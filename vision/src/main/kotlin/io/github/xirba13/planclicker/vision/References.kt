package io.github.xirba13.planclicker.vision

import io.github.xirba13.planclicker.core.Banner

/**
 * A picture the reader looks for, and the height of its top edge. That height is the same on every phone. Some buttons
 * look the same at two heights.
 */
internal enum class Mark(val file: String, val top: Int) {
    TITLE_CAT("title_cat", 12),
    TITLE_LUCKY("title_lucky", 12),
    INFO("info", 85),
    TAB_NORMAL("tab_n", 96),
    TAB_NORMAL_PLUS("tab_np", 88),
    TAB_CATFRUIT("tab_cf", 96),
    TAB_CATSEYE("tab_ce", 86),
    TAB_LUCKY("tab_lt", 88),
    TAB_LUCKY_G("tab_ltg", 88),
    STORAGE("storage", 685),
    TRY_ONCE("tryonce", 668),
    OK("ok", 728),
    EXCHANGE("npxp", 700),
    TRADE("trade", 700),
    CLOSE("X", 375),
    EXCHANGE_NP("exNP", 718),
    YES("yes", 718),
    YES_TRADE("yes_trade", 578),
    TRADED("traded", 403),
    TEN("ten", 668),
    STORAGE_FULL("storage_full", 416),
    SENT("sent", 392),
    MESSAGE_OK("ok", 571),
    TITLE_STORAGE("title_storage", 12),
    USE_ALL("use_all", 840),
    EXCHANGE_ALL("exchange_all", 840),
    BACK("back", 768),
    ACTIVATED("activated", 328),
    TRADE_ALL("trade_all", 528),
    NO("no", 516),
    RECEIVE("receive", 528),
    YES_TRADE_ALL("yes_trade", 710),
    TRADED_ALL("traded_all", 403),
    EVERYTHING("everything", 304),
    EXCHANGE_ALL_NP("exNP", 521),
    UNITS("units", 268),
    NP("np", 196),
    YES_EXCHANGE_ALL("yes", 521),
}

/** A mark's picture, and the same at half and at a quarter of the size, where there's much less to compare. */
internal class MarkPicture(val full: Grey, top: Int) {
    val half = full.shrunk(2)

    /** The first of its rows that begins together with one of the screen's. */
    val quarterTop = (top + 3) / 4
    val quarter = (quarterTop * 4 - top).let { full.part(0, it, full.width, full.height - it) }.shrunk(4)
}

/** How a name looks. [banner] is set when it only counts there. */
internal class NamePicture(val item: String, val banner: Banner?, val picture: Grey)

/**
 * The pictures the screen is compared with, all in grey and cut from a screen 900 px high. [open] gives a file of the
 * `reference` folder, or null when it doesn't exist.
 */
class References(open: (String) -> ByteArray? = ::bundled) {
    internal val marks: Map<Mark, MarkPicture> =
        Mark.entries.associateWith { MarkPicture(greyFromPng(checkNotNull(open("buttons/${it.file}.png")) { it.file }), it.top) }
    internal val digits: List<Grey> = (0..9).map { greyFromPng(checkNotNull(open("digits/$it.png")) { "digit $it" }) }
    internal val names: MutableList<NamePicture> = Banner.entries.flatMap { it.pool }.map { it.id }.distinct()
        .mapNotNull { id -> open("names/$id.png")?.let { NamePicture(id, ONLY_ON[id], greyFromPng(it)) } }
        .toMutableList()

    /** Adds the name of [item] as [banner] writes it: a picture from [ScreenReader.namePicture] that the user confirmed. */
    fun learn(item: String, banner: Banner, png: ByteArray) {
        names += NamePicture(item, banner, greyFromPng(png))
    }

    /** Whether the reader can tell [item] from the others on [banner]. */
    fun knows(item: String, banner: Banner): Boolean = names.any { it.item == item && (it.banner == null || it.banner == banner) }

    companion object {
        /** Whether [item]'s name on [banner] is among the pictures that come with the app. */
        fun isBundled(item: String, banner: Banner): Boolean =
            ONLY_ON[item].let { it == null || it == banner } && References::class.java.getResource("/reference/names/$item.png") != null

        /** Lucky Ticket G writes "XP 500000", the other banners "500000 XP". */
        private val ONLY_ON = mapOf("500k-xp" to Banner.LUCKY_G)

        private fun bundled(path: String): ByteArray? =
            References::class.java.getResourceAsStream("/reference/$path")?.use { it.readBytes() }
    }
}

internal val TABS = mapOf(
    Mark.TAB_NORMAL to Banner.NORMAL,
    Mark.TAB_NORMAL_PLUS to Banner.NORMAL_PLUS,
    Mark.TAB_CATFRUIT to Banner.CATFRUIT,
    Mark.TAB_CATSEYE to Banner.CATSEYE,
    Mark.TAB_LUCKY to Banner.LUCKY,
    Mark.TAB_LUCKY_G to Banner.LUCKY_G,
)
