package com.evdiag

import com.evdiag.obd.Dtc
import com.evdiag.obd.Elm327
import com.evdiag.obd.IsoTp
import com.evdiag.obd.Readiness
import com.evdiag.obd.Reply
import com.evdiag.obd.StandardPids
import com.evdiag.profile.Formula
import com.evdiag.transport.SimulatorTransport
import com.evdiag.transport.Transport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IsoTpTest {
    @Test
    fun singleFrame() {
        val d = IsoTp.parse("7E8 03 41 0D 32 00 00 00 00").single() as Reply.Data
        assertEquals("7E8", d.ecu)
        assertArrayEquals(intArrayOf(0x41, 0x0D, 0x32), d.bytes)
    }

    @Test
    fun multiFrameIsAssembledAndTruncated() {
        val text = "7EC 10 0A 62 01 01 11 22 33\r\n7EC 21 44 55 66 77 00 00 00"
        val d = IsoTp.parse(text).single() as Reply.Data
        assertArrayEquals(intArrayOf(0x62, 1, 1, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77), d.bytes)
    }

    @Test
    fun negativeResponse() {
        val n = IsoTp.parse("7E8 03 7F 22 31 00 00 00 00").single() as Reply.Negative
        assertEquals(0x22, n.sid)
        assertEquals(0x31, n.code)
    }

    @Test
    fun noDataIsError() {
        val e = IsoTp.parse("NO DATA").single() as Reply.Error
        assertEquals("NO DATA", e.text)
    }

    @Test
    fun searchingLineIsIgnored() {
        val r = IsoTp.parse("SEARCHING...\n7E8 03 41 0D 32")
        assertTrue(r.single() is Reply.Data)
    }

    @Test
    fun realAdapterOutputWithoutSpaces() {
        // строки из лога реальной машины (Hyundai Elantra, ELM327 v1.5, ATS0)
        val r = IsoTp.parse("SEARCHING...\n7E906410088188013\n7E8064100BE3EB813")
        assertEquals(2, r.size)
        val e8 = r.filterIsInstance<Reply.Data>().first { it.ecu == "7E8" }
        assertArrayEquals(intArrayOf(0x41, 0x00, 0xBE, 0x3E, 0xB8, 0x13), e8.bytes)
    }

    @Test
    fun realMultiFrameVinWithoutSpaces() {
        val d = IsoTp.parse("7E81014490201202020\n7E82120202020202020\n7E82220202020202020").single() as Reply.Data
        assertEquals(20, d.bytes.size)
        assertEquals(0x49, d.bytes[0])
    }

    @Test
    fun realDtcFromHyundai() {
        val d = IsoTp.parse("7E9024300\n7E80443010626").filterIsInstance<Reply.Data>().first { it.ecu == "7E8" }
        assertEquals(listOf("P0626"), Dtc.fromObdMode(d.bytes))
        val none = IsoTp.parse("7E9024300").single() as Reply.Data
        assertTrue(Dtc.fromObdMode(none.bytes).isEmpty())
    }

    @Test
    fun negativeResponseWithoutSpaces() {
        val n = IsoTp.parse("7E8037F1911").single() as Reply.Negative
        assertEquals(0x19, n.sid)
        assertEquals(0x11, n.code)
    }

    @Test
    fun twoEcusGiveTwoReplies() {
        val r = IsoTp.parse("7E8 03 41 0D 32\n7E9 03 41 0D 33")
        assertEquals(2, r.size)
    }
}

class DtcTest {
    @Test
    fun decode() {
        assertEquals("P0A80", Dtc.decode(0x0A, 0x80))
        assertEquals("U0100", Dtc.decode(0xC1, 0x00))
        assertEquals("C0320", Dtc.decode(0x43, 0x20))
    }

    @Test
    fun obdModeWithCountByte() {
        val r = Dtc.fromObdMode(intArrayOf(0x43, 0x02, 0x0A, 0x80, 0xC1, 0x00))
        assertEquals(listOf("P0A80", "U0100"), r)
    }

    @Test
    fun obdModeWithoutCountByteAndEmpty() {
        assertEquals(listOf("P0A80"), Dtc.fromObdMode(intArrayOf(0x43, 0x0A, 0x80)))
        assertTrue(Dtc.fromObdMode(intArrayOf(0x43, 0x00)).isEmpty())
    }

    @Test
    fun uds() {
        val r = Dtc.fromUds(intArrayOf(0x59, 0x02, 0xFF, 0x0A, 0x80, 0x00, 0x09)).single()
        assertEquals("P0A80", r.code)
        assertEquals(0, r.ftb)
        assertEquals(9, r.status)
    }
}

class SupportedPidsTest {
    @Test
    fun decodesMask() {
        // 41 00 BE 1F A8 13: PID 01,03,04,05,06,07,0C,0D,0E,0F,10,11,13,15,1C,1F,20
        val r = Dtc.supportedPids(0, intArrayOf(0x41, 0x00, 0xBE, 0x1F, 0xA8, 0x13))
        assertTrue(0x0C in r && 0x0D in r && 0x20 in r)
        assertTrue(0x02 !in r)
        assertEquals(0x01, r.first())
    }

    @Test
    fun shortReplyGivesEmpty() {
        assertTrue(Dtc.supportedPids(0, intArrayOf(0x41, 0x00)).isEmpty())
    }

    @Test
    fun describeKnownAndUnknown() {
        assertTrue(Dtc.describe("P0300").contains("пропуски"))
        assertTrue(Dtc.describe("P1234").startsWith("Описание не найдено"))
    }
}

class StandardPidsTest {
    @Test
    fun valuesFromRealHyundaiLog() {
        assertEquals("85 °C", StandardPids.find(0x05)!!.format(intArrayOf(0x41, 0x05, 0x7D)))
        assertEquals("0 об/мин", StandardPids.find(0x0C)!!.format(intArrayOf(0x41, 0x0C, 0x00, 0x00)))
        assertEquals("11.94 В", StandardPids.find(0x42)!!.format(intArrayOf(0x41, 0x42, 0x2E, 0xA4)))
        assertEquals("12 °C", StandardPids.find(0x46)!!.format(intArrayOf(0x41, 0x46, 0x34)))
    }

    @Test
    fun allFormulasParse() {
        for (d in StandardPids.all) {
            if (!d.hasFormula) continue
            val v = d.value(intArrayOf(0x41, d.pid, 0x40, 0x40, 0x40, 0x40))
            assertNotNull("формула PID %02X не разобралась".format(d.pid), v)
        }
    }

    @Test
    fun textPidsFromRealLog() {
        assertEquals("замкнутый контур (по лямбда-датчику)", StandardPids.find(0x03)!!.format(intArrayOf(0x41, 0x03, 0x02, 0x00)))
        assertEquals("B1S1 B1S2", StandardPids.find(0x13)!!.format(intArrayOf(0x41, 0x13, 0x03)))
        assertEquals("EOBD (Европа)", StandardPids.find(0x1C)!!.format(intArrayOf(0x41, 0x1C, 0x06)))
        assertEquals("0.750 В", StandardPids.find(0x14)!!.format(intArrayOf(0x41, 0x14, 0x96, 0xFF)))
    }

    @Test
    fun unknownPidFallsBackToHex() {
        assertEquals("12 34", StandardPids.rawHex(intArrayOf(0x41, 0x99, 0x12, 0x34)))
    }
}

class ReadinessTest {
    @Test
    fun decodesSparkEngine() {
        val m = Readiness.decode(intArrayOf(0x41, 0x01, 0x82, 0x07, 0x65, 0x04))!!
        assertTrue(m.milOn)
        assertEquals(2, m.dtcCount)
        assertEquals(false, m.diesel)
        assertEquals(7, m.items.size)
        assertEquals(false, m.items.first { it.first == "Система EVAP" }.second)
        assertEquals(true, m.items.first { it.first == "Катализатор" }.second)
    }

    @Test
    fun rejectsShortReply() {
        assertNull(Readiness.decode(intArrayOf(0x41, 0x01, 0x00)))
    }
}

class DtcHintTest {
    @Test
    fun hints() {
        assertNotNull(Dtc.hint("P0300"))
        assertTrue(Dtc.hint("P0626")!!.contains("13,5"))
        assertTrue(Dtc.hint("P0A80-00")!!.contains("Высоковольтная"))
        assertNull(Dtc.hint("P1234"))
    }
}

class FormulaTest {
    @Test
    fun standardPids() {
        assertEquals(20.0, Formula("b(2)-40").eval(intArrayOf(0x41, 0x46, 0x3C))!!, 1e-9)
        assertEquals(12.6, Formula("u16(2)/1000").eval(intArrayOf(0x41, 0x42, 0x31, 0x38))!!, 1e-9)
    }

    @Test
    fun signedAndPrecedence() {
        assertEquals(-2.0, Formula("s16(0)").eval(intArrayOf(0xFF, 0xFE))!!, 1e-9)
        assertEquals(14.0, Formula("2+3*4").eval(intArrayOf())!!, 1e-9)
        assertEquals(20.0, Formula("(2+3)*4").eval(intArrayOf())!!, 1e-9)
    }

    @Test
    fun repeatVariable() {
        assertEquals(772.0, Formula("u16(1+i*2)").eval(intArrayOf(0, 1, 2, 3, 4), 1)!!, 1e-9)
    }

    @Test
    fun errorsGiveNull() {
        assertNull(Formula("b(9)").eval(intArrayOf(1, 2, 3)))
        assertNull(Formula("b(").eval(intArrayOf(1, 2, 3)))
        assertNull(Formula("foo(1)").eval(intArrayOf(1, 2, 3)))
    }
}

class SimulatorTest {
    private fun connected(): Elm327 = Elm327(SimulatorTransport()).also { runBlocking { it.init() } }

    @Test
    fun vin() {
        runBlocking {
            val e = connected()
            e.selectEcu("7DF", null)
            val d = e.query("0902").single() as Reply.Data
            val vin = d.bytes.drop(3).map { it.toChar() }.joinToString("")
            assertEquals(SimulatorTransport.VIN, vin)
        }
    }

    @Test
    fun standardPid() {
        runBlocking {
            val e = connected()
            e.selectEcu("7DF", null)
            val d = e.query("010D").single() as Reply.Data
            assertEquals(0x41, d.bytes[0])
            assertEquals(0x0D, d.bytes[1])
        }
    }

    @Test
    fun simulatorReportsSupportedPid() {
        runBlocking {
            val e = connected()
            e.selectEcu("7DF", null)
            val d = e.query("0100").single() as Reply.Data
            assertEquals(listOf(0x0D), Dtc.supportedPids(0, d.bytes))
        }
    }

    @Test
    fun unsupportedPidIsNoData() {
        runBlocking {
            val e = connected()
            e.selectEcu("7DF", null)
            assertTrue(e.query("0101").single() is Reply.Error)
        }
    }

    @Test
    fun dtcReadAndClear() {
        runBlocking {
            val e = connected()
            e.selectEcu("7DF", null)
            val first = (e.query("03").single() as Reply.Data).bytes
            assertEquals(listOf("P0A80", "U0100"), Dtc.fromObdMode(first))
            e.query("04")
            val after = (e.query("03").single() as Reply.Data).bytes
            assertTrue(Dtc.fromObdMode(after).isEmpty())
        }
    }

    @Test
    fun batteryMultiFrameAndFormulas() {
        runBlocking {
            val e = connected()
            e.selectEcu("7E4", "7EC")
            val d = e.query("220101").single() as Reply.Data
            assertEquals(34, d.bytes.size)
            val soc = Formula("b(3)/2").eval(d.bytes)
            assertNotNull(soc)
            assertTrue(soc!! in 60.0..80.0)
            assertEquals(91.0, Formula("b(4)").eval(d.bytes)!!, 1e-9)
            assertEquals(3.7, Formula("u16(10+i*2)/1000").eval(d.bytes, 0)!!, 0.01)
            assertEquals(3.724, Formula("u16(10+i*2)/1000").eval(d.bytes, 11)!!, 0.01)
        }
    }

    @Test
    fun udsDtc() {
        runBlocking {
            val e = connected()
            e.selectEcu("7E4", "7EC")
            val d = e.query("1902FF").single() as Reply.Data
            assertEquals("P0A80", Dtc.fromUds(d.bytes).single().code)
        }
    }
}

/** Транспорт, который можно «сломать»: имитирует разрыв Bluetooth (Broken pipe). */
class FlakyTransport(private val inner: SimulatorTransport = SimulatorTransport()) : Transport {
    var breakNextWrite = false
    var opens = 0
    override suspend fun open() { opens++; inner.open() }
    override suspend fun write(text: String) {
        if (breakNextWrite) {
            breakNextWrite = false
            throw java.io.IOException("Broken pipe")
        }
        inner.write(text)
    }
    override suspend fun readUntilPrompt(timeoutMs: Long): String = inner.readUntilPrompt(timeoutMs)
    override fun close() { inner.close() }
}

class ReconnectTest {
    @Test
    fun queryRecoversAfterBrokenPipe() {
        runBlocking {
            val t = FlakyTransport()
            val e = Elm327(t)
            e.init("6")
            e.selectEcu("7DF", null)
            t.breakNextWrite = true
            val d = e.query("010D").single() as Reply.Data
            assertEquals(0x41, d.bytes[0])
            assertEquals(0x0D, d.bytes[1])
            assertEquals(2, t.opens)
        }
    }

    @Test
    fun headerIsRestoredAfterReconnect() {
        runBlocking {
            val t = FlakyTransport()
            val e = Elm327(t)
            e.init("6")
            e.selectEcu("7E4", "7EC")
            t.breakNextWrite = true
            val d = e.query("220101").single() as Reply.Data
            assertEquals(34, d.bytes.size)
        }
    }
}
