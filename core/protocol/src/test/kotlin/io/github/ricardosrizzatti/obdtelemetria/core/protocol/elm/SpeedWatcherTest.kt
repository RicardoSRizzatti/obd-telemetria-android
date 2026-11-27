package io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm

import io.github.ricardosrizzatti.obdtelemetria.core.testing.ElmScript
import io.github.ricardosrizzatti.obdtelemetria.core.testing.FakeTransport
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class SpeedWatcherTest {
    @Test
    fun `parses speed from single PID responses with and without headers`() {
        fun response(
            command: String,
            vararg lines: String,
        ) = ElmResponse(
            command,
            lines.toList(),
            "",
            io.github.ricardosrizzatti.obdtelemetria.core.model.ElmStatus.DATA,
            0.seconds,
        )
        assertEquals(0, SpeedWatcher.parseSpeed(response("010D", "410D00")))
        assertEquals(55, SpeedWatcher.parseSpeed(response("010D1", "410D37")))
        assertEquals(10, SpeedWatcher.parseSpeed(response("010D", "7E803410D0A")))
        assertNull(SpeedWatcher.parseSpeed(response("010C", "410C1AF8")))
        assertNull(SpeedWatcher.parseSpeed(response("010D", "NO DATA")))
    }

    @Test
    fun `locks above 5 km per hour (P6)`() =
        runTest {
            val script = ElmScript.canCar().on("010D", "41 0D 00", "41 0D 05", "41 0D 06", "41 0D 00")
            val fake = FakeTransport(backgroundScope, script)
            fake.connect(1.seconds)
            val session = DefaultElmSession(fake, backgroundScope, timeSource = testScheduler.timeSource)
            val watcher = SpeedWatcher(session.responses, backgroundScope)
            runCurrent()
            assertNull(watcher.speedKmh.value)
            assertFalse(watcher.locked.value)

            session.execute("010D")
            runCurrent()
            assertEquals(0, watcher.speedKmh.value)
            session.execute("010D")
            runCurrent()
            assertFalse(watcher.locked.value, "5 km/h is still allowed")
            session.execute("010D")
            runCurrent()
            assertTrue(watcher.locked.value)
            session.execute("010D")
            runCurrent()
            assertFalse(watcher.locked.value)

            watcher.report(80)
            assertTrue(watcher.locked.value)
        }
}
