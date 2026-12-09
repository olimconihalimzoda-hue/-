package com.evdiag

import com.evdiag.domain.AlternatorCheck
import com.evdiag.domain.FuelTrimCheck
import com.evdiag.domain.Mode06
import com.evdiag.domain.WarmupCheck
import com.evdiag.ui.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChecksTests {
    @Test
    fun alternatorGood() {
        val r = AlternatorCheck.evaluate(12.6, 14.1, 14.2, 13.9)
        assertTrue(r.none { it.level == 2 })
    }

    @Test
    fun alternatorNotCharging() {
        val r = AlternatorCheck.evaluate(12.5, 12.6, null, null)
        assertTrue(r.any { it.level == 2 })
    }

    @Test
    fun trimsVacuumLeak() {
        val r = FuelTrimCheck.evaluate(
            listOf(FuelTrimCheck.Point("холостые", 2.0, 12.0), FuelTrimCheck.Point("2500", 1.0, 3.0)),
        )
        assertTrue(r.any { it.text.contains("подсос") })
    }

    @Test
    fun warmupThermostat() {
        val r = WarmupCheck.evaluate(20.0, 60.0, null, 720)
        assertTrue(r.any { it.level == 2 })
    }

    @Test
    fun mode06Parse() {
        val bytes = intArrayOf(0x46, 0xA1, 0x0B, 0x24, 0x00, 0x05, 0x00, 0x00, 0x00, 0x64)
        val t = Mode06.parse(bytes)
        assertEquals(1, t.size)
        assertTrue(t[0].pass)
        val bad = Mode06.Test(0x21, 1, 500, 0, 100)
        assertTrue(!bad.pass)
    }

    @Test
    fun tajikTranslation() {
        Lang.tajik = true
        try {
            assertEquals("Хатогиҳо", Lang.tr("Ошибки"))
            assertTrue(Lang.tr("13.9 В — норма.").contains("дар меъёр"))
            assertTrue(Lang.tr("Что проверить: Аккумулятор").contains("Аккумулятор"))
        } finally {
            Lang.tajik = false
        }
        assertEquals("Ошибки", Lang.tr("Ошибки"))
    }
}
