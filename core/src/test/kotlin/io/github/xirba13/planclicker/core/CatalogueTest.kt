package io.github.xirba13.planclicker.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** `site-catalogue.json` was printed by the site's own `src/engine/banners.js`. */
class CatalogueTest {
    private val site = Json.parseToJsonElement(resource("site-catalogue.json")).jsonObject

    @Test
    fun `banners have the site's ids, tickets and pools`() {
        val expected = site.getValue("banners").jsonArray.map { it.jsonObject }.associate { b ->
            b.getValue("id").jsonPrimitive.content to Triple(
                b.getValue("name").jsonPrimitive.content,
                b.getValue("ticket").jsonPrimitive.content,
                b.getValue("items").jsonArray.map { it.jsonPrimitive.content }.toSet(),
            )
        }
        assertEquals(6, expected.size)
        assertEquals(expected, Banner.entries.associate { b -> b.id to Triple(b.label, b.ticket.key, b.pool.map { it.id }.toSet()) })
        Banner.entries.forEach { b -> assertEquals(b.id, b.pool.size, b.pool.distinct().size) }
    }

    @Test
    fun `items have the site's names and kinds`() {
        val expected = site.getValue("items").jsonArray.map { it.jsonObject }.map { i ->
            Item(i.getValue("id").jsonPrimitive.content, i.getValue("name").jsonPrimitive.content, ItemKind.valueOf(i.getValue("kind").jsonPrimitive.content.uppercase()))
        }.toSet()
        assertEquals(expected, Banner.entries.flatMap { it.pool }.toSet())
    }
}

fun resource(name: String): String =
    checkNotNull(CatalogueTest::class.java.getResource("/$name")) { name }.readText()
