package com.evdiag.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.evdiag.data.FileShare
import java.util.Locale

private fun fmtPct(v: Double?): String = if (v == null) "—" else "%.0f%%".format(Locale.US, v)

private fun fmtDuration(sec: Long): String = "%d:%02d".format(Locale.US, sec / 60, sec % 60)

@Composable
fun DiagnosticsScreen(vm: DiagViewModel) {
    var sub by remember { mutableIntStateOf(0) }
    val titles = listOf("Ошибки", "Батарея", "Live", "Запись", "Скан", "Проверки")
    Column(Modifier.fillMaxSize()) {
        ScrollableTabRow(selectedTabIndex = sub, containerColor = Color.Transparent, edgePadding = 8.dp) {
            titles.forEachIndexed { i, t ->
                Tab(selected = sub == i, onClick = { sub = i }, text = { Text(t, maxLines = 1, softWrap = false, fontSize = 13.sp) })
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (sub) {
                0 -> DtcTab(vm)
                1 -> BatteryTab(vm)
                2 -> LiveTab(vm)
                3 -> SessionTab(vm)
                4 -> ScanTab(vm)
                else -> ChecksTab(vm)
            }
        }
    }
}

@Composable
private fun DtcTab(vm: DiagViewModel) {
    var confirm by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton("Прочитать", Icons.Rounded.Search, onClick = { vm.readDtc() }, enabled = vm.connected && !vm.busy)
            ActionButton("Сбросить", Icons.Rounded.Delete, onClick = { confirm = true }, enabled = vm.connected && !vm.busy, filled = false)
        }
        if (vm.dtcReadDone && vm.dtcs.isEmpty()) AppCard { Text("Ошибок не найдено.") }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(vm.dtcs) { d ->
                AppCard {
                    Text(d.code, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(d.description)
                    com.evdiag.obd.Dtc.hint(d.code)?.let { InfoText("Что проверить: $it") }
                    InfoText(listOfNotNull(d.source, d.status).joinToString(" · "))
                }
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Сбросить ошибки?") },
            text = {
                Text(
                    "Коды будут стёрты в автомобиле, сбросится и готовность систем. Если причина не устранена, " +
                        "ошибки вернутся. Не сбрасывайте ошибки перед продажей: это скрывает проблему от покупателя. " +
                        "Копия кодов перед сбросом сохраняется на телефоне.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    vm.clearDtc()
                }) { Text("Сбросить") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun ScanTab(vm: DiagViewModel) {
    val ctx = LocalContext.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ActionButton("Полное сканирование", Icons.Rounded.Search, onClick = { vm.runFullScan() }, enabled = vm.connected && !vm.busy)
        InfoText("Читает все стандартные параметры, которые отдаёт машина, готовность систем и стоп-кадр ошибки. Ничего не меняет и не стирает.")
        if (vm.busy && vm.scanProgress.isNotEmpty()) InfoText(vm.scanProgress)
        if (vm.scanInfo.isNotEmpty()) {
            AppCard {
                SectionTitle("Состояние")
                for (l in vm.scanInfo) Text(l, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (vm.freezeRows.isNotEmpty()) {
            AppCard {
                SectionTitle("Стоп-кадр ошибки")
                for (r in vm.freezeRows) ScanLine(r)
            }
        }
        ActionButton(
            "Отчёт для мастера (PDF)", Icons.Rounded.Description,
            onClick = { vm.createMasterReport() },
            enabled = vm.profile != null,
        )
        InfoText("Коды ошибок с подсказками, стоп-кадр, состояние систем и все параметры: то, что нужно мастеру. Сначала сделайте «Полное сканирование».")
        val mr = vm.lastMasterReport
        if (mr != null) {
            ActionButton(
                "Поделиться отчётом", Icons.Rounded.Share,
                onClick = { FileShare.file(ctx, mr, "application/pdf", "Отчёт для мастера") },
                filled = false,
            )
        }
        if (vm.scanRows.isNotEmpty()) {
            AppCard {
                SectionTitle("Параметры (${vm.scanRows.size})")
                for (r in vm.scanRows) ScanLine(r)
            }
            ActionButton(
                "Отправить результат", Icons.Rounded.Share,
                onClick = { FileShare.file(ctx, vm.saveScanReport(), "text/plain", "Сканирование EV Diag") },
                filled = false,
            )
        }
    }
}

@Composable
private fun ScanLine(r: ScanRow) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(r.name, style = MaterialTheme.typography.bodyMedium)
            InfoText("PID " + "%02X".format(r.pid) + " · " + r.ecu)
        }
        Text(r.value, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun BatteryTab(vm: DiagViewModel) {
    val p = vm.profile
    val battery = p?.fields.orEmpty().filter { it.group == "battery" }
    val hasCells = p?.fields.orEmpty().any { it.group == "cells" }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ActionButton("Обновить", Icons.Rounded.Refresh, onClick = { vm.readBattery() }, enabled = vm.connected && !vm.busy)
        if (battery.isEmpty() && !hasCells) {
            AppCard {
                Text("В этом профиле нет данных батареи.")
                InfoText("Откройте «Проверка» → «Сбор данных», сохраните лог и отправьте его разработчику: по нему создаётся профиль для этой модели.")
            }
        } else {
            AppCard {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    BatteryGauge(vm.numByRole("soc"))
                }
                TileGrid(vm.indicators())
            }
            val cells = vm.cellsList()
            if (cells.isNotEmpty()) {
                AppCard {
                    SectionTitle("Ячейки")
                    CellBars(cells)
                    InfoText(
                        "ячеек: ${cells.size} · мин %.3f В · макс %.3f В".format(Locale.US, cells.min(), cells.max()),
                    )
                }
                AppCard {
                    SectionTitle("3D-вид батареи")
                    Pack3D(cells)
                    InfoText("Тяните пальцем влево-вправо, чтобы повернуть. Высота и цвет столбика показывают напряжение ячейки.")
                }
            }
        }
    }
}

@Composable
private fun LiveTab(vm: DiagViewModel) {
    val fields = vm.profile?.fields.orEmpty().filter { it.group == "live" && it.request !in vm.deadRequests }
    val hidden = vm.deadRequests.size
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (vm.live) {
            ActionButton("Остановить", Icons.Rounded.Stop, onClick = { vm.stopLive() })
        } else {
            ActionButton("Запустить", Icons.Rounded.PlayArrow, onClick = { vm.startLive() }, enabled = vm.connected)
        }
        if (hidden > 0) InfoText("Скрыто параметров, которые эта машина не отдаёт: $hidden.")
        val ctx = LocalContext.current
        val settings = remember { com.evdiag.data.AppSettings(ctx) }
        var pinned by remember { mutableStateOf(settings.pinned.split(',').filter { it.isNotBlank() }) }
        fun togglePin(id: String) {
            pinned = if (id in pinned) pinned - id else (pinned + id).takeLast(6)
            settings.pinned = pinned.joinToString(",")
        }
        val pinnedFields = pinned.mapNotNull { id -> fields.firstOrNull { it.id == id } }
        if (pinnedFields.isNotEmpty()) {
            AppCard {
                SectionTitle("Моя панель")
                TileGrid(pinnedFields.map { it.name to (vm.values[it.id] ?: "—") })
            }
        }
        val alerts = fields.mapNotNull { f -> vm.values[f.id]?.let { v -> com.evdiag.domain.LiveAlerts.check(f.name, v)?.let { f.name to it } } }
        if (alerts.isNotEmpty()) {
            AppCard {
                SectionTitle("Внимание")
                for ((n, a) in alerts) Text("⚠️ $n: $a")
            }
        }
        if (fields.isNotEmpty() && pinnedFields.isEmpty()) InfoText("Нажмите на название параметра, чтобы закрепить его на панели (до 6).")
        for (f in fields) {
            AppCard {
                val mark = if (f.id in pinned) "★ " else "☆ "
                androidx.compose.material3.TextButton(onClick = { togglePin(f.id) }) {
                    Text(mark + f.name, style = MaterialTheme.typography.labelLarge)
                }
                Text(vm.values[f.id] ?: "—", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                LineChart(vm.series[f.id].orEmpty())
            }
        }
    }
}

@Composable
private fun SessionTab(vm: DiagViewModel) {
    val ctx = LocalContext.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppCard {
            SectionTitle("Запись сессии")
            InfoText(
                "Во время зарядки или поездки приложение раз в секунду записывает данные. У электромобилей — SOC, напряжение и ток. " +
                    "По набранной энергии и изменению SOC оценивается ёмкость батареи (приблизительно). " +
                    "Для обычных машин (без батареи) записываются все live-параметры: скорость, обороты, температура, напряжение и т. д. — их можно выгрузить в CSV.",
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (vm.sessionActive) {
                    ActionButton("Остановить", Icons.Rounded.Stop, onClick = { vm.stopSession() })
                } else {
                    ActionButton("Начать запись", Icons.Rounded.PlayArrow, onClick = { vm.startSession() }, enabled = vm.connected)
                }
                ActionButton(
                    "CSV", Icons.Rounded.Share,
                    onClick = {
                        val f = vm.exportSessionCsv()
                        if (f != null) {
                            FileShare.file(ctx, f, "text/csv", "Запись сессии")
                        } else {
                            vm.toast = "Нет данных для экспорта"
                        }
                    },
                    filled = false,
                )
            }
        }
        val s = vm.sessionInfo
        if (s != null && s.socStart == null) {
            AppCard { Text("Идёт запись: ${fmtDuration(s.seconds)}", fontWeight = FontWeight.SemiBold) }
        } else if (s != null) {
            AppCard {
                val est = s.estimate
                TileGrid(
                    listOf(
                        "Время" to fmtDuration(s.seconds),
                        "SOC" to "${fmtPct(s.socStart)} → ${fmtPct(s.socNow)}",
                        (if (s.energyKwh >= 0.0) "Заряжено" else "Израсходовано") to
                            "%.2f кВт·ч".format(Locale.US, kotlin.math.abs(s.energyKwh)),
                        "Ёмкость (оценка)" to (if (est != null) "%.1f кВт·ч".format(Locale.US, est.kwh) else "нужно ≥5% по SOC"),
                    ),
                )
                val soh = est?.sohPercent
                if (soh != null) Text("Оценка SOH по ёмкости: %.0f%%".format(Locale.US, soh), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}


@Composable
private fun ChecksTab(vm: DiagViewModel) {
    var mode by remember { mutableIntStateOf(0) }
    val names = listOf("Генератор", "Коррекции", "Прогрев", "Самопроверки ЭБУ", "Блоки", "Разгон", "Адаптер")
    val ok = vm.connected && !vm.busy
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScrollableTabRow(selectedTabIndex = mode, containerColor = Color.Transparent, edgePadding = 0.dp) {
            names.forEachIndexed { i, t ->
                Tab(
                    selected = mode == i,
                    onClick = { mode = i; vm.resetChecks() },
                    text = { Text(t, maxLines = 1, softWrap = false, fontSize = 13.sp) },
                )
            }
        }
        AppCard {
            when (mode) {
                0 -> {
                    SectionTitle("Тест генератора и аккумулятора")
                    InfoText("Делайте шаги по порядку. Каждый замер занимает около 3 секунд. Для последнего шага включите свет, печку и обогрев на максимум.")
                    ActionButton("1. Двигатель выключен", Icons.Rounded.PlayArrow, onClick = { vm.measureAlternator("off") }, enabled = ok, filled = false)
                    ActionButton("2. Холостые", Icons.Rounded.PlayArrow, onClick = { vm.measureAlternator("idle") }, enabled = ok, filled = false)
                    ActionButton("3. Держите 2500 об/мин", Icons.Rounded.PlayArrow, onClick = { vm.measureAlternator("rev") }, enabled = ok, filled = false)
                    ActionButton("4. Холостые с нагрузкой", Icons.Rounded.PlayArrow, onClick = { vm.measureAlternator("load") }, enabled = ok, filled = false)
                }
                1 -> {
                    SectionTitle("Топливные коррекции")
                    InfoText("Прогрейте двигатель до рабочей температуры. Замерьте на холостых, затем на 2500 об/мин: по разнице видно подсос воздуха и проблемы с топливом.")
                    ActionButton("1. Холостые", Icons.Rounded.PlayArrow, onClick = { vm.measureTrims("idle") }, enabled = ok, filled = false)
                    ActionButton("2. Держите 2500 об/мин", Icons.Rounded.PlayArrow, onClick = { vm.measureTrims("rev") }, enabled = ok, filled = false)
                }
                2 -> {
                    SectionTitle("Тест прогрева")
                    InfoText("Запускайте на холодном двигателе. Приложение следит за температурой и засекает, за сколько он дойдёт до 75 °C (до 12 минут).")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionButton("Начать", Icons.Rounded.PlayArrow, onClick = { vm.runWarmup() }, enabled = ok)
                        ActionButton("Остановить", Icons.Rounded.Stop, onClick = { vm.stopWarmup() }, enabled = vm.connected, filled = false)
                    }
                }
                4 -> {
                    SectionTitle("Поиск блоков управления")
                    InfoText("Экспериментально. Приложение опрашивает адреса блоков (ABS, подушки, кузов и др.) безопасным запросом и пробует прочитать их ошибки. Только чтение. Может занять 2–3 минуты, результат зависит от марки и года машины.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionButton("Искать блоки", Icons.Rounded.Search, onClick = { vm.runModuleScan() }, enabled = ok)
                        ActionButton("Остановить", Icons.Rounded.Stop, onClick = { vm.stopModuleScan() }, enabled = vm.connected, filled = false)
                    }
                    for (l in vm.moduleLines) Text(l, style = MaterialTheme.typography.bodyMedium)
                }
                5 -> {
                    SectionTitle("Замер разгона 0–100 км/ч")
                    InfoText("Остановитесь полностью, нажмите «Начать», дождитесь сообщения «Готово» и разгоняйтесь. Приложение засечёт время до 60 и 100 км/ч. Проводите замер только на пустой закрытой дороге и соблюдайте правила. Телефон и адаптер держите так, чтобы они не мешали водителю.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionButton("Начать", Icons.Rounded.PlayArrow, onClick = { vm.runAccelTest() }, enabled = ok)
                        ActionButton("Остановить", Icons.Rounded.Stop, onClick = { vm.stopAccel() }, enabled = vm.connected, filled = false)
                    }
                }
                6 -> {
                    SectionTitle("Проверка адаптера")
                    InfoText("Определяет версию адаптера, напряжение на разъёме и стабильность связи (10 быстрых запросов). Полезно, если приложение подключается с перебоями или адаптер дешёвый.")
                    ActionButton("Проверить", Icons.Rounded.Search, onClick = { vm.runAdapterTest() }, enabled = ok)
                }
                else -> {
                    SectionTitle("Самопроверки ЭБУ (режим 06)")
                    InfoText("Блок управления сам тестирует катализатор, лямбда-датчики и пропуски зажигания. Приложение показывает, какие тесты не пройдены. Не все машины отдают эти данные.")
                    ActionButton("Прочитать", Icons.Rounded.Search, onClick = { vm.runMode06() }, enabled = ok)
                }
            }
            if (vm.checkProgress.isNotEmpty()) Text(vm.checkProgress)
        }
        if (vm.checkResults.isNotEmpty()) {
            AppCard {
                vm.checkResults.forEach { r ->
                    val mark = when (r.level) { 0 -> "✅"; 1 -> "⚠️"; 2 -> "❌"; else -> "ℹ️" }
                    Text("$mark ${r.title}", fontWeight = FontWeight.SemiBold)
                    Text(r.text)
                }
            }
        }
    }
}
