package com.evdiag.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.sp
import com.evdiag.domain.InspectionChecklist
import com.evdiag.domain.Mark
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.evdiag.data.InspectionRecord
import com.evdiag.data.FileShare
import com.evdiag.domain.Level
import android.graphics.BitmapFactory
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
private fun MarkChip(label: String, selected: Boolean, color: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) color else MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(
            label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ChecklistRow(vm: DiagViewModel, id: String, title: String) {
    val cur = vm.marks[id] ?: Mark.NONE
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MarkChip("В порядке", cur == Mark.OK, levelColor(Level.GREEN)) { vm.setMark(id, if (cur == Mark.OK) Mark.NONE else Mark.OK) }
            MarkChip("Замечание", cur == Mark.NOTE, levelColor(Level.YELLOW)) { vm.setMark(id, if (cur == Mark.NOTE) Mark.NONE else Mark.NOTE) }
            MarkChip("Проблема", cur == Mark.BAD, levelColor(Level.RED)) { vm.setMark(id, if (cur == Mark.BAD) Mark.NONE else Mark.BAD) }
        }
    }
}

@Composable
private fun PhotoThumb(f: File, onRemove: () -> Unit) {
    val bmp = remember(f.absolutePath) {
        runCatching {
            val o = BitmapFactory.Options().apply { inSampleSize = 8 }
            BitmapFactory.decodeFile(f.absolutePath, o)?.asImageBitmap()
        }.getOrNull()
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (bmp != null) {
            Image(bmp, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(84.dp).clip(RoundedCornerShape(12.dp)))
        } else {
            Box(Modifier.size(84.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface))
        }
        TextButton(onClick = onRemove) { Text("Убрать", fontSize = 12.sp) }
    }
}

@Composable
fun InspectionScreen(vm: DiagViewModel) {
    val ctx = LocalContext.current
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) vm.addPhotos(uris)
    }
    val started = vm.inspectionDone || vm.marks.isNotEmpty() || (!vm.iceMode && vm.manualSoh.isNotBlank())
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        HeaderBanner(
            if (vm.iceMode) "Проверка автомобиля" else "Проверка электромобиля",
            "Автопроверка, осмотр, фото и PDF-отчёт для клиента",
        )
        AppCard {
            SectionTitle("Тип автомобиля")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MarkChip("Электромобиль", !vm.iceMode, levelColor(Level.GREEN)) { vm.iceMode = false }
                MarkChip("Обычная машина", vm.iceMode, levelColor(Level.GREEN)) { vm.iceMode = true }
            }
            InfoText(
                if (vm.iceMode) "Бензин, дизель, гибрид: итог по кодам ошибок, данным двигателя, осмотру. Выберите профиль «Любой автомобиль» на вкладке «Связь»."
                else "Электромобиль: добавляются данные батареи (SOH, ячейки), высоковольтная система и зарядка.",
            )
        }

        AppCard {
            SectionTitle("Данные проверки")
            OutlinedTextField(
                vm.clientName, { vm.clientName = it },
                label = { Text("Клиент") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    vm.mileage, { vm.mileage = it },
                    label = { Text("Пробег, км") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    vm.price, { vm.price = it },
                    label = { Text("Стоимость") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
            }
            ActionButton(
                "Запустить автопроверку", Icons.Rounded.CheckCircle,
                onClick = { vm.runInspection() },
                enabled = vm.connected && !vm.busy,
                modifier = Modifier.fillMaxWidth(),
            )
            if (vm.inspectionProgress.isNotEmpty()) InfoText(vm.inspectionProgress)
            if (!vm.connected) InfoText("Сначала подключитесь к адаптеру на вкладке «Связь» или запустите симулятор. Осмотр ниже можно заполнять и без адаптера.")
            ActionButton(
                "Новая проверка", Icons.Rounded.Refresh,
                onClick = { vm.newInspection() },
                filled = false,
            )
        }

        if (!vm.iceMode) AppCard {
            SectionTitle("Батарея по данным автомобиля")
            InfoText(
                "Если приложение ещё не умеет читать батарею этой модели, посмотрите состояние батареи (SOH, «здоровье») " +
                    "в меню или на экране автомобиля и впишите сюда: оно попадёт в итог и отчёт.",
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    vm.manualSoh, { vm.manualSoh = it },
                    label = { Text("SOH, %") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    vm.rangeKm, { vm.rangeKm = it },
                    label = { Text("Запас хода при 100%, км") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (started) {
            val v = vm.verdict()
            VerdictCard(v)
        }

        if (vm.inspectionDone) {
            if (vm.autoFindings.isNotEmpty()) {
                AppCard {
                    SectionTitle("Автоматические проверки")
                    for (r in vm.autoFindings) {
                        val mark = when (r.level) { 0 -> "✅"; 1 -> "⚠️"; 2 -> "❌"; else -> "ℹ️" }
                        Text("$mark ${r.title}", fontWeight = FontWeight.SemiBold)
                        Text(r.text, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (!vm.iceMode) AppCard {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    BatteryGauge(vm.numByRole("soc"))
                }
                TileGrid(vm.indicators())
                val avg = vm.modelAverage()
                if (avg != null) {
                    InfoText("Средний SOH по вашим проверкам этой модели: %.0f%% (проверок: %d)".format(Locale.US, avg.first, avg.second))
                }
            }
            val cells = vm.cellsList()
            if (cells.isNotEmpty()) {
                AppCard {
                    SectionTitle("Ячейки батареи")
                    CellBars(cells)
                }
                AppCard {
                    SectionTitle("3D-вид батареи")
                    Pack3D(cells)
                }
            }
            AppCard {
                SectionTitle("Ошибки")
                if (vm.dtcs.isEmpty()) {
                    Text("Ошибок не найдено.")
                } else {
                    for (d in vm.dtcs) Text("${d.code} — ${d.description}")
                }
            }
        }

        AppCard {
            SectionTitle("Осмотр автомобиля")
            InfoText(
                "То, что нельзя прочитать через адаптер. Нажмите на отметку у каждого пункта: " +
                    "«Замечание» и «Проблема» попадают в итог и в PDF. Проверено: " +
                    "${InspectionChecklist.checkedCount(vm.marks, vm.iceMode)} из ${InspectionChecklist.itemsFor(vm.iceMode).size}.",
            )
            for (sec in InspectionChecklist.sectionsFor(vm.iceMode)) {
                Text(sec, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                for (it in InspectionChecklist.itemsFor(vm.iceMode).filter { x -> x.section == sec }) {
                    ChecklistRow(vm, it.id, it.title)
                }
            }
        }

        AppCard {
            SectionTitle("Заметки")
            OutlinedTextField(
                vm.notes, { vm.notes = it },
                label = { Text("Что ещё заметили при осмотре") },
                maxLines = 6, modifier = Modifier.fillMaxWidth(),
            )
        }

        AppCard {
            SectionTitle("Фото")
            InfoText("До 8 фото: кузов, днище, порт зарядки, приборная панель. Они попадут в PDF.")
            if (vm.photos.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (f in vm.photos.toList()) PhotoThumb(f) { vm.removePhoto(f) }
                }
            }
            ActionButton(
                "Добавить фото", Icons.Rounded.Add,
                onClick = { photoPicker.launch("image/*") },
                enabled = vm.photos.size < 8,
                filled = false,
            )
        }

        if (started) {
            AppCard {
                SectionTitle("Отчёт")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton("Создать PDF", Icons.Rounded.Description, onClick = { vm.createReport() })
                    val f = vm.lastReport
                    if (f != null) {
                        ActionButton(
                            "Поделиться", Icons.Rounded.Share,
                            onClick = { FileShare.file(ctx, f, "application/pdf", "Отчёт о проверке") },
                            filled = false,
                        )
                    }
                }
                val f2 = vm.lastReport
                if (f2 != null) InfoText("Файл: ${f2.name}")
            }
        }

        if (!vm.iceMode) AppCard {
            SectionTitle("Сбор данных для профиля")
            InfoText(
                "Опрашивает автомобиль только на чтение и сохраняет лог. Отправьте файл разработчику: " +
                    "по нему создаётся профиль батареи для этой модели. В файл попадёт VIN автомобиля.",
            )
            if (vm.collecting) {
                LinearProgressIndicator(progress = { vm.collectProgress }, modifier = Modifier.fillMaxWidth())
                InfoText(vm.collectLabel)
                ActionButton("Остановить", Icons.Rounded.Stop, onClick = { vm.cancelCollect() }, filled = false)
            } else {
                ActionButton(
                    "Запустить сбор", Icons.Rounded.Search,
                    onClick = { vm.collectData() },
                    enabled = vm.connected && !vm.busy,
                )
            }
            val lf = vm.lastCollectFile
            if (lf != null && !vm.collecting) {
                ActionButton(
                    "Поделиться логом", Icons.Rounded.Share,
                    onClick = { FileShare.file(ctx, lf, "text/plain", "Лог EV Diag") },
                    filled = false,
                )
            }
        }
    }
}

@Composable
fun HistoryScreen(vm: DiagViewModel) {
    val ctx = LocalContext.current
    var toDelete by remember { mutableStateOf<InspectionRecord?>(null) }
    var picked by remember { mutableStateOf<List<String>>(emptyList()) }
    var cmp by remember { mutableStateOf<List<com.evdiag.domain.CheckResult>?>(null) }
    val fmt = remember { SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { HeaderBanner("История проверок", "Все отчёты и выручка в одном месте") }
        item {
            val total = vm.records.sumOf { it.price }
            val sohList = vm.records.mapNotNull { it.soh }
            TileGrid(
                listOf(
                    "Проверок" to vm.records.size.toString(),
                    "Выручка" to "%.0f".format(Locale.US, total),
                    "Средний SOH" to (if (sohList.isEmpty()) "—" else "%.0f%%".format(Locale.US, sohList.average())),
                    "Красных итогов" to vm.records.count { it.level == "RED" }.toString(),
                ),
            )
        }
        item {
            ActionButton(
                "Экспорт в CSV", Icons.Rounded.Share,
                onClick = { FileShare.file(ctx, vm.exportHistoryCsv(), "text/csv", "История проверок") },
                enabled = vm.records.isNotEmpty(), filled = false,
            )
        }
        if (vm.records.size >= 2) {
            item {
                ActionButton(
                    if (picked.size == 2) "Сравнить выбранные" else "Сравнение: отметьте 2 проверки (${picked.size}/2)",
                    Icons.Rounded.Search,
                    onClick = {
                        val a = vm.records.firstOrNull { it.id == picked[0] }
                        val b = vm.records.firstOrNull { it.id == picked[1] }
                        if (a != null && b != null) {
                            val (o, n) = if (a.ts <= b.ts) a to b else b to a
                            cmp = com.evdiag.domain.RecordCompare.compare(o, n)
                        }
                    },
                    enabled = picked.size == 2, filled = false,
                )
            }
        }
        if (vm.records.isEmpty()) {
            item { AppCard { Text("Пока нет проверок. Создайте отчёт на вкладке «Проверка»: он появится здесь.") } }
        }
        items(vm.records, key = { it.id }) { r ->
            val pdf = File(r.pdfPath).takeIf { it.exists() }
            RecordCard(
                r, fmt,
                picked = r.id in picked,
                onPick = { picked = if (r.id in picked) picked - r.id else (picked + r.id).takeLast(2) },
                onShare = if (pdf != null) ({ FileShare.file(ctx, pdf, "application/pdf", "Отчёт о проверке") }) else null,
                onDelete = { toDelete = r },
            )
        }
    }

    val c = cmp
    if (c != null) {
        AlertDialog(
            onDismissRequest = { cmp = null },
            title = { Text("Что изменилось") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    c.forEach { r ->
                        val mark = when (r.level) { 0 -> "✅"; 1 -> "⚠️"; 2 -> "❌"; else -> "ℹ️" }
                        Text("$mark ${r.title}", fontWeight = FontWeight.SemiBold)
                        Text(r.text)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { cmp = null }) { Text("Закрыть") } },
        )
    }

    val del = toDelete
    if (del != null) {
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Удалить запись?") },
            text = { Text("Запись исчезнет из истории. PDF-файл на телефоне останется.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteRecord(del)
                    toDelete = null
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun RecordCard(r: InspectionRecord, fmt: SimpleDateFormat, picked: Boolean, onPick: () -> Unit, onShare: (() -> Unit)?, onDelete: () -> Unit) {
    val level = runCatching { Level.valueOf(r.level) }.getOrDefault(Level.GRAY)
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(14.dp).clip(CircleShape).background(levelColor(level)))
            androidx.compose.material3.Checkbox(checked = picked, onCheckedChange = { onPick() })
            Column(Modifier.weight(1f)) {
                Text(r.profile, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                InfoText(listOf(r.client.ifBlank { "Клиент не указан" }, fmt.format(Date(r.ts))).joinToString(" · "))
                InfoText(
                    listOfNotNull(
                        r.vin.takeIf { it.isNotBlank() },
                        r.soh?.let { "SOH %.0f%%".format(Locale.US, it) },
                        r.spreadMv?.let { "разброс %.0f мВ".format(Locale.US, it) },
                        if (r.price > 0.0) "%.0f".format(Locale.US, r.price) else null,
                    ).joinToString(" · "),
                )
            }
            if (onShare != null) {
                IconButton(onClick = onShare) { Icon(Icons.Rounded.Share, contentDescription = "Поделиться") }
            }
            IconButton(onClick = onDelete) { Icon(Icons.Rounded.Delete, contentDescription = "Удалить") }
        }
    }
}
