package io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm

import io.github.ricardosrizzatti.obdtelemetria.core.model.ConnectionProfile
import io.github.ricardosrizzatti.obdtelemetria.core.model.ObdProtocol
import io.github.ricardosrizzatti.obdtelemetria.core.model.SessionState
import io.github.ricardosrizzatti.obdtelemetria.core.testing.ElmScript
import io.github.ricardosrizzatti.obdtelemetria.core.testing.FakeDevice
import io.github.ricardosrizzatti.obdtelemetria.core.testing.FakeTransport
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class InitSequenceTest {
    private suspend fun TestScope.session(device: FakeDevice): Pair<FakeTransport, DefaultElmSession> {
        val fake = FakeTransport(backgroundScope, device)
        fake.connect(1.seconds)
        return fake to DefaultElmSession(fake, backgroundScope, timeSource = testScheduler.timeSource)
    }

    @Test
    fun `runs the Appendix A sequence in order and reaches READY`() =
        runTest {
            val (fake, session) = session(ElmScript.canCar())
            val info = session.initialize()
            assertEquals(
                listOf(
                    "ATZ",
                    "ATE0",
                    "ATL0",
                    "ATS0",
                    "ATH0",
                    "ATAT1",
                    "ATSP0",
                    "ATI",
                    "AT@1",
                    "ATRV",
                    "STI",
                    "0100",
                    "ATDPN",
                ),
                fake.commands,
            )
            assertEquals("ELM327 V1.5", info.elmVersion)
            assertEquals("OBDII TO RS232 INTERPRETER", info.description)
            assertEquals(12.6, info.voltage)
            assertFalse(info.isStn)
            assertTrue(info.unsupportedCommands.isEmpty())
            assertEquals(ObdProtocol.CAN_11_500, info.protocol?.protocol)
            assertEquals(true, info.protocol?.automatic)
            assertEquals(SessionState.READY, session.state.value)
            assertEquals(info, session.adapterInfo.value)
        }

    @Test
    fun `old clone rejecting ATS0 keeps going and data is still normalized`() =
        runTest {
            val script = ElmScript.canCar().apply { rejectedCommands += "ATS0" }
            val (_, session) = session(script)
            val info = session.initialize()
            assertEquals(listOf("ATS0"), info.unsupportedCommands)
            assertEquals(listOf("410C1AF8"), session.execute("010C").lines)
        }

    @Test
    fun `silent device tries ATWS and fails as not ELM327`() =
        runTest {
            val (fake, session) = session { null }
            assertFailsWith<NotElmException> { session.initialize() }
            assertEquals(listOf("ATZ", "", "ATWS", ""), fake.commands)
            assertEquals(SessionState.ERROR, session.state.value)
        }

    @Test
    fun `ignition off leaves the protocol unknown but the adapter ready`() =
        runTest {
            val (_, session) = session(ElmScript.canCar().apply { vehicleConnected = false })
            val info = session.initialize()
            assertNull(info.protocol)
            assertEquals(SessionState.READY, session.state.value)
        }

    @Test
    fun `STN chips are detected`() =
        runTest {
            val (_, session) = session(ElmScript.canCar().apply { stnId = "STN1110 v4.0.1" })
            val info = session.initialize()
            assertTrue(info.isStn)
            assertEquals("STN1110 V4.0.1", info.stnInfo)
        }

    @Test
    fun `profile fixes the protocol with ATSPn`() =
        runTest {
            val (fake, session) = session(ElmScript.canCar())
            session.initialize(ConnectionProfile(ObdProtocol.CAN_11_500))
            assertTrue("ATSP6" in fake.commands)
        }
}
