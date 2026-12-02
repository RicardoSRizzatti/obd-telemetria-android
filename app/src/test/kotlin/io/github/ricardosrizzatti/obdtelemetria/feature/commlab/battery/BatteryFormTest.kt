package io.github.ricardosrizzatti.obdtelemetria.feature.commlab.battery

import io.github.ricardosrizzatti.obdtelemetria.core.model.TestId
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.BatteryPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

class BatteryFormTest {
    @Test
    fun `default selection runs T01 to T08 and leaves the guided T09 out`() {
        val config = requireNotNull(BatteryForm().toConfig())
        assertEquals(TestId.entries.toSet() - TestId.T09, config.tests)
        assertFalse(config.t09Enabled)
        assertEquals(BatteryPreset.FULL, config.preset)
    }

    @Test
    fun `selected tests become the configured sequence (FR-01-15)`() {
        val form = BatteryForm().toggle(TestId.T07).toggle(TestId.T08).toggle(TestId.T09)
        val config = requireNotNull(form.toConfig())
        assertEquals(setOf(TestId.T01, TestId.T02, TestId.T03, TestId.T04, TestId.T05, TestId.T06, TestId.T09), config.tests)
        assertTrue(config.t09Enabled)
    }

    @Test
    fun `empty selection or invalid durations cannot start`() {
        val empty = TestId.entries.fold(BatteryForm()) { form, id -> if (id in form.tests) form.toggle(id) else form }
        assertTrue(empty.tests.isEmpty())
        assertNull(empty.toConfig())
        assertNull(BatteryForm(t07Seconds = "0").toConfig())
        assertEquals(10.seconds, BatteryForm(preset = BatteryPreset.QUICK).toConfig()?.t07PerCombination)
    }
}
