package io.github.xirba13.planclicker.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanReaderTest {
    private val sample = resource("sample-plan.json")

    @Test
    fun `reads a real export`() {
        val plan = PlanReader.read(sample)
        assertEquals(42L, plan.seed)
        assertEquals("", plan.lastItem)
        assertEquals(mapOf(Ticket.NORMAL to 30, Ticket.LUCKY to 8, Ticket.LUCKY_G to 5), plan.tickets)
        assertEquals(39, plan.draws.size)
        assertEquals(Draw("1A", Banner.NORMAL_PLUS, Item("accounting", "Accounting", ItemKind.UPGRADE), 2315584546, false), plan.draws[0])
        assertEquals("4AR", plan.draws[3].pos)
        assertEquals(Banner.LUCKY_G, plan.draws[5].banner)
        assertTrue(plan.draws[5].target)
        assertEquals(4157994434L, plan.draws[10].seed) // over 2^31
    }

    @Test
    fun `reads a file saved with a byte order mark`() {
        assertEquals(PlanReader.read(sample), PlanReader.read("\uFEFF$sample"))
    }

    @Test
    fun `the link carries on from the last finished draw`() {
        val plan = PlanReader.read(sample)
        val rest = "b=np,ce,lt,ltg&i=dark-catseye,uber-rare-catseye,catamin-c,treasure-radar"
        assertEquals("https://bc-normal-gacha.xirba13.com/#s=42&t=30.8.5&$rest", plan.linkAfter(0))
        // 6 draws: 4 on Normal+ or Catseye, 1 Lucky, 1 Lucky G
        assertEquals("https://bc-normal-gacha.xirba13.com/#s=506881580&last=catamin-c&t=26.7.4&$rest", plan.linkAfter(6))
        assertEquals("https://bc-normal-gacha.xirba13.com/#s=2256201768&last=catamin-c&t=0.4.0&$rest", plan.linkAfter(39))
    }

    @Test
    fun `only a web page can be the link`() {
        for (link in listOf("intent://x#Intent;end", "file:///data/x", "javascript:alert(1)", "")) {
            val plan = PlanReader.read(resource("sample-plan.json").replace(Regex("\"link\": \"[^\"]*\""), "\"link\": \"$link\""))
            assertEquals(link, null, plan.linkAfter(3))
        }
    }

    @Test
    fun `the link keeps a last item from before the plan`() {
        val plan = PlanReader.read(
            sample.replace("\"lastItem\": \"\"", "\"lastItem\": \"cat-energy\"").replace("#s=42&t", "#s=42&last=cat-energy&t"),
        )
        assertTrue(plan.linkAfter(0)!!.contains("#s=42&last=cat-energy&t=30.8.5&b="))
        assertTrue(plan.linkAfter(1)!!.contains("#s=2315584546&last=accounting&t=29.8.5&b="))
    }

    @Test
    fun `refuses files that aren't plans`() {
        for (text in listOf("", "hello", "[]", "{}", "{\"format\":\"other\"}", sample.dropLast(200))) {
            assertTrue(text.take(20), refusal(text).startsWith("This isn't a plan"))
        }
        assertTrue(refusal(sample.replace("\"version\": 1", "\"version\": 2")).contains("newer version"))
    }

    @Test
    fun `refuses plans it can't follow safely`() {
        fun change(from: String, to: String) = refusal(sample.replaceFirst(from, to).also { check(it != sample) { from } })
        assertTrue(change("\"banner\":\"np\"", "\"banner\":\"zz\"").contains("banner \"zz\""))
        assertTrue(change("\"item\":\"accounting\"", "\"item\":\"mystery\"").contains("\"mystery\""))
        // a real item, but not one Normal+ can give
        assertTrue(change("\"item\":\"accounting\"", "\"item\":\"catamin-a\"").contains("Draw 1 (1A) expects \"catamin-a\""))
        assertTrue(change("\"seed\":2315584546", "\"seed\":4294967296").contains("draw 1 has no seed"))
        assertTrue(change("\"seed\":2315584546", "\"seed\":-1").contains("draw 1 has no seed"))
        assertTrue(change("\"seed\": 42", "\"seed\": \"42\"").contains("no starting seed"))
        assertTrue(change("\"pos\":\"1A\",", "").contains("draw 1 has no position"))
        assertTrue(change("\"lastItem\": \"\"", "\"lastItem\": \"mystery\"").contains("\"mystery\""))
        // one draw missing in the middle
        assertTrue(change("    {\"pos\":\"2A\",\"banner\":\"np\",\"item\":\"lizard-cat\",\"seed\":2729071980},\n", "").contains("don't add up"))
        assertEquals("This plan has no draws left.", refusal(sample.replace(Regex("\"draws\": \\[.*]", RegexOption.DOT_MATCHES_ALL), "\"draws\": []")))
    }

    private fun refusal(text: String): String = assertThrows(PlanException::class.java) { PlanReader.read(text) }.message!!
}
