package io.github.ricardosrizzatti.obdtelemetria.feature.commlab.terminal

import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.PhoneSection
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.guard.DenyCode
import io.github.ricardosrizzatti.obdtelemetria.core.testing.ElmScript
import io.github.ricardosrizzatti.obdtelemetria.core.testing.FakeTransport
import io.github.ricardosrizzatti.obdtelemetria.core.transport.RawLogEntry
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.CommLabConnection
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.CommLabEnvironment
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.ConnectionTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class TerminalViewModelTest {
    @get:Rule val tmp = TemporaryFolder()

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `sends commands, shows TX and RX and blocks forbidden ones (AC-01-4)`() =
        runTest {
            val dispatcher = UnconfinedTestDispatcher(testScheduler)
            val env =
                CommLabEnvironment(
                    baseDir = tmp.newFolder("commlab"),
                    exportDir = tmp.newFolder("export"),
                    appVersion = "0.1.0",
                    appBuild = 1,
                    phone = PhoneSection("Test", "JVM", "17", 0),
                    now = { "2026-11-27T10:00:00-03:00" },
                    ioDispatcher = dispatcher,
                )
            lateinit var fake: FakeTransport
            val connection =
                CommLabConnection(env) { _, scope -> FakeTransport(scope, ElmScript.canCar()).also { fake = it } }
            assertTrue(connection.connect(ConnectionTarget.Tcp("10.0.2.2", 35000)).isSuccess)
            val viewModel = TerminalViewModel(connection)

            viewModel.setInput("ati")
            viewModel.send()
            advanceUntilIdle()
            val ui = viewModel.ui.value
            assertTrue(ui.lines.any { it.direction == TerminalLine.Direction.TX && it.ascii == "ATI␍" })
            assertTrue(ui.lines.any { it.direction == TerminalLine.Direction.RX && it.ascii.contains("ELM327 v1.5") })
            assertEquals("", ui.input)
            assertEquals(listOf("ati"), ui.history)

            viewModel.send("04")
            advanceUntilIdle()
            assertEquals(DenyCode.CLEAR_DTC, viewModel.ui.value.blocked?.code)
            assertFalse(viewModel.ui.value.lines.any { it.direction == TerminalLine.Direction.TX && it.ascii.startsWith("04") })
            assertFalse(fake.commands.contains("04"))

            // O log bruto da sessão também não tem TX do comando bloqueado.
            val raw = File(env.baseDir, connection.state.value.sessionDir!!).resolve(CommLabConnection.RAW_LOG).readText()
            assertTrue(raw.contains("BLOCKED"))
            assertFalse(raw.contains("\"data\":\"04\\r\""))

            viewModel.toggleHex()
            assertTrue(viewModel.ui.value.hexMode)
            viewModel.clear()
            assertTrue(viewModel.ui.value.lines.isEmpty())
            assertNull(viewModel.ui.value.blocked)
            connection.disconnect()
        }

    @Test
    fun `terminal format shows control characters and hex`() {
        assertEquals("ATZ␍", TerminalFormat.ascii("ATZ\r"))
        assertEquals("␀41␊·", TerminalFormat.ascii("\u000041\nÿ"))
        assertEquals("41 0C 0D", TerminalFormat.hex("A\u000C\r"))
        val event = TerminalFormat.line(RawLogEntry.Event(5, "BLOCKED", "04"))
        assertEquals(TerminalLine.Direction.EV, event?.direction)
        assertEquals("BLOCKED 04", event?.ascii)
        assertNull(
            TerminalFormat.line(RawLogEntry.Meta(app = "a", phone = "p", android = "1", transport = "t", adapter = "x", startedAt = "s")),
        )
    }
}
