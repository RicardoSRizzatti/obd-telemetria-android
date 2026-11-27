package io.github.ricardosrizzatti.obdtelemetria.core.protocol.log

import io.github.ricardosrizzatti.obdtelemetria.core.testing.Fixtures
import io.github.ricardosrizzatti.obdtelemetria.core.transport.RawLogEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LoggedVinsTest {
    @Test
    fun `finds VINs answered to 0902 in any framing`() {
        val entries =
            listOf(
                RawLogEntry.Tx(0, "0100\r"),
                RawLogEntry.Rx(10, Fixtures.datasheet("0100_spaces").raw),
                RawLogEntry.Tx(20, "0902\r"),
                RawLogEntry.Rx(30, Fixtures.datasheet("vin_can_no_headers").raw.take(20)),
                RawLogEntry.Rx(31, Fixtures.datasheet("vin_can_no_headers").raw.drop(20)),
                RawLogEntry.Event(32, "STATE", "READY"),
                RawLogEntry.Tx(40, "0902\r"),
                RawLogEntry.Rx(50, Fixtures.datasheet("vin_can_headers").raw),
                RawLogEntry.Tx(60, "0902\r"),
                RawLogEntry.Rx(70, "NO DATA\r\r>"),
                RawLogEntry.Rx(80, "orphan"),
            )
        assertEquals(setOf("1D4GP00R55B123456"), LoggedVins.find(entries))
        assertTrue(LoggedVins.find(emptyList()).isEmpty())
    }
}
