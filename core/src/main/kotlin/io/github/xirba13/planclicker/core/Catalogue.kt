package io.github.xirba13.planclicker.core

/** What pays for a draw. [key] is its name in the plan file. */
enum class Ticket(val key: String, val label: String) {
    NORMAL("normal", "normal"),
    LUCKY("lucky", "Lucky"),
    LUCKY_G("luckyG", "Lucky G"),
}

/** Decides how a result is closed: cats become NP, base upgrades become tickets, the rest is just accepted. */
enum class ItemKind { CAT, UPGRADE, ITEM }

data class Item(val id: String, val name: String, val kind: ItemKind)

private val BASIC_CATS = listOf(
    "Cat", "Tank Cat", "Axe Cat", "Gross Cat", "Cow Cat", "Bird Cat", "Fish Cat", "Lizard Cat", "Titan Cat",
)
private val LIL_CATS = BASIC_CATS.map { "Li'l $it" }
private val CATS = BASIC_CATS + "Superfeline" + LIL_CATS
private val UPGRADES = listOf(
    "Cat Cannon Attack", "Cat Cannon Charge", "Worker Cat Rate", "Worker Cat Wallet", "Base Defense",
    "Research", "Accounting", "Study", "Cat Energy",
)
private val FRUIT_COLOURS = listOf("Purple", "Red", "Blue", "Green", "Yellow")

/**
 * The six normal-gacha banners and what each can give. Copied from the site's `src/engine/banners.js`;
 * `CatalogueTest` compares both. [id] is the one used in the plan file.
 */
enum class Banner(val id: String, val label: String, val ticket: Ticket, names: List<String>) {
    NORMAL("n", "Normal", Ticket.NORMAL, BASIC_CATS + UPGRADES),
    NORMAL_PLUS("np", "Normal+", Ticket.NORMAL, BASIC_CATS + "Superfeline" + UPGRADES),
    CATFRUIT(
        "cf", "Catfruit", Ticket.NORMAL,
        listOf("5K XP", "Speed Up", "Cat CPU", "10K XP", "30K XP", "50K XP") +
            FRUIT_COLOURS.map { "$it Catfruit Seed" } +
            listOf("Rich Cat", "Cat Jobs", "Sniper the Cat", "100K XP", "200K XP") +
            FRUIT_COLOURS.map { "$it Catfruit" } +
            listOf("Treasure Radar", "500K XP", "Epic Catfruit"),
    ),
    CATSEYE(
        "ce", "Catseye", Ticket.NORMAL,
        listOf(
            "5K XP", "10K XP", "30K XP", "Special Catseye", "Rare Catseye", "100K XP", "Super Rare Catseye",
            "Uber Rare Catseye", "Dark Catseye",
        ),
    ),
    LUCKY(
        "lt", "Lucky Ticket", Ticket.LUCKY,
        LIL_CATS + listOf(
            "Speed Up", "Cat CPU", "10K XP", "30K XP", "Rich Cat", "Cat Jobs", "Sniper the Cat", "Treasure Radar",
        ),
    ),
    LUCKY_G(
        "ltg", "Lucky Ticket G", Ticket.LUCKY_G,
        listOf("Catamin A", "100K XP (β)", "Catamin B", "500K XP", "Catamin C", "1M XP"),
    );

    val pool: List<Item> = names.map { name ->
        val kind = when (name) {
            in UPGRADES -> ItemKind.UPGRADE
            in CATS -> ItemKind.CAT
            else -> ItemKind.ITEM
        }
        Item(itemId(name), name, kind)
    }

    fun item(id: String): Item? = pool.find { it.id == id }

    companion object {
        fun of(id: String): Banner? = entries.find { it.id == id }

        fun item(id: String): Item? = entries.firstNotNullOfOrNull { it.item(id) }
    }
}

/** The site's id for an item name: "Li'l Cat" is "lil-cat" and "100K XP (β)" is "100k-xp-beta". */
internal fun itemId(name: String): String = name.lowercase()
    .replace("β", "beta")
    .replace("'", "")
    .replace(Regex("[^a-z0-9]+"), "-")
    .trim('-')
