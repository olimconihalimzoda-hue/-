package com.evdiag

import com.evdiag.domain.CheckResult
import com.evdiag.domain.InspectionChecklist
import com.evdiag.domain.Level
import com.evdiag.domain.Mark
import com.evdiag.domain.Mode06
import com.evdiag.domain.VerdictMerge
import com.evdiag.domain.VerdictResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InspectionTests {
    private val green = VerdictResult(Level.GREEN, "Состояние хорошее", listOf("ok"))
    private val gray = VerdictResult(Level.GRAY, "Недостаточно данных", listOf("нет данных"))

    @Test
    fun checklistBadMakesRed() {
        val marks = mapOf("under_hit" to Mark.BAD)
        val r = VerdictMerge.merge(green, InspectionChecklist.evaluate(marks))
        assertEquals(Level.RED, r.level)
        assertTrue(r.reasons.first().contains("днище"))
    }

    @Test
    fun noteMakesYellow() {
        val r = VerdictMerge.merge(green, listOf(CheckResult(1, "Check Engine", "горит")))
        assertEquals(Level.YELLOW, r.level)
    }

    @Test
    fun grayStaysGrayWithoutIssues() {
        val r = VerdictMerge.merge(gray, listOf(CheckResult(0, "VIN", "ок"), CheckResult(3, "i", "инфо")))
        assertEquals(Level.GRAY, r.level)
    }

    @Test
    fun grayBecomesYellowOnIssue() {
        val r = VerdictMerge.merge(gray, listOf(CheckResult(1, "Сброс ошибок", "недавно")))
        assertEquals(Level.YELLOW, r.level)
    }

    @Test
    fun checklistIdsUnique() {
        val ids = InspectionChecklist.items.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun manufacturerMode06IgnoredInVerdict() {
        val tests = listOf(Mode06.Test(0x81, 1, 500, 0, 100), Mode06.Test(0x21, 1, 5, 0, 100))
        assertTrue(Mode06.failedKnown(tests).isEmpty())
        val bad = listOf(Mode06.Test(0x21, 1, 500, 0, 100))
        assertEquals(1, Mode06.failedKnown(bad).size)
    }

    @Test
    fun iceVerdict() {
        assertEquals(Level.GREEN, com.evdiag.domain.Verdict.evaluateIce(emptyList(), true).level)
        assertEquals(Level.YELLOW, com.evdiag.domain.Verdict.evaluateIce(listOf("P0626"), true).level)
        assertEquals(Level.GRAY, com.evdiag.domain.Verdict.evaluateIce(emptyList(), false).level)
    }

    @Test
    fun iceChecklistHasNoHighVoltage() {
        val ice = InspectionChecklist.itemsFor(true)
        assertTrue(ice.none { it.id.startsWith("hv_") })
        assertTrue(ice.any { it.id == "eng_oil" })
        val ev = InspectionChecklist.itemsFor(false)
        assertTrue(ev.any { it.id == "hv_dc_works" })
        assertTrue(ev.none { it.id == "eng_oil" })
    }
}
