package io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection

import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkErrorKind
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm.NotElmException
import org.junit.Assert.assertEquals
import org.junit.Test

/** P10: a tela mostra o erro de inicialização pelo `strings.xml`, a partir de um código (FR-01-09). */
class InitErrorTest {
    @Test
    fun `not ELM and other failures are classified`() {
        assertEquals(LinkErrorKind.NOT_ELM, classifyInitError(NotElmException("x")).kind)
        val other = classifyInitError(IllegalStateException("sem sessão"))
        assertEquals(LinkErrorKind.IO, other.kind)
        assertEquals("sem sessão", other.message)
    }
}
