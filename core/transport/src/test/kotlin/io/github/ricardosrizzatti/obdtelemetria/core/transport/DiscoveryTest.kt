package io.github.ricardosrizzatti.obdtelemetria.core.transport

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class DeviceClassifierTest {
    @Test
    fun `names with OBD tokens are candidates, case insensitive (FR-01-01)`() {
        listOf("OBDII", "obd2 elm327", "V-LINK", "vLinker MC+", "Vgate iCar Pro", "OBDLink CX", "Veepeak", "iCar", "KONNWEI KW902")
            .forEach { assertTrue(DeviceClassifier.isObdCandidate(it, emptyList()), it) }
        assertFalse(DeviceClassifier.isObdCandidate("JBL Flip 5", emptyList()))
        assertFalse(DeviceClassifier.isObdCandidate(null, emptyList()))
    }

    @Test
    fun `advertised Appendix D service makes a candidate`() {
        assertTrue(DeviceClassifier.isObdCandidate("BT05", listOf("fff0")))
        assertTrue(DeviceClassifier.isObdCandidate(null, listOf("0000FFE0-0000-1000-8000-00805F9B34FB")))
        assertTrue(DeviceClassifier.isObdCandidate(null, listOf("E7810A71-73AE-499D-8C15-FAA9AEF0C3F2")))
        assertFalse(DeviceClassifier.isObdCandidate(null, listOf("180D")))
    }

    @Test
    fun `same address in BLE and Classic lists is dual (FR-01-05)`() {
        val ble =
            listOf(
                DiscoveredDevice("OBDII", "AA:BB:CC:00:11:22", -60, setOf("FFF0"), setOf(Radio.BLE), bonded = false),
                DiscoveredDevice("Watch", "11:22:33:44:55:66", -80, emptySet(), setOf(Radio.BLE), bonded = false),
            )
        val classic =
            listOf(
                DiscoveredDevice("OBDII", "aa:bb:cc:00:11:22", null, emptySet(), setOf(Radio.CLASSIC), bonded = true),
                DiscoveredDevice("Headset", "77:88:99:AA:BB:CC", null, emptySet(), setOf(Radio.CLASSIC), bonded = true),
            )
        val merged = DeviceClassifier.merge(ble, classic)
        assertEquals(3, merged.size)
        val obd = merged.first()
        assertTrue(obd.isDual)
        assertTrue(obd.bonded)
        assertTrue(obd.obdCandidate)
        assertEquals(-60, obd.rssi)
        assertEquals(setOf("FFF0"), obd.serviceUuids)
        assertFalse(merged.single { it.name == "Watch" }.obdCandidate)
    }

    @Test
    fun `ELM probe accepts ELM, STN, OBD or the prompt (FR-01-07)`() {
        assertTrue(DeviceClassifier.looksLikeElm("ATI\r\rELM327 v2.1\r\r"))
        assertTrue(DeviceClassifier.looksLikeElm("stn1110 v4"))
        assertTrue(DeviceClassifier.looksLikeElm("OBDII v1.5"))
        assertTrue(DeviceClassifier.looksLikeElm("?\r\r>"))
        assertFalse(DeviceClassifier.looksLikeElm("garbage"))
    }
}

class ScanThrottleTest {
    @Test
    fun `allows five starts per thirty seconds (FR-01-04)`() {
        var now = 0L
        val throttle = ScanThrottle(clockMs = { now })
        repeat(5) {
            assertTrue(throttle.tryStart())
            now += 1_000
        }
        assertFalse(throttle.tryStart())
        assertEquals(25.seconds, throttle.waitTime())
        now = 30_000
        assertTrue(throttle.tryStart())
        assertEquals(0.seconds, ScanThrottle(clockMs = { 0 }).waitTime())
    }
}

class GattPairSelectorTest {
    private fun char(
        uuid: String,
        vararg props: GattProperty,
    ) = GattCharacteristic(BleUuids.expand(uuid), props.toSet())

    private fun service(
        uuid: String,
        vararg chars: GattCharacteristic,
    ) = GattService(BleUuids.expand(uuid), chars.toList())

    private val genericAccess = service("1800", char("2A00", GattProperty.READ))
    private val deviceInfo = service("180A", char("2A29", GattProperty.READ))

    @Test
    fun `known FFF0 profile uses the mapped pair (Appendix D)`() {
        val services =
            listOf(
                genericAccess,
                service("FFF0", char("FFF1", GattProperty.NOTIFY), char("FFF2", GattProperty.WRITE, GattProperty.WRITE_NO_RESPONSE)),
            )
        val first = GattPairSelector.candidates(services).first()
        assertEquals(BleUuids.expand("FFF2"), first.writeUuid)
        assertEquals(BleUuids.expand("FFF1"), first.notifyUuid)
        assertEquals(WriteType.WITHOUT_RESPONSE, first.writeType)
        assertEquals(PairSource.KNOWN_PROFILE, first.source)
    }

    @Test
    fun `known FFE0 profile uses the same characteristic for both roles`() {
        val services = listOf(service("FFE0", char("FFE1", GattProperty.WRITE, GattProperty.NOTIFY)))
        val pair = GattPairSelector.candidates(services).first()
        assertEquals(pair.writeUuid, pair.notifyUuid)
        assertEquals(WriteType.WITH_RESPONSE, pair.writeType)
    }

    @Test
    fun `unknown service prefers one characteristic for both roles, then pairs in the same service`() {
        val custom =
            service(
                "ABCD",
                char("AB01", GattProperty.NOTIFY),
                char("AB02", GattProperty.WRITE_NO_RESPONSE),
                char("AB03", GattProperty.WRITE, GattProperty.INDICATE),
            )
        val candidates = GattPairSelector.candidates(listOf(genericAccess, deviceInfo, custom))
        assertTrue(candidates.all { it.source == PairSource.HEURISTIC })
        assertEquals(BleUuids.expand("AB03"), candidates[0].writeUuid)
        assertEquals(BleUuids.expand("AB03"), candidates[0].notifyUuid)
        assertTrue(candidates.drop(1).all { it.serviceUuid == BleUuids.expand("ABCD") })
        assertTrue(candidates.any { it.writeUuid == BleUuids.expand("AB02") && it.notifyUuid == BleUuids.expand("AB01") })
        assertEquals(candidates.distinct(), candidates)
    }

    @Test
    fun `standard services are ignored`() {
        val battery = service("180F", char("2A19", GattProperty.READ, GattProperty.NOTIFY, GattProperty.WRITE))
        assertTrue(GattPairSelector.candidates(listOf(genericAccess, deviceInfo, battery)).isEmpty())
    }

    @Test
    fun `known profile with missing characteristic falls back to the heuristic`() {
        val services = listOf(service("FFF0", char("FFF1", GattProperty.NOTIFY, GattProperty.WRITE)))
        val candidates = GattPairSelector.candidates(services)
        assertEquals(PairSource.HEURISTIC, candidates.first().source)
        assertEquals(4, KnownBleProfiles.all.size)
    }
}
