package io.github.ricardosrizzatti.obdtelemetria.feature.commlab

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ricardosrizzatti.obdtelemetria.R
import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkState
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.PhoneSection
import io.github.ricardosrizzatti.obdtelemetria.core.testing.ElmScript
import io.github.ricardosrizzatti.obdtelemetria.core.testing.FakeTransport
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.CommLabConnection
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.CommLabEnvironment
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.ConnectionTarget
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.ConnectionUiState
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.terminal.TerminalScreen
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.terminal.TerminalViewModel
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.ui.ConnectionStatusBar
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Testes de UI do Comm Lab (plano: Compose UI Test; T050). */
@RunWith(AndroidJUnit4::class)
class CommLabUiTest {
    @get:Rule val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun text(id: Int) = context.getString(id)

    @Test
    fun statusBarShowsLinkStateAndSpeedLock() {
        compose.setContent {
            ConnectionStatusBar(ConnectionUiState(link = LinkState.Idle, locked = true, speedKmh = 30))
        }
        compose.onNodeWithText(text(R.string.status_disconnected), substring = true).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.status_locked)).assertIsDisplayed()
    }

    @Test
    fun terminalBlocksForbiddenCommandWithoutTransmitting() {
        lateinit var fake: FakeTransport
        val env =
            CommLabEnvironment(
                baseDir = File(context.cacheDir, "uitest/commlab").apply { mkdirs() },
                exportDir = File(context.cacheDir, "uitest/export").apply { mkdirs() },
                appVersion = "test",
                appBuild = 0,
                phone = PhoneSection("Test", "Instrumented", "17", 37),
                now = { "2026-11-29T10:00:00-03:00" },
            )
        val connection = CommLabConnection(env) { _, scope -> FakeTransport(scope, ElmScript.canCar()).also { fake = it } }
        runBlocking { connection.connect(ConnectionTarget.Tcp("10.0.2.2", 35000)) }
        val viewModel = TerminalViewModel(connection)

        compose.setContent { TerminalScreen(onBack = {}, viewModel = viewModel) }
        compose.onNodeWithText(text(R.string.terminal_input)).performTextInput("04")
        compose.onNodeWithText(text(R.string.terminal_send)).performClick()
        compose.waitUntil(timeoutMillis = 5_000) { viewModel.ui.value.blocked != null }

        val blockedPrefix = context.getString(R.string.terminal_blocked, "04", "").trimEnd()
        compose.onNodeWithText(blockedPrefix, substring = true).assertIsDisplayed()
        assertFalse(fake.commands.contains("04"))
        runBlocking { connection.disconnect() }
    }
}
