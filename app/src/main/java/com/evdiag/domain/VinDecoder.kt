package com.evdiag.domain

/** Что удалось понять по VIN без интернета. */
data class VinInfo(
    val valid: Boolean,
    val country: String?,
    val maker: String?,
    val year: Int?,
    val checkDigitOk: Boolean?,
    val note: String,
) {
    fun summary(): String {
        if (!valid) return note
        val parts = listOfNotNull(maker, country, year?.let { "$it г." })
        return parts.joinToString(", ").ifEmpty { "Производитель не определён" }
    }
}

/** Расшифровка VIN (ISO 3779) по первым символам и 10-му символу. Только справочно. */
object VinDecoder {
    private val makers = mapOf(
        "LC0" to "BYD", "LGX" to "BYD", "LC6" to "BYD", "LNB" to "BAIC", "LNP" to "NAC (MG)",
        "LSV" to "SAIC-Volkswagen", "LFV" to "FAW-Volkswagen", "LHG" to "GAC-Honda", "LGB" to "Dongfeng Nissan",
        "LDC" to "Dongfeng Peugeot/Citroen", "LGW" to "Great Wall", "LVV" to "Chery", "LVS" to "Changan Ford",
        "LB3" to "Geely", "L6T" to "Geely", "LJD" to "Dongfeng Yueda Kia", "LSG" to "SAIC-GM", "LSJ" to "SAIC (MG/Roewe)",
        "LRW" to "Tesla (Китай)", "LRB" to "Buick (Китай)", "LZW" to "SAIC-GM-Wuling", "LMG" to "GAC",
        "LNA" to "GAC (Aion)", "LK6" to "Changan", "LBV" to "BMW Brilliance", "LE4" to "Beijing Benz",
        "5YJ" to "Tesla", "7SA" to "Tesla", "XP7" to "Tesla (Берлин)", "SFZ" to "Tesla (Берлин)",
        "KMH" to "Hyundai", "KMC" to "Hyundai", "KNA" to "Kia", "KND" to "Kia", "KNM" to "Renault Samsung",
        "KPT" to "SsangYong", "JTD" to "Toyota", "JTM" to "Toyota", "JTN" to "Toyota", "JT2" to "Toyota",
        "JN1" to "Nissan", "JHM" to "Honda", "JMZ" to "Mazda", "JS3" to "Suzuki", "JF1" to "Subaru", "JA3" to "Mitsubishi",
        "WVW" to "Volkswagen", "WVG" to "Volkswagen", "WAU" to "Audi", "WBA" to "BMW", "WBS" to "BMW M",
        "WDB" to "Mercedes-Benz", "WDD" to "Mercedes-Benz", "WDC" to "Mercedes-Benz", "WP0" to "Porsche",
        "W0L" to "Opel", "VF1" to "Renault", "VF3" to "Peugeot", "VF7" to "Citroen", "ZFA" to "Fiat",
        "YV1" to "Volvo", "SAL" to "Land Rover", "SAJ" to "Jaguar", "TMB" to "Skoda", "VSS" to "SEAT",
        "1G1" to "Chevrolet", "1GC" to "Chevrolet", "1FA" to "Ford", "1FT" to "Ford", "1HG" to "Honda",
        "2HG" to "Honda (Канада)", "3VW" to "Volkswagen (Мексика)", "5NP" to "Hyundai (США)", "5XY" to "Kia (США)",
        "XTA" to "LADA (ВАЗ)", "XTT" to "УАЗ", "Z8N" to "Nissan (Россия)", "KL1" to "Daewoo/Chevrolet",
        "MR0" to "Toyota (Таиланд)", "MA1" to "Mahindra", "NMT" to "Toyota (Турция)", "TRU" to "Audi (Венгрия)",
        "U5Y" to "Kia (Словакия)", "TMA" to "Hyundai (Чехия)", "RL4" to "Chery (Таиланд)",
    )

    private val countries = listOf(
        "1" to "США", "4" to "США", "5" to "США", "2" to "Канада", "3" to "Мексика",
        "J" to "Япония", "K" to "Корея", "L" to "Китай", "W" to "Германия", "V" to "Франция/Испания",
        "S" to "Великобритания/Польша", "Z" to "Италия", "Y" to "Швеция/Финляндия", "T" to "Чехия/Венгрия/Турция",
        "X" to "Россия", "M" to "Индия/Таиланд", "R" to "Тайвань/Таиланд", "6" to "Австралия", "9" to "Бразилия",
        "U" to "Словакия/Румыния", "H" to "Китай", "N" to "Турция", "A" to "ЮАР",
    )

    private val yearChars = "ABCDEFGHJKLMNPRSTVWXY123456789"

    private val weights = intArrayOf(8, 7, 6, 5, 4, 3, 2, 10, 0, 9, 8, 7, 6, 5, 4, 3, 2)

    private fun translit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        'A', 'J' -> 1
        'B', 'K', 'S' -> 2
        'C', 'L', 'T' -> 3
        'D', 'M', 'U' -> 4
        'E', 'N', 'V' -> 5
        'F', 'W' -> 6
        'G', 'P', 'X' -> 7
        'H', 'Y' -> 8
        'R', 'Z' -> 9
        else -> -1
    }

    fun checkDigitOk(vin: String): Boolean? {
        if (vin.length != 17) return null
        var sum = 0
        for (i in 0 until 17) {
            val v = translit(vin[i])
            if (v < 0) return null
            sum += v * weights[i]
        }
        val r = sum % 11
        val expected = if (r == 10) 'X' else ('0' + r)
        return vin[8] == expected
    }

    fun decode(raw: String): VinInfo {
        val vin = raw.trim().uppercase()
        if (vin.length != 17) return VinInfo(false, null, null, null, null, "VIN должен содержать 17 символов.")
        if (vin.any { it == 'I' || it == 'O' || it == 'Q' || !(it.isDigit() || it in 'A'..'Z') }) {
            return VinInfo(false, null, null, null, null, "В VIN есть недопустимые символы (I, O, Q не используются).")
        }
        val country = countries.firstOrNull { vin.startsWith(it.first) }?.second
        val maker = makers[vin.substring(0, 3)]
        val idx = yearChars.indexOf(vin[9])
        // Для 30-летнего цикла: буква в 7-й позиции у легковых США означает 2010+, цифра — 1980–2009.
        // Для остальных регионов определяем по правдоподобию: берём ближайший год не позже следующего.
        val year = if (idx < 0) null else {
            val modern = 2010 + idx
            val old = 1980 + idx
            when {
                modern > 2040 -> old
                vin[6].isLetter() -> modern
                vin[6].isDigit() && old >= 1980 && modern > 2027 -> old
                else -> modern
            }
        }
        val check = checkDigitOk(vin)
        val usOrCn = vin[0] in "12345L"
        val note = when {
            usOrCn && check == false -> "Контрольная цифра VIN не сходится: возможна опечатка или нестандартный номер."
            else -> ""
        }
        return VinInfo(true, country, maker, year, if (usOrCn) check else null, note)
    }
}
