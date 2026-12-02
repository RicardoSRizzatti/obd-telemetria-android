package io.github.ricardosrizzatti.obdtelemetria.tools.cli

import io.github.ricardosrizzatti.obdtelemetria.core.model.TestId
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.BatteryPreset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class ArgsTest {
    @Test
    fun `defaults follow contracts cli md`() {
        val args = Args.parse(emptyList())
        assertEquals("127.0.0.1", args.host)
        assertEquals(35000, args.port)
        assertEquals(BatteryPreset.QUICK, args.preset)
        assertEquals("build/commlab", args.outDir)
        assertEquals(false, args.battery)
    }

    @Test
    fun `parses the documented command line`() {
        val args =
            Args.parse(
                "--host 10.0.2.2 --port 35001 --battery --preset FULL --t07-seconds 5 --t08-seconds 20 --out x --confirm-stationary"
                    .split(" "),
            )
        assertEquals(Args("10.0.2.2", 35001, true, BatteryPreset.FULL, 5.seconds, 20.seconds, "x", true), args)
        assertTrue(Args.parse(listOf("-h")).help)
    }

    @Test
    fun `selects the tests to run (FR-01-15)`() {
        assertEquals(TestId.entries.toSet(), Args.parse(emptyList()).tests)
        assertEquals(setOf(TestId.T01, TestId.T03, TestId.T07), Args.parse(listOf("--tests", "t01, T03,T07")).tests)
        assertFailsWith<Args.Invalid> { Args.parse(listOf("--tests", "T01,T10")) }
        assertFailsWith<Args.Invalid> { Args.parse(listOf("--tests", "")) }
    }

    @Test
    fun `rejects invalid input`() {
        listOf(
            listOf("--port"),
            listOf("--port", "0"),
            listOf("--port", "abc"),
            listOf("--preset", "slow"),
            listOf("--t07-seconds", "0"),
            listOf("--unknown"),
        ).forEach { assertFailsWith<Args.Invalid>(it.toString()) { Args.parse(it) } }
    }
}
