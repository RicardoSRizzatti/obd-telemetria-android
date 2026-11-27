package io.github.ricardosrizzatti.obdtelemetria.core.transport

import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkErrorKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GattModelTest {
    @Test
    fun `short UUIDs expand to the Bluetooth base (Appendix D)`() {
        assertEquals("0000FFF0-0000-1000-8000-00805F9B34FB", BleUuids.expand("fff0"))
        assertEquals("E7810A71-73AE-499D-8C15-FAA9AEF0C3F2", BleUuids.expand("e7810a71-73ae-499d-8c15-faa9aef0c3f2"))
    }

    @Test
    fun `display uses the short form only for base UUIDs`() {
        assertEquals("FFE1", BleUuids.display("0000ffe1-0000-1000-8000-00805f9b34fb"))
        assertEquals("1101", BleUuids.display(BleUuids.SPP))
        assertEquals(
            "BEF8D6C9-9C21-4C9E-B632-BD58C1009F9F",
            BleUuids.display("BEF8D6C9-9C21-4C9E-B632-BD58C1009F9F"),
        )
    }

    @Test
    fun `characteristic roles follow its properties`() {
        val both = GattCharacteristic("FFE1", setOf(GattProperty.WRITE_NO_RESPONSE, GattProperty.NOTIFY))
        assertTrue(both.canWrite)
        assertTrue(both.canNotify)
        val readOnly = GattCharacteristic("2A29", setOf(GattProperty.READ))
        assertFalse(readOnly.canWrite)
        assertFalse(readOnly.canNotify)
        assertTrue(GattCharacteristic("X", setOf(GattProperty.INDICATE)).canNotify)
        assertTrue(GattCharacteristic("Y", setOf(GattProperty.WRITE)).canWrite)
    }

    @Test
    fun `transport exception carries the classified cause`() {
        val e = TransportException(LinkErrorKind.TIMEOUT, "timeout after 10 s")
        assertEquals(LinkErrorKind.TIMEOUT, e.error.kind)
        assertEquals("timeout after 10 s", e.message)
    }

    @Test
    fun `hex codec round trip and validation`() {
        assertEquals("0A1BFF", Hex.encode(byteArrayOf(0x0A, 0x1B, 0xFF.toByte())))
        assertTrue(byteArrayOf(0x41, 0x0C).contentEquals(Hex.decode("41 0c")))
        kotlin.test.assertFailsWith<IllegalArgumentException> { Hex.decode("ABC") }
    }
}
