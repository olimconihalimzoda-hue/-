package com.evdiag

import com.evdiag.domain.AccelTimer
import com.evdiag.domain.AdapterCheck
import com.evdiag.domain.VinDecoder
import com.evdiag.obd.Dtc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolsTests {
    @Test
    fun vinKnownHonda() {
        val i = VinDecoder.decode("1HGCM82633A004352")
        assertTrue(i.valid)
        assertEquals("Honda", i.maker)
        assertEquals(2003, i.year)
        assertEquals(true, i.checkDigitOk)
    }

    @Test
    fun vinBadLengthAndChars() {
        assertFalse(VinDecoder.decode("123").valid)
        assertFalse(VinDecoder.decode("1HGCM82633A00435O").valid)
    }

    @Test
    fun vinChineseMaker() {
        val i = VinDecoder.decode("LC0CE4CB5N0123456")
        assertTrue(i.valid)
        assertEquals("BYD", i.maker)
        assertEquals("Китай", i.country)
    }

    @Test
    fun accelTimerMeasures() {
        val t = AccelTimer()
        t.feed(0, 0)
        assertTrue(t.ready())
        t.feed(500, 5)
        t.feed(3000, 62)
        t.feed(6500, 101)
        assertTrue(t.done)
        assertEquals(2.5, t.t60!!, 0.01)
        assertEquals(6.0, t.t100!!, 0.01)
    }

    @Test
    fun accelTimerNeedsStop() {
        val t = AccelTimer()
        t.feed(0, 40)
        t.feed(1000, 80)
        assertFalse(t.running)
        assertEquals(3, t.result().first().level)
    }

    @Test
    fun adapterCloneWarning() {
        val r = AdapterCheck.evaluate(AdapterCheck.Input("ELM327 v1.5", "AUTO, ISO 15765-4", 12.4, listOf(80, 90), 0, 2))
        assertEquals(1, r.first().level)
        val bad = AdapterCheck.evaluate(AdapterCheck.Input("ELM327 v2.1", null, null, listOf(100), 6, 10))
        assertTrue(bad.any { it.level == 2 })
    }

    @Test
    fun dtcGeneratedAndFamilies() {
        assertTrue(Dtc.describe("P0134").contains("Кислородный"))
        assertTrue(Dtc.describe("P0305").contains("цилиндре 5"))
        assertTrue(Dtc.describe("P0141").contains("Подогрев") || Dtc.describe("P0141").contains("Кислородный"))
        assertTrue(Dtc.describe("P0999").contains("Коробка"))
        assertTrue(Dtc.describe("P1234").contains("производителя"))
        assertNotNull(Dtc.describe("U0123"))
        assertFalse(Dtc.describe("U0123").startsWith("Описание не найдено"))
    }
}
