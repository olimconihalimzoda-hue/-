package com.evdiag.domain

import java.util.Locale

/** level: 0 — норма, 1 — внимание, 2 — проблема, 3 — информация. */
data class CheckResult(val level: Int, val title: String, val text: String)

private fun f1(v: Double) = "%.1f".format(Locale.US, v)

/** Тест генератора и аккумулятора по напряжению бортсети. */
object AlternatorCheck {
    /** off — двигатель выключен; idle — холостые; rev — ~2500 об/мин; load — холостые с потребителями. */
    fun evaluate(off: Double?, idle: Double?, rev: Double?, load: Double?): List<CheckResult> {
        val out = mutableListOf<CheckResult>()
        if (off != null) {
            out += when {
                off < 11.8 -> CheckResult(2, "Аккумулятор", "${f1(off)} В при выключенном двигателе — сильно разряжен или изношен.")
                off < 12.4 -> CheckResult(1, "Аккумулятор", "${f1(off)} В — разряжен, зарядите и перепроверьте.")
                else -> CheckResult(0, "Аккумулятор", "${f1(off)} В — заряд в норме.")
            }
        }
        val charging = listOfNotNull(idle, rev, load)
        if (charging.isEmpty()) {
            if (out.isEmpty()) out += CheckResult(3, "Нет данных", "Сделайте хотя бы один замер.")
            return out
        }
        if (idle != null) {
            out += when {
                off != null && idle <= off + 0.3 -> CheckResult(2, "Зарядка на холостых", "${f1(idle)} В — напряжение не выросло после запуска: генератор почти не заряжает.")
                idle < 13.0 -> CheckResult(2, "Зарядка на холостых", "${f1(idle)} В — слишком низкое для работающего генератора.")
                idle < 13.5 -> CheckResult(1, "Зарядка на холостых", "${f1(idle)} В — на нижней границе нормы (13,5–14,8 В).")
                idle <= 14.8 -> CheckResult(0, "Зарядка на холостых", "${f1(idle)} В — норма.")
                else -> CheckResult(2, "Зарядка на холостых", "${f1(idle)} В — перезаряд, возможна неисправность регулятора напряжения.")
            }
        }
        if (rev != null) {
            out += when {
                rev < 13.2 -> CheckResult(2, "Зарядка на 2500 об/мин", "${f1(rev)} В — генератор не вытягивает.")
                rev > 14.8 -> CheckResult(2, "Зарядка на 2500 об/мин", "${f1(rev)} В — перезаряд, проверьте регулятор.")
                else -> CheckResult(0, "Зарядка на 2500 об/мин", "${f1(rev)} В — норма.")
            }
        }
        if (load != null) {
            val ref = idle
            out += when {
                load < 12.8 -> CheckResult(2, "С нагрузкой", "${f1(load)} В с потребителями — генератор не справляется.")
                ref != null && ref - load > 0.7 -> CheckResult(1, "С нагрузкой", "${f1(load)} В: просадка ${f1(ref - load)} В от холостых, генератор слабеет.")
                else -> CheckResult(0, "С нагрузкой", "${f1(load)} В — держится.")
            }
        }
        if (out.none { it.level >= 1 }) {
            out += CheckResult(3, "Итог", "Генератор и аккумулятор по напряжению в норме. Если есть код P0626, проверьте разъём и провод клеммы F.")
        } else if (out.any { it.level == 2 }) {
            out += CheckResult(3, "Итог", "Нужна проверка генератора, регулятора и проводки в сервисе.")
        }
        return out
    }
}

/** Анализ топливных коррекций (значения в %). */
object FuelTrimCheck {
    class Point(val label: String, val stft: Double?, val ltft: Double?)

    fun evaluate(points: List<Point>): List<CheckResult> {
        val out = mutableListOf<CheckResult>()
        val valid = points.filter { it.ltft != null || it.stft != null }
        if (valid.isEmpty()) return listOf(CheckResult(3, "Нет данных", "Машина не отдала коррекции топлива."))
        for (p in valid) {
            val l = p.ltft
            val s = p.stft
            if (l != null) {
                out += when {
                    kotlin.math.abs(l) <= 5 -> CheckResult(0, "Долгосрочная, ${p.label}", "${f1(l)}% — норма.")
                    kotlin.math.abs(l) <= 10 -> CheckResult(1, "Долгосрочная, ${p.label}", "${f1(l)}% — заметное отклонение.")
                    else -> CheckResult(2, "Долгосрочная, ${p.label}", "${f1(l)}% — сильное отклонение.")
                }
            }
            if (s != null && kotlin.math.abs(s) > 10) {
                out += CheckResult(1, "Краткосрочная, ${p.label}", "${f1(s)}% — смесь сильно «гуляет».")
            }
        }
        val idle = valid.firstOrNull()?.ltft
        val rev = valid.getOrNull(1)?.ltft
        if (idle != null && rev != null) {
            if (idle > 8 && rev < idle - 5) {
                out += CheckResult(3, "Вывод", "Смесь бедная на холостых и выравнивается на оборотах — типичный подсос воздуха во впуске.")
            } else if (idle > 8 && rev > 8) {
                out += CheckResult(3, "Вывод", "Бедная смесь везде: проверьте датчик MAF, давление топлива, форсунки.")
            } else if (idle < -8 && rev < -8) {
                out += CheckResult(3, "Вывод", "Богатая смесь везде: проверьте форсунки, датчик температуры, давление топлива.")
            }
        }
        if (out.none { it.level >= 1 }) out += CheckResult(3, "Вывод", "Коррекции в норме: подсосов воздуха и явных проблем с топливом не видно.")
        return out
    }
}

/** Тест прогрева: за сколько секунд двигатель набрал рабочую температуру. */
object WarmupCheck {
    fun evaluate(startTemp: Double, endTemp: Double, secondsTo75: Int?, totalSeconds: Int): List<CheckResult> {
        val out = mutableListOf<CheckResult>()
        out += CheckResult(3, "Замер", "Старт ${f1(startTemp)} °C, через ${totalSeconds / 60} мин ${f1(endTemp)} °C.")
        when {
            secondsTo75 == null && endTemp < 75 && totalSeconds >= 600 ->
                out += CheckResult(2, "Термостат", "За ${totalSeconds / 60} мин двигатель не прогрелся до 75 °C — вероятно, термостат застрял открытым.")
            secondsTo75 == null ->
                out += CheckResult(1, "Прогрев", "Замер закончился раньше, чем двигатель дошёл до 75 °C. Повторите дольше.")
            else -> out += CheckResult(0, "Прогрев", "Дошёл до 75 °C за ${secondsTo75 / 60} мин ${secondsTo75 % 60} с — нормально.")
        }
        if (endTemp > 110) out += CheckResult(2, "Перегрев", "${f1(endTemp)} °C — перегрев, остановите двигатель.")
        return out
    }
}

/** Результаты самопроверок ЭБУ (режим 06). */
object Mode06 {
    class Test(val mid: Int, val tid: Int, val value: Int, val min: Int, val max: Int) {
        val pass: Boolean get() = value in min..max
    }

    fun midName(mid: Int): String = when (mid) {
        0x01 -> "Лямбда-датчик B1S1"
        0x02 -> "Лямбда-датчик B1S2"
        0x05 -> "Лямбда-датчик B2S1"
        0x06 -> "Лямбда-датчик B2S2"
        0x21 -> "Катализатор банк 1"
        0x22 -> "Катализатор банк 2"
        0x31 -> "Система EGR"
        0x39 -> "Клапан VVT"
        0x3A -> "Клапан VVT банк 2"
        0x41 -> "Подогрев лямбда B1S1"
        0x42 -> "Подогрев лямбда B1S2"
        0x45 -> "Подогрев лямбда B2S1"
        0x46 -> "Подогрев лямбда B2S2"
        0x3C -> "Система EVAP"
        0xA0 -> "Пропуски зажигания, все цилиндры"
        in 0xA1..0xAC -> "Пропуски зажигания, цилиндр ${mid - 0xA0}"
        else -> "Тест %02X".format(mid)
    }

    fun isKnown(mid: Int): Boolean = !midName(mid).startsWith("Тест ")

    /** Только известные тесты (катализатор, лямбда, пропуски зажигания…): их провал считается проблемой. */
    fun failedKnown(tests: List<Test>): List<Test> = tests.filter { isKnown(it.mid) && !it.pass }

    /** Ответ 46: группы по 9 байт — MID, TID, единицы, значение(2), минимум(2), максимум(2). */
    fun parse(bytes: IntArray): List<Test> {
        val out = mutableListOf<Test>()
        var i = 1
        while (i + 8 < bytes.size) {
            val mid = bytes[i]
            val tid = bytes[i + 1]
            val v = (bytes[i + 3] shl 8) or bytes[i + 4]
            val mn = (bytes[i + 5] shl 8) or bytes[i + 6]
            val mx = (bytes[i + 7] shl 8) or bytes[i + 8]
            out += Test(mid, tid, v, mn, mx)
            i += 9
        }
        return out
    }

    fun summarize(tests: List<Test>): List<CheckResult> {
        if (tests.isEmpty()) return listOf(CheckResult(3, "Режим 06", "Машина не отдаёт результаты самопроверок."))
        val out = mutableListOf<CheckResult>()
        val fails = tests.filter { !it.pass }
        val byMid = tests.groupBy { it.mid }
        for ((mid, list) in byMid.toSortedMap()) {
            val bad = list.filter { !it.pass }
            out += when {
                bad.isEmpty() -> CheckResult(0, midName(mid), "в норме (${list.size} тест.)")
                !isKnown(mid) -> CheckResult(3, midName(mid), "тест производителя: не пройдено ${bad.size} из ${list.size}, без документации марки не оценить")
                else -> CheckResult(2, midName(mid), "не пройдено ${bad.size} из ${list.size}")
            }
        }
        val knownFails = failedKnown(tests)
        out += if (knownFails.isEmpty() && fails.isEmpty()) CheckResult(3, "Итог", "Все самопроверки ЭБУ пройдены.")
        else if (knownFails.isEmpty()) CheckResult(3, "Итог", "Известные тесты пройдены. Тесты производителя без документации не оцениваются.")
        else CheckResult(3, "Итог", "Не пройдено тестов: ${knownFails.size}. Покажите список мастеру.")
        return out
    }
}
