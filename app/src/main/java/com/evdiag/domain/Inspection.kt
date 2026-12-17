package com.evdiag.domain

/** Отметка пункта осмотра. */
enum class Mark { NONE, OK, NOTE, BAD }

class ChecklistItem(val id: String, val section: String, val title: String, val ev: Boolean = true, val ice: Boolean = true)

/** Ручной осмотр электромобиля перед покупкой: то, что приложение не может прочитать через адаптер. */
object InspectionChecklist {
    val items: List<ChecklistItem> = listOf(
        ChecklistItem("body_paint", "Кузов и стёкла", "Нет следов покраски и кузовного ремонта"),
        ChecklistItem("body_gaps", "Кузов и стёкла", "Зазоры панелей ровные"),
        ChecklistItem("body_glass", "Кузов и стёкла", "Стёкла без трещин и сколов"),
        ChecklistItem("under_hit", "Днище", "Нет ударов и вмятин на днище и корпусе батареи"),
        ChecklistItem("under_leak", "Днище", "Нет течи охлаждающей жидкости батареи", ice = false),
        ChecklistItem("under_rust", "Днище", "Нет сильной коррозии днища"),
        ChecklistItem("hv_cables", "Высокое напряжение и зарядка", "Оранжевые HV-кабели целые, без потёртостей", ice = false),
        ChecklistItem("hv_ac_port", "Высокое напряжение и зарядка", "Порт AC без следов нагрева и окисления", ice = false),
        ChecklistItem("hv_dc_port", "Высокое напряжение и зарядка", "Порт быстрой зарядки DC без следов нагрева", ice = false),
        ChecklistItem("hv_cable_kit", "Высокое напряжение и зарядка", "Штатный зарядный кабель в комплекте", ice = false),
        ChecklistItem("hv_ac_works", "Высокое напряжение и зарядка", "Зарядка от AC начинается и идёт", ice = false),
        ChecklistItem("hv_dc_works", "Высокое напряжение и зарядка", "Быстрая зарядка DC работает", ice = false),
        ChecklistItem("eng_leak", "Двигатель и жидкости", "Нет течей масла, охлаждающей и тормозной жидкости", ev = false),
        ChecklistItem("eng_oil", "Двигатель и жидкости", "Уровень и цвет масла в норме, нет эмульсии", ev = false),
        ChecklistItem("eng_belt", "Двигатель и жидкости", "Ремни без трещин, нет шума цепи и ремня ГРМ", ev = false),
        ChecklistItem("eng_start", "Двигатель и жидкости", "Холодный запуск без проблем, холостой ход ровный", ev = false),
        ChecklistItem("eng_smoke", "Двигатель и жидкости", "Выхлоп без синего и чёрного дыма, нет повышенного шума", ev = false),
        ChecklistItem("wheel_tires", "Колёса и подвеска", "Износ шин ровный, рисунок протектора одинаковый"),
        ChecklistItem("wheel_knock", "Колёса и подвеска", "Нет стуков и люфтов подвески"),
        ChecklistItem("wheel_brakes", "Колёса и подвеска", "Тормоза без вибрации и скрежета"),
        ChecklistItem("in_wear", "Салон", "Износ салона соответствует пробегу"),
        ChecklistItem("in_climate", "Салон", "Кондиционер и отопитель работают"),
        ChecklistItem("in_electr", "Салон", "Окна, замки, экран и камеры работают"),
        ChecklistItem("in_warn", "Салон", "На приборной панели нет предупреждений"),
        ChecklistItem("drive_accel", "Пробная поездка", "Разгон плавный, без рывков и потери мощности"),
        ChecklistItem("drive_regen", "Пробная поездка", "Рекуперация работает", ice = false),
        ChecklistItem("drive_noise", "Пробная поездка", "Нет посторонних шумов от мотора и редуктора", ice = false),
        ChecklistItem("drive_noise_ice", "Пробная поездка", "Нет посторонних шумов от двигателя и коробки", ev = false),
        ChecklistItem("drive_gear", "Пробная поездка", "Коробка переключается без рывков и пробуксовок", ev = false),
        ChecklistItem("drive_clutch", "Пробная поездка", "Сцепление не буксует (для механики)", ev = false),
        ChecklistItem("doc_vin", "Документы", "VIN на кузове совпадает с документами"),
        ChecklistItem("doc_customs", "Документы", "Таможенные документы оформлены"),
    )

    fun itemsFor(ice: Boolean): List<ChecklistItem> = items.filter { if (ice) it.ice else it.ev }

    fun sectionsFor(ice: Boolean): List<String> = itemsFor(ice).map { it.section }.distinct()

    /** Только отмеченные «замечание» и «проблема» плюс одна строка итога по осмотру. */
    fun evaluate(marks: Map<String, Mark>, ice: Boolean = false): List<CheckResult> {
        val out = mutableListOf<CheckResult>()
        for (it in itemsFor(ice)) {
            when (marks[it.id] ?: Mark.NONE) {
                Mark.BAD -> out += CheckResult(2, "Осмотр: " + it.section, "проблема по пункту «" + it.title + "»")
                Mark.NOTE -> out += CheckResult(1, "Осмотр: " + it.section, "замечание по пункту «" + it.title + "»")
                else -> {}
            }
        }
        return out
    }

    fun checkedCount(marks: Map<String, Mark>, ice: Boolean = false): Int =
        itemsFor(ice).count { (marks[it.id] ?: Mark.NONE) != Mark.NONE }
}

/** Сведение результатов проверок с итогом по батарее. */
object VerdictMerge {
    private fun sev(l: Level): Int = when (l) {
        Level.GREEN -> 0
        Level.YELLOW -> 1
        Level.RED -> 2
        Level.GRAY -> -1
    }

    fun merge(base: VerdictResult, extras: List<CheckResult>): VerdictResult {
        val issues = extras.filter { it.level in 1..2 }
        if (issues.isEmpty()) return base
        val extraSev = issues.maxOf { it.level }
        val newSev = maxOf(sev(base.level), extraSev)
        val level = if (newSev == 2) Level.RED else Level.YELLOW
        val lines = issues.sortedByDescending { it.level }.map { it.title + ": " + it.text }
        val title = if (level == base.level) base.title else if (level == Level.RED) "Серьёзные замечания" else "Требует внимания"
        return VerdictResult(level, title, lines + base.reasons)
    }
}
