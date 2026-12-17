package com.evdiag.domain

/** Отметка пункта осмотра. */
enum class Mark { NONE, OK, NOTE, BAD }

class ChecklistItem(val id: String, val section: String, val title: String)

/** Ручной осмотр электромобиля перед покупкой: то, что приложение не может прочитать через адаптер. */
object InspectionChecklist {
    val items: List<ChecklistItem> = listOf(
        ChecklistItem("body_paint", "Кузов и стёкла", "Нет следов покраски и кузовного ремонта"),
        ChecklistItem("body_gaps", "Кузов и стёкла", "Зазоры панелей ровные"),
        ChecklistItem("body_glass", "Кузов и стёкла", "Стёкла без трещин и сколов"),
        ChecklistItem("under_hit", "Днище и батарея", "Нет ударов и вмятин на днище и корпусе батареи"),
        ChecklistItem("under_leak", "Днище и батарея", "Нет течи охлаждающей жидкости батареи"),
        ChecklistItem("under_rust", "Днище и батарея", "Нет сильной коррозии днища"),
        ChecklistItem("hv_cables", "Высокое напряжение и зарядка", "Оранжевые HV-кабели целые, без потёртостей"),
        ChecklistItem("hv_ac_port", "Высокое напряжение и зарядка", "Порт AC без следов нагрева и окисления"),
        ChecklistItem("hv_dc_port", "Высокое напряжение и зарядка", "Порт быстрой зарядки DC без следов нагрева"),
        ChecklistItem("hv_cable_kit", "Высокое напряжение и зарядка", "Штатный зарядный кабель в комплекте"),
        ChecklistItem("hv_ac_works", "Высокое напряжение и зарядка", "Зарядка от AC начинается и идёт"),
        ChecklistItem("hv_dc_works", "Высокое напряжение и зарядка", "Быстрая зарядка DC работает"),
        ChecklistItem("wheel_tires", "Колёса и подвеска", "Износ шин ровный, рисунок протектора одинаковый"),
        ChecklistItem("wheel_knock", "Колёса и подвеска", "Нет стуков и люфтов подвески"),
        ChecklistItem("wheel_brakes", "Колёса и подвеска", "Тормоза без вибрации и скрежета"),
        ChecklistItem("in_wear", "Салон", "Износ салона соответствует пробегу"),
        ChecklistItem("in_climate", "Салон", "Кондиционер и отопитель работают"),
        ChecklistItem("in_electr", "Салон", "Окна, замки, экран и камеры работают"),
        ChecklistItem("in_warn", "Салон", "На приборной панели нет предупреждений"),
        ChecklistItem("drive_accel", "Пробная поездка", "Разгон плавный, без рывков и потери мощности"),
        ChecklistItem("drive_regen", "Пробная поездка", "Рекуперация работает"),
        ChecklistItem("drive_noise", "Пробная поездка", "Нет посторонних шумов от мотора и редуктора"),
        ChecklistItem("doc_vin", "Документы", "VIN на кузове совпадает с документами"),
        ChecklistItem("doc_customs", "Документы", "Таможенные документы оформлены"),
    )

    val sections: List<String> get() = items.map { it.section }.distinct()

    /** Только отмеченные «замечание» и «проблема» плюс одна строка итога по осмотру. */
    fun evaluate(marks: Map<String, Mark>): List<CheckResult> {
        val out = mutableListOf<CheckResult>()
        for (it in items) {
            when (marks[it.id] ?: Mark.NONE) {
                Mark.BAD -> out += CheckResult(2, it.section, it.title)
                Mark.NOTE -> out += CheckResult(1, it.section, it.title)
                else -> {}
            }
        }
        return out
    }

    fun checkedCount(marks: Map<String, Mark>): Int = items.count { (marks[it.id] ?: Mark.NONE) != Mark.NONE }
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
