package com.evdiag

import com.evdiag.data.InspectionRecord
import com.evdiag.domain.LiveAlerts
import com.evdiag.domain.RecordCompare
import com.evdiag.obd.Dtc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class More09Tests {
    private fun rec(level: String, soh: Double?, spread: Double?, dtc: Int, vin: String = "V1") =
        InspectionRecord("id", 0, vin, "p", "c", "100000", 0.0, level, soh, spread, dtc, "")

    @Test
    fun compareWorse() {
        val r = RecordCompare.compare(rec("GREEN", 95.0, 10.0, 0), rec("YELLOW", 90.0, 45.0, 2))
        assertEquals(2, r.first { it.title == "Итог" }.level)
        assertEquals(2, r.first { it.title == "Износ батареи" }.level)
        assertEquals(2, r.first { it.title == "Ячейки" }.level)
        assertEquals(1, r.first { it.title == "Ошибки" }.level)
    }

    @Test
    fun compareDifferentVin() {
        val r = RecordCompare.compare(rec("GREEN", null, null, 0, "A"), rec("GREEN", null, null, 0, "B"))
        assertTrue(r.any { it.title == "Разные машины" })
    }

    @Test
    fun alerts() {
        assertNotNull(LiveAlerts.check("Температура охлаждающей жидкости", "112 °C"))
        assertNull(LiveAlerts.check("Температура охлаждающей жидкости", "90 °C"))
        assertNotNull(LiveAlerts.check("Напряжение бортсети", "11,2 В"))
        assertNull(LiveAlerts.check("Скорость", "50 км/ч"))
    }

    @Test
    fun hintFallbacks() {
        assertNotNull(Dtc.hint("P0136"))
        assertNotNull(Dtc.hint("P0309"))
        assertNotNull(Dtc.hint("U0123"))
        assertNotNull(Dtc.hint("B0001"))
        assertNull(Dtc.hint("P1234"))
    }
}
