package com.evdiag.domain

import java.util.Locale

/** Секундомер разгона по показаниям скорости (км/ч). Начало — момент, когда скорость стала больше 0 после остановки. */
class AccelTimer {
    var startMs: Long? = null
        private set
    var t60: Double? = null
        private set
    var t100: Double? = null
        private set
    var maxSpeed: Int = 0
        private set
    private var armed = false

    /** true, когда замер завершён (достигнуто 100 км/ч). */
    val done: Boolean get() = t100 != null

    val running: Boolean get() = startMs != null && !done

    fun feed(nowMs: Long, speed: Int) {
        if (done) return
        if (startMs == null) {
            if (speed <= 1) armed = true
            else if (armed) startMs = nowMs
            return
        }
        if (speed > maxSpeed) maxSpeed = speed
        val sec = (nowMs - startMs!!) / 1000.0
        if (t60 == null && speed >= 60) t60 = sec
        if (t100 == null && speed >= 100) t100 = sec
    }

    fun ready(): Boolean = armed && startMs == null

    fun result(): List<CheckResult> {
        val s = startMs
        if (s == null) return listOf(CheckResult(3, "Разгон", "Замер не начался: машина не тронулась с места."))
        val out = mutableListOf<CheckResult>()
        t60?.let { out += CheckResult(3, "0–60 км/ч", "%.1f с".format(Locale.US, it)) }
        t100?.let { out += CheckResult(3, "0–100 км/ч", "%.1f с".format(Locale.US, it)) }
        if (t100 == null) out += CheckResult(3, "Замер не закончен", "Максимальная скорость: $maxSpeed км/ч.")
        out += CheckResult(
            3,
            "Как читать",
            "Время зависит от нагрузки, уклона, заряда или топлива и покрытия. Сравнивайте только с замерами на той же машине. " +
                "Проводите тест на закрытой дороге и соблюдайте правила.",
        )
        return out
    }
}

/** Оценка качества адаптера ELM327 по ответам на служебные команды и времени отклика. */
object AdapterCheck {
    class Input(
        val version: String?,
        val describe: String?,
        val voltage: Double?,
        val latenciesMs: List<Long>,
        val failures: Int,
        val attempts: Int,
    )

    fun evaluate(i: Input): List<CheckResult> {
        val out = mutableListOf<CheckResult>()
        val v = i.version.orEmpty()
        out += when {
            v.isEmpty() -> CheckResult(1, "Версия", "Адаптер не назвал версию (ATI).")
            v.contains("1.5") -> CheckResult(
                1,
                "Версия",
                "$v: за этой версией часто скрываются дешёвые копии с урезанными функциями. Для электромобилей лучше адаптер на чипе от известного производителя (например, OBDLink, Vgate, Veepeak).",
            )
            v.contains("2.") -> CheckResult(0, "Версия", v)
            else -> CheckResult(3, "Версия", v)
        }
        i.describe?.takeIf { it.isNotBlank() }?.let { out += CheckResult(3, "Протокол", it) }
        i.voltage?.let {
            out += when {
                it < 11.5 -> CheckResult(1, "Напряжение на разъёме", "%.1f В: низкое, зажигание выключено или слабый аккумулятор.".format(Locale.US, it))
                else -> CheckResult(0, "Напряжение на разъёме", "%.1f В".format(Locale.US, it))
            }
        }
        if (i.attempts > 0) {
            val okN = i.attempts - i.failures
            out += when {
                i.failures == 0 -> CheckResult(0, "Ответы на запросы", "$okN из ${i.attempts}: без пропусков.")
                i.failures * 4 <= i.attempts -> CheckResult(1, "Ответы на запросы", "$okN из ${i.attempts}: есть пропуски. Проверьте разъём и положение адаптера.")
                else -> CheckResult(2, "Ответы на запросы", "$okN из ${i.attempts}: связь нестабильная. Попробуйте другой адаптер или другое подключение.")
            }
        }
        if (i.latenciesMs.isNotEmpty()) {
            val avg = i.latenciesMs.average()
            val max = i.latenciesMs.max()
            out += when {
                avg > 400 -> CheckResult(1, "Скорость отклика", "в среднем %.0f мс, максимум $max мс: медленно, Live будет обновляться редко.".format(Locale.US, avg))
                else -> CheckResult(0, "Скорость отклика", "в среднем %.0f мс, максимум $max мс.".format(Locale.US, avg))
            }
        }
        return out
    }
}
