package com.evdiag.obd

import com.evdiag.profile.Formula
import java.util.Locale

/** Описание стандартного параметра SAE J1979 (режим 01) и формула его расшифровки. Индексы: b(2) = байт A. */
class PidDef(
    val pid: Int,
    val name: String,
    val unit: String,
    expr: String,
    val decimals: Int = 0,
    private val custom: ((IntArray) -> String)? = null,
) {
    private val formula = if (expr.isEmpty()) null else Formula(expr)

    val hasFormula: Boolean get() = formula != null

    fun value(bytes: IntArray): Double? = formula?.eval(bytes)

    /** bytes — ответ целиком: 41 <pid> A B C D. */
    fun format(bytes: IntArray): String {
        custom?.let { return it(bytes) }
        val v = value(bytes) ?: return StandardPids.rawHex(bytes)
        return "%.${decimals}f %s".format(Locale.US, v, unit).trim()
    }
}

object StandardPids {
    private fun p(pid: Int, name: String, unit: String, expr: String, dec: Int = 0) = PidDef(pid, name, unit, expr, dec)

    private fun fuelStatus(code: Int): String = when (code) {
        0 -> "нет данных"
        1 -> "разомкнутый контур (прогрев)"
        2 -> "замкнутый контур (по лямбда-датчику)"
        4 -> "разомкнутый контур (нагрузка)"
        8 -> "разомкнутый контур (неисправность)"
        16 -> "замкнутый контур (датчик неисправен)"
        else -> "код $code"
    }

    private fun o2Present(m: Int): String {
        val names = mutableListOf<String>()
        for (k in 0..3) if ((m and (1 shl k)) != 0) names += "B1S${k + 1}"
        for (k in 0..3) if ((m and (1 shl (k + 4))) != 0) names += "B2S${k + 1}"
        return if (names.isEmpty()) "нет" else names.joinToString(" ")
    }

    private fun obdStandard(code: Int): String = when (code) {
        1 -> "OBD-II (CARB)"
        2 -> "OBD (EPA)"
        3 -> "OBD и OBD-II"
        4 -> "OBD-I"
        5 -> "не OBD"
        6 -> "EOBD (Европа)"
        7 -> "EOBD и OBD-II"
        8 -> "EOBD и OBD"
        9 -> "EOBD, OBD и OBD-II"
        10 -> "JOBD (Япония)"
        else -> "код $code"
    }

    private val pct = "b(2)*100/255"
    private val trim = "(b(2)-128)*100/128"

    val all: List<PidDef> = listOf(
        PidDef(0x03, "Состояние топливной системы", "", "") { b ->
            if (b.size < 3) "—" else fuelStatus(b[2]) + (if (b.size > 3 && b[3] != 0) "; система 2: " + fuelStatus(b[3]) else "")
        },
        p(0x04, "Нагрузка двигателя", "%", pct),
        p(0x05, "Температура охлаждающей жидкости", "°C", "b(2)-40"),
        p(0x06, "Краткосрочная коррекция топлива (банк 1)", "%", trim, 1),
        p(0x07, "Долгосрочная коррекция топлива (банк 1)", "%", trim, 1),
        p(0x08, "Краткосрочная коррекция топлива (банк 2)", "%", trim, 1),
        p(0x09, "Долгосрочная коррекция топлива (банк 2)", "%", trim, 1),
        p(0x0A, "Давление топлива", "кПа", "b(2)*3"),
        p(0x0B, "Давление во впуске (MAP)", "кПа", "b(2)"),
        p(0x0C, "Обороты двигателя", "об/мин", "u16(2)/4"),
        p(0x0D, "Скорость", "км/ч", "b(2)"),
        p(0x0E, "Угол опережения зажигания", "°", "b(2)/2-64", 1),
        p(0x0F, "Температура воздуха на впуске", "°C", "b(2)-40"),
        p(0x10, "Расход воздуха (MAF)", "г/с", "u16(2)/100", 2),
        p(0x11, "Положение дросселя", "%", pct),
        PidDef(0x13, "Кислородные датчики (установлены)", "", "") { b -> if (b.size < 3) "—" else o2Present(b[2]) },
        p(0x14, "Кислородный датчик B1S1", "В", "b(2)/200", 3),
        p(0x15, "Кислородный датчик B1S2", "В", "b(2)/200", 3),
        p(0x16, "Кислородный датчик B1S3", "В", "b(2)/200", 3),
        p(0x17, "Кислородный датчик B1S4", "В", "b(2)/200", 3),
        p(0x18, "Кислородный датчик B2S1", "В", "b(2)/200", 3),
        p(0x19, "Кислородный датчик B2S2", "В", "b(2)/200", 3),
        p(0x1A, "Кислородный датчик B2S3", "В", "b(2)/200", 3),
        p(0x1B, "Кислородный датчик B2S4", "В", "b(2)/200", 3),
        PidDef(0x1C, "Стандарт диагностики", "", "") { b -> if (b.size < 3) "—" else obdStandard(b[2]) },
        p(0x1F, "Время работы двигателя", "с", "u16(2)"),
        p(0x21, "Пробег с горящей лампой Check Engine", "км", "u16(2)"),
        p(0x22, "Давление в топливной рейке (относительное)", "кПа", "u16(2)*79/1000", 1),
        p(0x23, "Давление в топливной рейке", "кПа", "u16(2)*10"),
        p(0x24, "Лямбда-датчик (широкополосный) B1S1", "λ", "u16(2)/32768", 3),
        p(0x25, "Лямбда-датчик (широкополосный) B1S2", "λ", "u16(2)/32768", 3),
        p(0x28, "Лямбда-датчик (широкополосный) B2S1", "λ", "u16(2)/32768", 3),
        p(0x29, "Лямбда-датчик (широкополосный) B2S2", "λ", "u16(2)/32768", 3),
        p(0x2C, "Команда клапана EGR", "%", pct),
        p(0x2D, "Ошибка EGR", "%", "b(2)*100/128-100", 1),
        p(0x2E, "Продувка адсорбера (EVAP)", "%", pct),
        p(0x2F, "Уровень топлива", "%", pct),
        p(0x30, "Прогревов после сброса ошибок", "", "b(2)"),
        p(0x31, "Пробег после сброса ошибок", "км", "u16(2)"),
        p(0x32, "Давление паров EVAP", "Па", "s16(2)/4", 1),
        p(0x33, "Атмосферное давление", "кПа", "b(2)"),
        p(0x3C, "Температура катализатора B1S1", "°C", "u16(2)/10-40", 1),
        p(0x3D, "Температура катализатора B2S1", "°C", "u16(2)/10-40", 1),
        p(0x3E, "Температура катализатора B1S2", "°C", "u16(2)/10-40", 1),
        p(0x3F, "Температура катализатора B2S2", "°C", "u16(2)/10-40", 1),
        p(0x42, "Напряжение бортсети", "В", "u16(2)/1000", 2),
        p(0x43, "Абсолютная нагрузка", "%", "u16(2)*100/255"),
        p(0x44, "Заданный коэффициент избытка воздуха", "λ", "u16(2)/32768", 3),
        p(0x45, "Относительное положение дросселя", "%", pct),
        p(0x46, "Температура снаружи", "°C", "b(2)-40"),
        p(0x47, "Положение дросселя B", "%", pct),
        p(0x49, "Положение педали акселератора D", "%", pct),
        p(0x4A, "Положение педали акселератора E", "%", pct),
        p(0x4C, "Заданное положение привода дросселя", "%", pct),
        p(0x4D, "Время с горящей лампой Check Engine", "мин", "u16(2)"),
        p(0x4E, "Время после сброса ошибок", "мин", "u16(2)"),
        p(0x5A, "Относительное положение педали", "%", pct),
        p(0x5C, "Температура масла", "°C", "b(2)-40"),
        p(0x5E, "Расход топлива", "л/ч", "u16(2)/20", 1),
    )

    private val byPid = all.associateBy { it.pid }

    fun find(pid: Int): PidDef? = byPid[pid]

    /** Данные ответа без заголовка (41 xx) в виде hex, если формулы для параметра нет. */
    fun rawHex(bytes: IntArray): String =
        bytes.drop(2).joinToString(" ") { "%02X".format(it and 0xFF) }.ifEmpty { "—" }
}

/** Состояние монитора готовности (PID 01 01): лампа Check Engine, число кодов и готовность систем. */
class MonitorStatus(val milOn: Boolean, val dtcCount: Int, val diesel: Boolean, val items: List<Pair<String, Boolean>>)

object Readiness {
    private val continuous = listOf("Пропуски зажигания", "Топливная система", "Прочие компоненты")
    private val spark = listOf(
        "Катализатор", "Подогрев катализатора", "Система EVAP", "Вторичный воздух",
        "Кондиционер", "Кислородный датчик", "Подогрев кислородного датчика", "EGR",
    )
    private val diesel = listOf(
        "Катализатор NMHC", "Система NOx/SCR", "(резерв)", "Давление наддува",
        "(резерв)", "Датчик выхлопных газов", "Сажевый фильтр (DPF)", "EGR / VVT",
    )

    /** bytes — полный ответ 41 01 A B C D. В items true = система проверена («готов»), false = проверка не завершена. */
    fun decode(bytes: IntArray): MonitorStatus? {
        if (bytes.size < 6 || bytes[0] != 0x41 || bytes[1] != 0x01) return null
        val a = bytes[2]
        val b = bytes[3]
        val c = bytes[4]
        val d = bytes[5]
        val isDiesel = (b and 0x08) != 0
        val items = mutableListOf<Pair<String, Boolean>>()
        for (k in 0..2) {
            if ((b and (1 shl k)) != 0) items += continuous[k] to ((b and (1 shl (k + 4))) == 0)
        }
        val names = if (isDiesel) diesel else spark
        for (k in 0..7) {
            if ((c and (1 shl k)) != 0) items += names[k] to ((d and (1 shl k)) == 0)
        }
        return MonitorStatus((a and 0x80) != 0, a and 0x7F, isDiesel, items)
    }
}
