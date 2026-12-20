package com.evdiag.domain

import com.evdiag.data.InspectionRecord
import java.util.Locale

/** Сравнение двух проверок одной машины: что изменилось между старой и новой. */
object RecordCompare {
    private fun rank(level: String) = when (level) { "GREEN" -> 0; "YELLOW" -> 1; "RED" -> 2; else -> -1 }

    private fun levelName(level: String) = when (level) {
        "GREEN" -> "зелёный"; "YELLOW" -> "жёлтый"; "RED" -> "красный"; else -> "нет данных"
    }

    fun compare(older: InspectionRecord, newer: InspectionRecord): List<CheckResult> {
        val out = mutableListOf<CheckResult>()
        if (older.vin.isNotBlank() && newer.vin.isNotBlank() && older.vin != newer.vin) {
            out += CheckResult(1, "Разные машины", "VIN не совпадает: сравнение может быть неточным.")
        }
        val ro = rank(older.level)
        val rn = rank(newer.level)
        out += when {
            ro < 0 || rn < 0 -> CheckResult(3, "Итог", "${levelName(older.level)} → ${levelName(newer.level)}")
            rn > ro -> CheckResult(2, "Итог", "Стало хуже: ${levelName(older.level)} → ${levelName(newer.level)}")
            rn < ro -> CheckResult(0, "Итог", "Стало лучше: ${levelName(older.level)} → ${levelName(newer.level)}")
            else -> CheckResult(3, "Итог", "Без изменений: ${levelName(newer.level)}")
        }
        val so = older.soh
        val sn = newer.soh
        if (so != null && sn != null) {
            val d = sn - so
            val t = "SOH %.0f%% → %.0f%% (%+.1f п.п.)".format(Locale.US, so, sn, d)
            out += when {
                d <= -3.0 -> CheckResult(2, "Износ батареи", "$t: заметное снижение.")
                d <= -1.0 -> CheckResult(1, "Износ батареи", "$t: небольшое снижение.")
                else -> CheckResult(0, "Износ батареи", "$t: в пределах нормы измерения.")
            }
        }
        val po = older.spreadMv
        val pn = newer.spreadMv
        if (po != null && pn != null) {
            val d = pn - po
            val t = "Разброс ячеек %.0f → %.0f мВ".format(Locale.US, po, pn)
            out += when {
                d >= 30.0 -> CheckResult(2, "Ячейки", "$t: разброс вырос.")
                d >= 10.0 -> CheckResult(1, "Ячейки", "$t: немного вырос.")
                else -> CheckResult(0, "Ячейки", t)
            }
        }
        if (newer.dtcCount != older.dtcCount) {
            out += CheckResult(
                if (newer.dtcCount > older.dtcCount) 1 else 0,
                "Ошибки",
                "Кодов ошибок: ${older.dtcCount} → ${newer.dtcCount}.",
            )
        }
        if (older.mileage.isNotBlank() && newer.mileage.isNotBlank() && older.mileage != newer.mileage) {
            out += CheckResult(3, "Пробег", "${older.mileage} → ${newer.mileage}")
        }
        return out
    }
}
