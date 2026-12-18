package com.evdiag.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.evdiag.data.FileShare
import com.evdiag.domain.Level

/** Раздел для покупателя: как проверить машину перед покупкой, понятный вывод и вопросы продавцу. */
@Composable
fun BuyerScreen(vm: DiagViewModel) {
    val ctx = LocalContext.current
    val started = vm.inspectionDone || vm.marks.isNotEmpty() || vm.dtcReadDone
    val v = vm.verdict()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        HeaderBanner("Покупателю", "Как не купить проблемную машину: проверка шаг за шагом")

        if (started) {
            VerdictCard(v)
            AppCard {
                SectionTitle("Что это значит для вас")
                Text(
                    when (v.level) {
                        Level.GREEN -> "Серьёзных проблем не найдено. Это не гарантия: всё равно осмотрите машину вживую и проверьте документы."
                        Level.YELLOW -> "Есть замечания. Уточните их у продавца, при необходимости покажите машину мастеру и учтите в цене при торге."
                        Level.RED -> "Найдены серьёзные проблемы. Не покупайте, пока машину не проверят в сервисе."
                        Level.GRAY -> "Данных пока мало. Пройдите проверку ниже и повторите."
                    },
                )
                for (r in v.reasons.take(6)) Text("• $r", style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            AppCard {
                SectionTitle("Проверка ещё не проводилась")
                InfoText("Выполните шаги ниже: приложение соберёт данные и скажет простыми словами, стоит ли брать машину.")
            }
        }

        AppCard {
            SectionTitle("Как проверить машину")
            Text("1. До встречи. Попросите у продавца VIN и фото документов. VIN в документах должен совпадать с VIN на кузове (под лобовым стеклом или на стойке двери).")
            Text("2. Осмотр. Откройте вкладку «Проверка» и пройдите чек-лист: кузов, днище, салон, колёса. Фото сохраняются в отчёт.")
            Text("3. Диагностика. С разрешения продавца подключите адаптер: «Связь» → «Подключить», затем «Проверка» → «Запустить автопроверку».")
            Text("4. Что смотреть. У бензиновой или дизельной машины: коды ошибок, не стирали ли их недавно, готовность систем. У электромобиля: состояние батареи (SOH) и зарядка.")
            Text("5. Поездка. Проедьте хотя бы 15–20 минут: разгон, тормоза, поворот руля на малой скорости, посторонние шумы.")
            Text("6. Итог. Сохраните PDF-отчёт и покажите его мастеру или используйте при разговоре о цене.")
        }

        AppCard {
            SectionTitle("Тревожные признаки")
            Text("• Продавец не разрешает подключить диагностику или торопит.")
            Text("• Ошибки стирали недавно: приложение покажет, сколько километров назад.")
            Text("• Лампа Check Engine не загорается при включении зажигания.")
            Text("• Кузов разных оттенков, свежая краска, неровные зазоры.")
            Text("• Износ салона не соответствует пробегу.")
            Text("• VIN в документах и на кузове не совпадает.")
            Text("• У электромобиля: плохо заряжается от быстрой зарядки, следы нагрева на портах, удары по днищу.")
        }

        AppCard {
            SectionTitle("Вопросы продавцу")
            Text("• Сколько было владельцев и почему продаёте?")
            Text("• Где обслуживалась машина, есть ли чеки и сервисная книжка?")
            Text("• Попадала ли в аварию, красилась ли?")
            Text("• Менялись ли аккумулятор, батарея, генератор, ремни?")
            Text("• Откуда машина ввезена, есть ли таможенные документы?")
            Text("• Можно ли показать её мастеру или в сервисе?")
        }

        AppCard {
            SectionTitle("Отчёт")
            InfoText("Приложение собирает всё в PDF. Для вас — отчёт с итогом, для мастера — подробный отчёт с кодами и параметрами (вкладка «Диагностика» → «Скан»).")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton("Создать PDF", Icons.Rounded.Description, onClick = { vm.createReport() }, enabled = vm.profile != null)
                val f = vm.lastReport
                if (f != null) {
                    ActionButton(
                        "Поделиться", Icons.Rounded.Share,
                        onClick = { FileShare.file(ctx, f, "application/pdf", "Отчёт о проверке") },
                        filled = false,
                    )
                }
            }
            InfoText("Отчёт носит справочный характер и не заменяет осмотр и диагностику в сервисе.")
        }
    }
}
