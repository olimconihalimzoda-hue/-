package com.evdiag.domain

/** Предупреждения по текущим показаниям Live. Работает по названию параметра и тексту значения («92 °C»). */
object LiveAlerts {
    private fun num(text: String): Double? =
        Regex("-?[0-9]+(?:[.,][0-9]+)?").find(text)?.value?.replace(',', '.')?.toDoubleOrNull()

    fun check(name: String, valueText: String): String? {
        val v = num(valueText) ?: return null
        val n = name.lowercase()
        return when {
            n.contains("охлаждающей") && v >= 110 -> "Перегрев двигателя: остановитесь и дайте остыть."
            n.contains("охлаждающей") && v >= 100 -> "Температура высокая: следите за охлаждением."
            n.contains("напряжение бортсети") && v < 11.8 -> "Низкое напряжение бортсети: аккумулятор или генератор."
            n.contains("напряжение бортсети") && v > 15.0 -> "Слишком высокое напряжение бортсети: регулятор или генератор."
            n.contains("температура") && n.contains("батаре") && v >= 50 -> "Батарея горячая: избегайте быстрой зарядки и нагрузки."
            n.contains("температура") && n.contains("батаре") && v <= -10 -> "Батарея очень холодная: ёмкость и мощность снижены."
            n.contains("давление масла") && v < 100 && valueText.contains("кПа") -> "Низкое давление масла."
            else -> null
        }
    }
}
