package io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm

import io.github.ricardosrizzatti.obdtelemetria.core.testing.Fixtures
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class ElmFramerTest {
    private fun bytes(text: String) = text.toByteArray(Charsets.ISO_8859_1)

    private fun frames(chunks: List<ByteArray>): List<String> {
        val framer = ElmFramer()
        return chunks.flatMap { framer.feed(it) }
    }

    @Test
    fun `whole response yields one frame without the prompt`() {
        Fixtures.datasheet.forEach { fixture ->
            assertEquals(listOf(fixture.raw.dropLast(1)), frames(listOf(bytes(fixture.raw))), fixture.id)
        }
    }

    @Test
    fun `any single cut produces the same frame (SC-010)`() {
        Fixtures.datasheet.forEach { fixture ->
            val all = bytes(fixture.raw)
            for (cut in 1 until all.size) {
                val parts = listOf(all.copyOfRange(0, cut), all.copyOfRange(cut, all.size))
                assertEquals(listOf(fixture.raw.dropLast(1)), frames(parts), "${fixture.id} cut at $cut")
            }
        }
    }

    @Test
    fun `byte by byte produces the same frame`() {
        Fixtures.datasheet.forEach { fixture ->
            val parts = bytes(fixture.raw).map { byteArrayOf(it) }
            assertEquals(listOf(fixture.raw.dropLast(1)), frames(parts), fixture.id)
        }
    }

    @Test
    fun `random fragmentation produces the same frame`() {
        val random = Random(7)
        repeat(50) {
            Fixtures.datasheet.forEach { fixture ->
                val all = bytes(fixture.raw)
                val parts = mutableListOf<ByteArray>()
                var i = 0
                while (i < all.size) {
                    val end = minOf(all.size, i + random.nextInt(1, 6))
                    parts += all.copyOfRange(i, end)
                    i = end
                }
                assertEquals(listOf(fixture.raw.dropLast(1)), frames(parts), fixture.id)
            }
        }
    }

    @Test
    fun `several prompts in one chunk yield several frames and keep the remainder`() {
        val framer = ElmFramer()
        assertEquals(listOf("OK\r\r", "41 0D 00 \r\r"), framer.feed(bytes("OK\r\r>41 0D 00 \r\r>41 0C")))
        assertEquals("41 0C", framer.pending)
        assertEquals(listOf("41 0C 1A F8 \r\r"), framer.feed(bytes(" 1A F8 \r\r>")))
        framer.reset()
        assertEquals("", framer.pending)
    }
}
