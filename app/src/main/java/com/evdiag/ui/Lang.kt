package com.evdiag.ui

import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit

/** Язык интерфейса: русский (по умолчанию) или таджикский. Перевод идёт по словарю, незнакомый текст остаётся русским. */
object Lang {
    var tajik by mutableStateOf(false)

    private val cache = HashMap<String, String>()
    private val prefixes = listOf("• ", "✅ ", "⚠️ ", "❌ ", "ℹ️ ", "← ")
    private val seps = listOf(": ", " — ")

    private val frags: List<Pair<String, String>> by lazy {
        TAJIK.entries
            .filter { (k, _) -> k.length >= 3 && (!k.first().isLetterOrDigit() || !k.last().isLetterOrDigit()) }
            .sortedByDescending { it.key.length }
            .map { it.key to it.value }
    }

    fun tr(s: String): String {
        if (!tajik || s.isEmpty()) return s
        synchronized(cache) {
            cache[s]?.let { return it }
        }
        val r = translate(s, 0)
        synchronized(cache) {
            if (cache.size > 4000) cache.clear()
            cache[s] = r
        }
        return r
    }

    private fun translate(s: String, depth: Int): String {
        TAJIK[s]?.let { return it }
        if (depth > 3) return s
        for (p in prefixes) {
            if (s.startsWith(p) && s.length > p.length) return p + translate(s.substring(p.length), depth + 1)
        }
        for (sep in seps) {
            val i = s.indexOf(sep)
            if (i > 0) {
                val left = translate(s.substring(0, i), depth + 1)
                val right = translate(s.substring(i + sep.length), depth + 1)
                if (left != s.substring(0, i) || right != s.substring(i + sep.length)) return left + sep + right
            }
        }
        var r = s
        for ((k, v) in frags) if (r.contains(k)) r = r.replace(k, v)
        return r
    }
}

/** Заменяет material3.Text: переводит строку на выбранный язык. */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    maxLines: Int = Int.MAX_VALUE,
    softWrap: Boolean = true,
    style: TextStyle = LocalTextStyle.current,
) {
    androidx.compose.material3.Text(
        text = Lang.tr(text),
        modifier = modifier,
        color = color,
        fontSize = fontSize,
        fontWeight = fontWeight,
        fontFamily = fontFamily,
        maxLines = maxLines,
        softWrap = softWrap,
        style = style,
    )
}
