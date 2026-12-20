package com.evdiag.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.evdiag.data.AppSettings
import com.evdiag.data.AppUpdater
import com.evdiag.data.HistoryStore
import com.evdiag.data.InspectionRecord
import com.evdiag.domain.AccelTimer
import com.evdiag.domain.AdapterCheck
import com.evdiag.domain.AlternatorCheck
import com.evdiag.domain.Capacity
import com.evdiag.domain.CheckResult
import com.evdiag.domain.FuelTrimCheck
import com.evdiag.domain.InspectionChecklist
import com.evdiag.domain.Mark
import com.evdiag.domain.Mode06
import com.evdiag.domain.VinDecoder
import com.evdiag.domain.WarmupCheck
import com.evdiag.domain.Verdict
import com.evdiag.domain.VerdictMerge
import com.evdiag.domain.VerdictResult
import com.evdiag.obd.Collector
import com.evdiag.obd.Dtc
import com.evdiag.obd.Elm327
import com.evdiag.obd.Reply
import com.evdiag.profile.CommandGuard
import com.evdiag.profile.FieldDef
import com.evdiag.profile.ProfileRepository
import com.evdiag.profile.ProfileUpdater
import com.evdiag.profile.VehicleProfile
import com.evdiag.report.ReportData
import com.evdiag.report.ReportGenerator
import com.evdiag.transport.Transport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class DtcItem(val code: String, val description: String, val source: String, val status: String?)

class ScanRow(val pid: Int, val name: String, val value: String, val ecu: String)

data class SessionInfo(
    val seconds: Long,
    val socStart: Double?,
    val socNow: Double?,
    val energyKwh: Double,
    val estimate: Capacity.Estimate?,
)

private class Sample(val t: Double, val soc: Double?, val v: Double?, val i: Double?, val temp: Double?)

class DiagViewModel(private val app: Application) : AndroidViewModel(app) {
    private val settings = AppSettings(app)
    private val historyStore = HistoryStore(app)
    private val ioLock = Mutex()

    // ---------- Профили ----------
    var profiles by mutableStateOf(ProfileRepository.loadAll(app))
        private set
    var profile by mutableStateOf(profiles.firstOrNull { it.id == "obd2_standard" } ?: profiles.firstOrNull())
        private set
    var updating by mutableStateOf(false)
    var appUpdateStatus by mutableStateOf("")
    var appUpdateBusy by mutableStateOf(false)
    var appUpdateReady by mutableStateOf(false)
    private var appUpdateFile: File? = null
        private set

    // ---------- Состояние подключения ----------
    var status by mutableStateOf("Не подключено")
    var connected by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var vin by mutableStateOf<String?>(null)
    var vinHint by mutableStateOf<VehicleProfile?>(null)
    var toast by mutableStateOf<String?>(null)

    // ---------- Данные ----------
    val dtcs = mutableStateListOf<DtcItem>()
    var dtcReadDone by mutableStateOf(false)
    val values = mutableStateMapOf<String, String>()
    val nums = mutableStateMapOf<String, Double>()
    val cells = mutableStateMapOf<String, List<Double>>()
    val series = mutableStateMapOf<String, List<Float>>()
    val logLines = mutableStateListOf<String>()
    var isDemo by mutableStateOf(false)
    val adapterReport = mutableStateListOf<String>()
    val scanRows = mutableStateListOf<ScanRow>()
    val freezeRows = mutableStateListOf<ScanRow>()
    val scanInfo = mutableStateListOf<String>()
    var scanProgress by mutableStateOf("")
    private val noDataCount = mutableMapOf<String, Int>()
    val deadRequests = mutableStateListOf<String>()
    var live by mutableStateOf(false)

    // ---------- Проверка и отчёт ----------
    var clientName by mutableStateOf("")
    var mileage by mutableStateOf("")
    var price by mutableStateOf(settings.defaultPrice)
    var inspectionDone by mutableStateOf(false)
    var lastReport by mutableStateOf<File?>(null)
    val records = mutableStateListOf<InspectionRecord>().also { it.addAll(historyStore.load()) }

    // ---------- Мастер сбора данных ----------
    var collecting by mutableStateOf(false)
    var collectProgress by mutableStateOf(0f)
    var collectLabel by mutableStateOf("")
    var lastCollectFile by mutableStateOf<File?>(null)

    // ---------- Запись сессии ----------
    var sessionActive by mutableStateOf(false)
    var sessionInfo by mutableStateOf<SessionInfo?>(null)
    var iceMode by mutableStateOf(false)
    var protocolText by mutableStateOf("")
    val moduleLines = mutableStateListOf<String>()
    private var moduleStop = false
    var lastMasterReport by mutableStateOf<File?>(null)
    val autoFindings = mutableStateListOf<CheckResult>()
    var inspectionProgress by mutableStateOf("")
    val marks = mutableStateMapOf<String, Mark>()
    var manualSoh by mutableStateOf("")
    var rangeKm by mutableStateOf("")
    var notes by mutableStateOf("")
    val photos = mutableStateListOf<File>()
    val checkResults = mutableStateListOf<CheckResult>()
    var checkProgress by mutableStateOf("")
    private val altVals = mutableMapOf<String, Double>()
    private val trimVals = mutableMapOf<String, Pair<Double?, Double?>>()
    private var warmupStop = false
    private var accelStop = false
    private val samples = mutableListOf<Sample>()
    private var genericCols: List<FieldDef> = emptyList()
    private val genericRows = mutableListOf<Pair<Double, List<Double?>>>()

    // ---------- Настройки мастера ----------
    var inspectorName by mutableStateOf(settings.inspector)
    var company by mutableStateOf(settings.company)
    var phone by mutableStateOf(settings.phone)
    var updateUrl by mutableStateOf(settings.updateUrl)
    var logoFile by mutableStateOf<File?>(File(app.filesDir, "logo.png").takeIf { it.exists() })

    private var elm: Elm327? = null
    private var liveJob: Job? = null
    private var sessionJob: Job? = null
    private var collectJob: Job? = null

    private fun addLog(s: String) {
        logLines += s
        if (logLines.size > 2000) logLines.removeRange(0, 500)
    }

    private fun stamp(): String = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

    // ---------- Профили: выбор, обновление, импорт ----------

    fun selectProfile(p: VehicleProfile) {
        stopLive()
        stopSession()
        profile = p
        iceMode = p.id == "obd2_standard"
        clearData()
    }

    private fun clearData() {
        values.clear()
        nums.clear()
        cells.clear()
        series.clear()
        dtcs.clear()
        dtcReadDone = false
        inspectionDone = false
        lastReport = null
        sessionInfo = null
    }

    private fun reloadProfiles() {
        val id = profile?.id
        profiles = ProfileRepository.loadAll(app)
        profile = profiles.firstOrNull { it.id == id } ?: profiles.firstOrNull()
    }

    fun checkAppUpdate() {
        if (appUpdateBusy) return
        appUpdateBusy = true
        appUpdateReady = false
        appUpdateStatus = "Проверяю наличие новой версии…"
        viewModelScope.launch {
            try {
                val info = AppUpdater.fetchLatest()
                val cur = AppUpdater.currentVersionCode(app)
                if (info.versionCode <= cur) {
                    appUpdateStatus = "У вас последняя версия (${AppUpdater.currentVersionName(app)})."
                } else {
                    appUpdateStatus = "Доступна версия ${info.versionName}. Скачиваю…"
                    val f = AppUpdater.download(app) { p ->
                        appUpdateStatus = if (p >= 0f) "Скачиваю версию ${info.versionName}: ${(p * 100).toInt()}%"
                        else "Скачиваю версию ${info.versionName}…"
                    }
                    appUpdateFile = f
                    appUpdateReady = true
                    appUpdateStatus = "Версия ${info.versionName} скачана. Нажмите «Установить»."
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                appUpdateStatus = "Не удалось проверить обновление: ${ex.message}"
            } finally {
                appUpdateBusy = false
            }
        }
    }

    fun installAppUpdate() {
        val f = appUpdateFile ?: return
        val ok = runCatching { AppUpdater.install(app, f) }.getOrElse {
            appUpdateStatus = "Не удалось открыть установку: ${it.message}"
            return
        }
        if (!ok) appUpdateStatus = "Разрешите установку из этого приложения в настройках телефона и нажмите «Установить» ещё раз."
    }

    fun updateProfiles() {
        if (updating) return
        viewModelScope.launch {
            updating = true
            try {
                settings.updateUrl = updateUrl
                val n = ProfileUpdater.update(app, updateUrl)
                reloadProfiles()
                toast = "Профилей загружено: $n"
            } catch (ex: Exception) {
                toast = "Не удалось обновить: ${ex.message}"
            } finally {
                updating = false
            }
        }
    }

    fun importProfile(uri: Uri) {
        viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    app.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("не удалось прочитать файл")
                }
                val name = ProfileRepository.importJson(app, text)
                reloadProfiles()
                toast = "Профиль добавлен: $name"
            } catch (ex: Exception) {
                toast = "Не удалось добавить профиль: ${ex.message}"
            }
        }
    }

    // ---------- Подключение ----------

    fun connect(transport: Transport) {
        if (busy) return
        viewModelScope.launch {
            busy = true
            status = "Подключение…"
            try {
                val e = Elm327(transport)
                isDemo = transport is com.evdiag.transport.SimulatorTransport
                e.log = ::addLog
                e.init(profile?.protocol ?: "6")
                elm = e
                connected = true
                status = "Подключено"
                readVin()
                refreshProtocol()
            } catch (ex: Exception) {
                connected = false
                status = "Ошибка: ${ex.message}"
                runCatching { transport.close() }
            } finally {
                busy = false
            }
        }
    }

    fun disconnect() {
        stopLive()
        stopSession()
        collectJob?.cancel()
        elm?.close()
        elm = null
        connected = false
        status = "Не подключено"
    }

    private suspend fun refreshProtocol() {
        val e = elm ?: return
        ioLock.withLock {
            protocolText = runCatching { e.raw("ATDP", 2000) }.getOrDefault("").replace("\n", " ").trim()
        }
    }

    private suspend fun readVin() {
        val e = elm ?: return
        ioLock.withLock {
            e.selectEcu("7DF", null)
            val r = e.query("0902").filterIsInstance<Reply.Data>().firstOrNull() ?: return
            val chars = r.bytes.drop(3).filter { it in 0x30..0x5A }
            if (chars.size >= 17) {
                val v = chars.takeLast(17).map { it.toChar() }.joinToString("")
                vin = v
                vinHint = profiles.firstOrNull { p -> p.vinPrefixes.any { v.startsWith(it) } }
            }
        }
    }

    // ---------- Ошибки ----------

    private suspend fun readDtcInternal() {
        val e = elm ?: return
        ioLock.withLock {
            val found = mutableListOf<DtcItem>()
            e.selectEcu("7DF", null)
            val modes = listOf("03" to "Сохранённые", "07" to "Ожидающие", "0A" to "Постоянные")
            for ((mode, label) in modes) {
                for (r in e.query(mode)) {
                    if (r is Reply.Data) {
                        Dtc.fromObdMode(r.bytes).forEach {
                            found += DtcItem(it, Dtc.describe(it), "OBD-II · $label · ${r.ecu}", null)
                        }
                    }
                }
            }
            // Расширенный опрос ЭБУ из профиля (UDS 19 02)
            for (ecu in profile?.ecus.orEmpty().filter { it.udsDtc }) {
                e.selectEcu(ecu.tx, ecu.rx)
                for (r in e.query("1902FF")) {
                    if (r is Reply.Data) {
                        Dtc.fromUds(r.bytes).forEach {
                            found += DtcItem(
                                "${it.code}-%02X".format(it.ftb), Dtc.describe(it.code),
                                "UDS · ${ecu.name}", "статус 0x%02X".format(it.status),
                            )
                        }
                    }
                }
            }
            // один и тот же код из разных режимов/блоков показываем одной строкой
            val merged = linkedMapOf<String, DtcItem>()
            for (it in found) {
                val base = it.code.substringBefore('-')
                val ex = merged[base]
                if (ex == null) {
                    merged[base] = it.copy(code = base, status = listOfNotNull(it.status).joinToString().ifBlank { null })
                } else {
                    val src = if (it.source in ex.source) ex.source else ex.source + " + " + it.source
                    val st = listOfNotNull(ex.status, it.status).distinct().joinToString(", ").ifBlank { null }
                    merged[base] = ex.copy(source = src, status = st)
                }
            }
            dtcs.clear()
            dtcs.addAll(merged.values)
            dtcReadDone = true
        }
    }

    fun readDtc() = runExclusive { readDtcInternal() }

    fun clearDtc() = runExclusive {
        val e = elm ?: return@runExclusive
        ioLock.withLock {
            // перед сбросом сохраняем копию кодов: после сброса их уже не прочитать
            val backedUp = if (dtcs.isNotEmpty()) runCatching { saveDtcBackup() }.isSuccess else false
            e.selectEcu("7DF", null)
            e.query("04", retries = 0)
            // проверяем результат: перечитываем коды, потому что блок может отказаться стирать (например, при работающем двигателе)
            val left = runCatching { e.query("03", retries = 0) }.getOrNull()
                ?.filterIsInstance<Reply.Data>().orEmpty()
                .flatMap { Dtc.fromObdMode(it.bytes) }.distinct()
            dtcs.clear()
            dtcReadDone = false
            toast = when {
                left.isNotEmpty() ->
                    "Не все ошибки стёрлись (осталось: " + left.joinToString(", ") +
                        "). Заглушите двигатель, оставьте зажигание включённым и повторите."
                backedUp -> "Ошибки сброшены. Копия кодов сохранена на телефоне."
                else -> "Ошибки сброшены."
            }
        }
    }

    private fun saveDtcBackup(): File {
        val dir = app.getExternalFilesDir("logs") ?: app.filesDir
        dir.mkdirs()
        val f = File(dir, "evdiag-dtc-before-clear-${stamp()}.txt")
        val lines = mutableListOf("EV Diag: коды ошибок перед сбросом", "Дата: ${stamp()}", "VIN: ${vin ?: "-"}", "")
        for (d in dtcs) lines += d.code + " — " + d.description + " (" + d.source + ")"
        f.writeText(lines.joinToString("\n"))
        return f
    }

    // ---------- Значения ----------

    fun numByRole(role: String): Double? {
        val p = profile ?: return null
        val f = p.fields.firstOrNull { it.role == role && nums.containsKey(it.id) } ?: return null
        return nums[f.id]
    }

    fun cellsList(): List<Double> {
        val p = profile ?: return emptyList()
        for (f in p.fields) {
            if (f.role == "cells" || f.group == "cells") {
                val c = cells[f.id]
                if (c != null) return c
            }
        }
        return emptyList()
    }

    fun spreadMv(): Double? {
        val c = cellsList()
        return if (c.size >= 2) (c.max() - c.min()) * 1000.0 else null
    }

    /** SOH, введённый вручную по данным приборной панели или меню автомобиля. */
    fun manualSohValue(): Double? = manualSoh.replace(',', '.').trim().toDoubleOrNull()?.takeIf { it in 1.0..100.0 }

    fun verdict(): VerdictResult {
        val codes = dtcs.map { it.code }
        val base = if (iceMode) Verdict.evaluateIce(codes, dtcReadDone)
        else Verdict.evaluate(numByRole("soh") ?: manualSohValue(), spreadMv(), codes, dtcReadDone)
        return VerdictMerge.merge(base, autoFindings.toList() + InspectionChecklist.evaluate(marks, iceMode))
    }

    /** Показатели для карточек и отчёта: поля батареи + разброс ячеек. */
    fun indicators(): List<Pair<String, String>> {
        if (iceMode) return emptyList()
        val p = profile ?: return emptyList()
        val list = mutableListOf<Pair<String, String>>()
        for (f in p.fields) {
            if (f.group == "battery") list += f.name to (values[f.id] ?: "—")
        }
        val s = spreadMv()
        if (s != null) list += "Разброс ячеек" to "%.0f мВ".format(Locale.US, s)
        val ms = manualSohValue()
        if (ms != null && numByRole("soh") == null) list += "SOH по данным автомобиля" to "%.0f%%".format(Locale.US, ms)
        if (rangeKm.isNotBlank()) list += "Запас хода при 100%" to rangeKm.trim() + " км"
        return list
    }

    // ---------- Опрос ----------

    fun readBattery() = runExclusive {
        val p = profile ?: return@runExclusive
        pollOnce(p.fields.filter { it.group == "battery" || it.group == "cells" })
    }

    fun startLive() {
        if (live || !connected) return
        live = true
        noDataCount.clear()
        deadRequests.clear()
        liveJob = viewModelScope.launch {
            val p = profile ?: return@launch
            val fields = p.fields.filter { it.group == "live" }
            var fails = 0
            while (isActive && live) {
                try {
                    pollOnce(fields)
                    fails = 0
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    fails++
                    if (fails >= 3) {
                        status = "Ошибка: ${ex.message}"
                        live = false
                    }
                }
                delay(250)
            }
        }
    }

    fun stopLive() {
        live = false
        liveJob?.cancel()
        liveJob = null
    }

    private suspend fun pollOnce(fields: List<FieldDef>) {
        val e = elm ?: return
        val p = profile ?: return
        ioLock.withLock {
            for ((reqId, group) in fields.groupBy { it.request }) {
                if ((noDataCount[reqId] ?: 0) >= 2) continue // машина не поддерживает этот параметр
                val req = p.requests.firstOrNull { it.id == reqId } ?: continue
                val ecu = p.ecus.firstOrNull { it.id == req.ecu } ?: continue
                e.selectEcu(ecu.tx, ecu.rx)
                req.pre.forEach { e.raw(it) }
                val reply = e.query(req.cmd).filterIsInstance<Reply.Data>().firstOrNull()
                if (reply == null) {
                    val n = (noDataCount[reqId] ?: 0) + 1
                    noDataCount[reqId] = n
                    if (n >= 2 && reqId !in deadRequests) deadRequests.add(reqId)
                    continue
                }
                for (f in group) {
                    if (f.repeat > 1) {
                        val list = (0 until f.repeat).mapNotNull { f.formula.eval(reply.bytes, it) }
                        if (list.isNotEmpty()) cells[f.id] = list
                    } else {
                        val v = f.formula.eval(reply.bytes) ?: continue
                        nums[f.id] = v
                        values[f.id] = "%.${f.decimals}f %s".format(Locale.US, v, f.unit).trim()
                        series[f.id] = ((series[f.id] ?: emptyList()) + v.toFloat()).takeLast(120)
                    }
                }
            }
        }
    }

    // ---------- Проверка перед покупкой ----------

    fun runInspection() = runExclusive {
        val p = profile ?: return@runExclusive
        autoFindings.clear()
        inspectionProgress = "Читаю VIN…"
        runCatching { readVin() }
        inspectionProgress = "Читаю коды ошибок…"
        readDtcInternal()
        inspectionProgress = "Читаю данные батареи…"
        pollOnce(p.fields.filter { it.group == "battery" || it.group == "cells" })
        inspectionProgress = "Проверяю бортсеть, готовность систем и самопроверки…"
        runCatching { autoChecks() }
        inspectionProgress = ""
        inspectionDone = true
        lastReport = null
    }

    /** Автоматические проверки по стандартным данным OBD-II; то, что машина не отдаёт, пропускается. */
    private suspend fun autoChecks() {
        val e = elm ?: return
        val res = mutableListOf<CheckResult>()
        val v = vin
        res += if (v != null) {
            val info = VinDecoder.decode(v)
            val extra = if (info.valid) " По номеру: ${info.summary()}." else ""
            val warn = if (info.note.isNotEmpty()) " ${info.note}" else ""
            CheckResult(if (warn.isNotEmpty()) 1 else 0, "VIN", "Прочитан из блока управления: $v.$extra$warn Сверьте с VIN на кузове и в документах.")
        }
        else CheckResult(3, "VIN", "Блок не отдал VIN по OBD: сверьте VIN на кузове с документами вручную.")
        ioLock.withLock {
            e.selectEcu("7DF", null)
            val states = runCatching { e.query("0101") }.getOrNull()
                ?.filterIsInstance<Reply.Data>().orEmpty()
                .mapNotNull { r -> com.evdiag.obd.Readiness.decode(r.bytes) }
            if (states.isNotEmpty()) {
                res += if (states.any { it.milOn }) CheckResult(1, "Check Engine", "Лампа неисправности горит.")
                else CheckResult(0, "Check Engine", "Лампа неисправности не горит.")
                val st = states.maxByOrNull { it.items.size }
                val notReady = st?.items.orEmpty().filter { !it.second }.map { it.first }
                if (notReady.isNotEmpty()) {
                    res += CheckResult(3, "Готовность систем", "Не завершены: " + notReady.joinToString(", ") + ". Так бывает после сброса ошибок или отключения аккумулятора.")
                }
            }
            val volts = avgPid(e, 0x42, 3)
            if (volts != null) {
                res += when {
                    volts >= 13.2 -> CheckResult(0, "Бортсеть 12 В", "%.1f В: зарядка 12-вольтовой цепи идёт.".format(Locale.US, volts))
                    volts >= 12.4 -> CheckResult(0, "Аккумулятор 12 В", "%.1f В: заряд в норме.".format(Locale.US, volts))
                    volts >= 12.0 -> CheckResult(1, "Аккумулятор 12 В", "%.1f В: слабоват, из-за него у электромобилей бывают сбои запуска.".format(Locale.US, volts))
                    else -> CheckResult(2, "Аккумулятор 12 В", "%.1f В: разряжен, электромобиль может не включиться.".format(Locale.US, volts))
                }
            }
            val km = readPidNum(e, 0x31)
            if (km != null) {
                res += if (km < 200) CheckResult(1, "Сброс ошибок", "Ошибки стирали недавно: ${km.toInt()} км назад. Это может скрывать неисправность.")
                else CheckResult(0, "Сброс ошибок", "С последнего сброса ошибок проехали ${km.toInt()} км.")
            }
            if (iceMode) {
                val lt = readPidNum(e, 0x07)
                if (lt != null) {
                    res += if (kotlin.math.abs(lt) > 10) CheckResult(1, "Топливные коррекции", "Долгосрочная коррекция %.1f%%: смесь сильно смещена, возможен подсос воздуха или проблема с топливом.".format(Locale.US, lt))
                    else CheckResult(0, "Топливные коррекции", "Долгосрочная коррекция %.1f%%: в норме.".format(Locale.US, lt))
                }
            }
            val mil = readPidNum(e, 0x21)
            if (mil != null && mil > 0) res += CheckResult(1, "Пробег с лампой", "С горящей лампой Check Engine проехали ${mil.toInt()} км.")
            val tests = readMode06Tests(e)
            if (tests.isNotEmpty()) {
                val bad = Mode06.failedKnown(tests)
                res += if (bad.isEmpty()) CheckResult(0, "Самопроверки ЭБУ", "Известные тесты пройдены (всего ${tests.size}).")
                else CheckResult(1, "Самопроверки ЭБУ", "Не пройдено: " + bad.map { Mode06.midName(it.mid) }.distinct().joinToString(", "))
            }
        }
        autoFindings.clear()
        autoFindings.addAll(res)
    }

    fun setMark(id: String, m: Mark) {
        if (m == Mark.NONE) marks.remove(id) else marks[id] = m
    }

    fun addPhotos(uris: List<Uri>) {
        viewModelScope.launch {
            val dir = File(app.filesDir, "photos")
            dir.mkdirs()
            for (u in uris) {
                if (photos.size >= 8) {
                    toast = "Не больше 8 фото"
                    break
                }
                val f = withContext(Dispatchers.IO) {
                    runCatching {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        app.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                        var sample = 1
                        while (bounds.outWidth / sample > 1600) sample *= 2
                        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                        val bmp = app.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, opts) }
                        val out = File(dir, "p-" + System.currentTimeMillis() + "-" + photos.size + ".jpg")
                        if (bmp != null) {
                            out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 78, it) }
                            bmp.recycle()
                            out
                        } else null
                    }.getOrNull()
                }
                if (f != null) photos.add(f) else toast = "Не удалось добавить фото"
            }
        }
    }

    fun removePhoto(f: File) {
        photos.remove(f)
        runCatching { f.delete() }
    }

    /** Сброс данных предыдущей проверки: клиент, пробег, осмотр, фото. */
    fun newInspection() {
        clientName = ""
        mileage = ""
        manualSoh = ""
        rangeKm = ""
        notes = ""
        marks.clear()
        autoFindings.clear()
        photos.toList().forEach { runCatching { it.delete() } }
        photos.clear()
        dtcs.clear()
        dtcReadDone = false
        inspectionDone = false
        lastReport = null
    }

    fun createReport(): File? {
        val p = profile ?: return null
        val v = verdict()
        val now = System.currentTimeMillis()
        val id = (if (isDemo) "DEMO-" else "EV-") + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date(now)) + "-" +
            UUID.randomUUID().toString().take(4).uppercase()
        val soh = if (iceMode) null else numByRole("soh") ?: manualSohValue()
        val spread = spreadMv()
        val dtcLines = dtcs.map { "${it.code} — ${it.description} (${it.source})" }
        val data = ReportData(
            reportId = id,
            ts = now,
            inspector = inspectorName,
            company = company,
            phone = phone,
            logoPath = logoFile?.absolutePath,
            vehicle = p.name,
            profileVerified = p.verified,
            vin = vin,
            mileage = mileage,
            client = clientName,
            verdict = v,
            soh = soh,
            indicators = indicators(),
            cells = cellsList(),
            dtcLines = dtcLines,
            demo = isDemo,
            autoFindings = autoFindings.toList(),
            checklist = InspectionChecklist.itemsFor(iceMode).map { Triple(it.section, it.title, marks[it.id] ?: Mark.NONE) },
            notes = notes.trim(),
            photoPaths = photos.filter { it.exists() }.map { it.absolutePath },
            ice = iceMode,
        )
        return try {
            val file = ReportGenerator.create(app, data)
            lastReport = file
            val rec = InspectionRecord(
                id = id, ts = now, vin = vin ?: "", profile = p.name, client = clientName,
                mileage = mileage, price = price.replace(',', '.').trim().toDoubleOrNull() ?: 0.0,
                level = v.level.name, soh = soh, spreadMv = spread, dtcCount = dtcs.size,
                pdfPath = file.absolutePath,
            )
            records.add(0, rec)
            historyStore.save(records)
            toast = "Отчёт создан и сохранён в историю"
            file
        } catch (ex: Exception) {
            toast = "Не удалось создать отчёт: ${ex.message}"
            null
        }
    }

    fun deleteRecord(r: InspectionRecord) {
        records.remove(r)
        historyStore.save(records)
    }

    fun exportHistoryCsv(): File {
        val dir = app.getExternalFilesDir("exports") ?: app.filesDir
        dir.mkdirs()
        val f = File(dir, "evdiag-history-${stamp()}.csv")
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val sb = StringBuilder("date,client,vin,model,mileage_km,price,verdict,soh,spread_mv,dtc_count\n")
        for (r in records) {
            sb.append(fmt.format(Date(r.ts))).append(',')
                .append(csv(r.client)).append(',').append(csv(r.vin)).append(',').append(csv(r.profile)).append(',')
                .append(csv(r.mileage)).append(',').append(r.price).append(',').append(r.level).append(',')
                .append(r.soh ?: "").append(',').append(r.spreadMv ?: "").append(',').append(r.dtcCount).append('\n')
        }
        f.writeText(sb.toString())
        return f
    }

    private fun csv(s: String): String = "\"" + s.replace("\"", "\"\"") + "\""

    // ---------- Мастер сбора данных ----------

    fun collectData() {
        if (busy || !connected) return
        val e = elm ?: return
        busy = true
        collecting = true
        collectProgress = 0f
        collectLabel = "Старт"
        val sb = StringBuilder()
        sb.append("EV Diag: лог сбора данных (только чтение)\n")
        sb.append("Дата: ").append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())).append('\n')
        sb.append("Профиль в приложении: ").append(profile?.name ?: "-").append('\n')
        sb.append("VIN: ").append(vin ?: "-").append('\n')
        sb.append("Телефон: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
        collectJob = viewModelScope.launch {
            try {
                ioLock.withLock {
                    Collector.run(e, profiles, profile?.protocol ?: "6", sb) { done, total, label ->
                        collectProgress = if (total > 0) done.toFloat() / total else 0f
                        collectLabel = label
                    }
                }
                toast = "Сбор данных завершён"
            } catch (ex: CancellationException) {
                toast = "Сбор остановлен"
                throw ex
            } catch (ex: Exception) {
                status = "Ошибка: ${ex.message}"
                sb.append("\n# ОШИБКА: ").append(ex.message).append('\n')
            } finally {
                runCatching {
                    val dir = app.getExternalFilesDir("logs") ?: app.filesDir
                    dir.mkdirs()
                    val f = File(dir, "evdiag-collect-${stamp()}.txt")
                    f.writeText(sb.toString())
                    lastCollectFile = f
                }
                collecting = false
                busy = false
            }
        }
    }

    fun cancelCollect() {
        collectJob?.cancel()
    }

    // ---------- Запись сессии (заряд / поездка) ----------

    fun startSession() {
        if (!connected || sessionActive) return
        val p = profile ?: return
        val roles = setOf("soc", "packV", "current", "temp")
        val fields = p.fields.filter { it.role in roles }
        if (fields.none { it.role == "soc" }) {
            startGenericSession(p)
            return
        }
        samples.clear()
        genericRows.clear()
        genericCols = emptyList()
        sessionActive = true
        sessionInfo = null
        sessionJob = viewModelScope.launch {
            val t0 = System.nanoTime()
            var last = t0
            var energyWh = 0.0
            var socStart: Double? = null
            while (isActive && sessionActive) {
                if (busy) {
                    delay(500)
                    continue
                }
                try {
                    pollOnce(fields)
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    toast = "Запись остановлена: ${ex.message}"
                    sessionActive = false
                    break
                }
                val now = System.nanoTime()
                val dt = (now - last) / 1e9
                last = now
                val soc = numByRole("soc")
                val v = numByRole("packV")
                val i = numByRole("current")
                val temp = numByRole("temp")
                if (soc != null && socStart == null) socStart = soc
                if (v != null && i != null) energyWh += v * i * p.currentSign * dt / 3600.0
                val elapsed = (now - t0) / 1e9
                samples += Sample(elapsed, soc, v, i, temp)
                val est = if (socStart != null && soc != null) {
                    Capacity.estimate(energyWh / 1000.0, socStart, soc, p.nominalKwh)
                } else null
                sessionInfo = SessionInfo(elapsed.toLong(), socStart, soc, energyWh / 1000.0, est)
                delay(1000)
            }
        }
    }

    /** Запись для обычных машин (без SOC): пишем все числовые live-параметры раз в секунду. */
    private fun startGenericSession(p: VehicleProfile) {
        val cols = p.fields.filter { it.repeat <= 1 && it.group != "cells" }
        if (cols.isEmpty()) {
            toast = "В профиле нет параметров для записи"
            return
        }
        samples.clear()
        genericRows.clear()
        genericCols = cols
        sessionActive = true
        sessionInfo = null
        sessionJob = viewModelScope.launch {
            val t0 = System.nanoTime()
            while (isActive && sessionActive) {
                if (busy) {
                    delay(500)
                    continue
                }
                try {
                    pollOnce(cols)
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    toast = "Запись остановлена: ${ex.message}"
                    sessionActive = false
                    break
                }
                val elapsed = (System.nanoTime() - t0) / 1e9
                genericRows += Pair(elapsed, cols.map { nums[it.id] })
                sessionInfo = SessionInfo(elapsed.toLong(), null, null, 0.0, null)
                delay(1000)
            }
        }
    }

    fun stopSession() {
        sessionActive = false
        sessionJob?.cancel()
        sessionJob = null
    }

    fun exportSessionCsv(): File? {
        if (samples.isEmpty() && genericRows.isEmpty()) return null
        val dir = app.getExternalFilesDir("exports") ?: app.filesDir
        dir.mkdirs()
        val f = File(dir, "evdiag-session-${stamp()}.csv")
        if (samples.isEmpty()) {
            val sbg = StringBuilder("t_s")
            for (c in genericCols) sbg.append(',').append(csv(c.name + (if (c.unit.isNotEmpty()) " (" + c.unit + ")" else "")))
            sbg.append('\n')
            for ((t, vals) in genericRows) {
                sbg.append("%.1f".format(Locale.US, t))
                for (v in vals) sbg.append(',').append(v ?: "")
                sbg.append('\n')
            }
            f.writeText(sbg.toString())
            return f
        }
        val sb = StringBuilder("t_s,soc,voltage_V,current_A,temp_C\n")
        for (s in samples) {
            sb.append("%.1f".format(Locale.US, s.t)).append(',')
                .append(s.soc ?: "").append(',').append(s.v ?: "").append(',')
                .append(s.i ?: "").append(',').append(s.temp ?: "").append('\n')
        }
        f.writeText(sb.toString())
        return f
    }

    // ---------- Консоль и логи ----------

    fun sendRaw(cmd: String) {
        val c = cmd.trim().uppercase().replace(" ", "")
        if (c.isEmpty()) return
        if (!c.startsWith("AT") && !CommandGuard.isSafeRequest(c)) {
            toast = "Заблокировано: в консоли разрешены только AT-команды и команды чтения"
            return
        }
        runExclusive {
            val e = elm
            if (e != null) {
                ioLock.withLock { e.raw(c, 6000) }
            }
        }
    }

    /** Средний SOH по вашим прошлым проверкам этой модели (если их не меньше трёх). */
    fun modelAverage(): Pair<Double, Int>? {
        val name = profile?.name ?: return null
        val list = records.filter { it.profile == name }.mapNotNull { it.soh }
        return if (list.size >= 3) Pair(list.average(), list.size) else null
    }

    /** Проверка адаптера: версия, напряжение, протокол, поддерживаемые PID. Только чтение. */
    fun runAdapterCheck() = runExclusive {
        val e = elm ?: return@runExclusive
        ioLock.withLock {
            adapterReport.clear()
            adapterReport += "EV Diag ${stamp()}"
            fun line(label: String, value: String) { adapterReport += "$label: $value" }

            line("Адаптер", runCatching { e.raw("ATI", 2000) }.getOrElse { "нет ответа" })
            val rv = runCatching { e.raw("ATRV", 2000) }.getOrElse { "нет ответа" }
            line("Напряжение на разъёме", rv)
            val volts = Regex("[0-9]+(\\.[0-9]+)?").find(rv)?.value?.toDoubleOrNull()
            if (volts != null && volts < 11.5) adapterReport += "! Низкое напряжение: включите зажигание или заведите машину."
            line("Протокол", runCatching { e.raw("ATDP", 2000) }.getOrElse { "нет ответа" })

            e.selectEcu("7DF", null)
            val supported = mutableListOf<Int>()
            var base = 0
            while (base <= 0x40) {
                val r = runCatching { e.query("01" + "%02X".format(base)) }.getOrNull()
                    ?.filterIsInstance<Reply.Data>()?.firstOrNull()
                if (r == null) {
                    if (base == 0) adapterReport += "! Машина не отвечает на запрос 0100. Проверьте зажигание, разъём и протокол."
                    break
                }
                val list = com.evdiag.obd.Dtc.supportedPids(base, r.bytes)
                supported += list
                if ((base + 0x20) !in list) break
                base += 0x20
            }
            if (supported.isNotEmpty()) {
                line("Поддерживается PID", "${supported.size}")
                adapterReport += supported.joinToString(" ") { "%02X".format(it) }
            }
            line("VIN", vin ?: "не прочитан")
            adapterReport += if (supported.isNotEmpty()) "Итог: связь с машиной есть." else "Итог: связи с машиной нет."
        }
    }

    // ---------- Полное сканирование (только чтение) ----------

    private fun ecuLabel(id: String) = when (id) {
        "7E8" -> "двигатель"
        "7E9" -> "коробка"
        else -> "блок $id"
    }

    fun runFullScan() = runExclusive {
        val e = elm ?: return@runExclusive
        ioLock.withLock {
            scanRows.clear()
            freezeRows.clear()
            scanInfo.clear()
            scanProgress = "Ищу поддерживаемые параметры…"
            e.selectEcu("7DF", null)

            val supported = sortedSetOf<Int>()
            var base = 0
            while (base <= 0xC0) {
                val replies = runCatching { e.query("01" + "%02X".format(base)) }.getOrNull()
                    ?.filterIsInstance<Reply.Data>().orEmpty()
                if (replies.isEmpty()) break
                var more = false
                for (r in replies) {
                    val list = com.evdiag.obd.Dtc.supportedPids(base, r.bytes)
                    supported.addAll(list)
                    if ((base + 0x20) in list) more = true
                }
                if (!more) break
                base += 0x20
            }
            if (supported.isEmpty()) {
                scanInfo += "Машина не ответила на запрос поддерживаемых параметров. Проверьте зажигание и подключение."
                scanProgress = ""
                return@withLock
            }

            // готовность систем и лампа Check Engine
            // отвечают несколько блоков: берём тот, что сообщает больше всего мониторов (обычно двигатель, 7E8)
            val states = runCatching { e.query("0101") }.getOrNull()
                ?.filterIsInstance<Reply.Data>().orEmpty()
                .mapNotNull { r -> com.evdiag.obd.Readiness.decode(r.bytes)?.let { r.ecu to it } }
            val st = states.maxWithOrNull(
                compareBy<Pair<String, com.evdiag.obd.MonitorStatus>>({ it.second.items.size }, { if (it.first == "7E8") 1 else 0 }),
            )?.second
            if (st != null) {
                val milAny = states.any { it.second.milOn }
                scanInfo += if (milAny) "Лампа Check Engine: горит" else "Лампа Check Engine: не горит"
                scanInfo += "Кодов ошибок в блоке: ${st.dtcCount}"
                scanInfo += "Тип двигателя: " + (if (st.diesel) "дизельный" else "бензиновый")
                for ((n, ready) in st.items) scanInfo += n + ": " + (if (ready) "готов" else "не завершён")
            }

            // коды ошибок: сохранённые, ожидающие и постоянные
            var anyCodes = false
            for ((cmd, label) in listOf("03" to "Сохранённые коды", "07" to "Ожидающие коды", "0A" to "Постоянные коды")) {
                val rs = runCatching { e.query(cmd, retries = 0) }.getOrNull()
                    ?.filterIsInstance<Reply.Data>().orEmpty()
                val codes = rs.flatMap { com.evdiag.obd.Dtc.fromObdMode(it.bytes) }.distinct()
                if (codes.isNotEmpty()) {
                    anyCodes = true
                    scanInfo += label + ": " + codes.joinToString("; ") { c -> c + " (" + com.evdiag.obd.Dtc.describe(c) + ")" }
                }
            }
            if (!anyCodes) scanInfo += "Коды ошибок: нет"

            // значения всех поддерживаемых параметров
            val todo = supported.filter { it != 0x01 && it % 0x20 != 0 }
            var kmSinceClear: Int? = null
            var warmupsSinceClear: Int? = null
            for ((k, pid) in todo.withIndex()) {
                scanProgress = "Читаю параметры: ${k + 1} из ${todo.size}"
                val replies = runCatching { e.query("01" + "%02X".format(pid), retries = 0) }.getOrNull()
                    ?.filterIsInstance<Reply.Data>().orEmpty()
                val def = com.evdiag.obd.StandardPids.find(pid)
                for (r in replies) {
                    if (r.bytes.size < 3 || r.bytes[0] != 0x41 || r.bytes[1] != pid) continue
                    val text = def?.format(r.bytes) ?: com.evdiag.obd.StandardPids.rawHex(r.bytes)
                    scanRows += ScanRow(pid, def?.name ?: ("Параметр " + "%02X".format(pid)), text, ecuLabel(r.ecu))
                    // счётчики после последнего сброса ошибок: берём из блока двигателя, а если его нет — из любого
                    if (pid == 0x31 && r.bytes.size >= 4 && (r.ecu == "7E8" || kmSinceClear == null)) {
                        kmSinceClear = (r.bytes[2] shl 8) or r.bytes[3]
                    }
                    if (pid == 0x30 && r.bytes.size >= 3 && (r.ecu == "7E8" || warmupsSinceClear == null)) {
                        warmupsSinceClear = r.bytes[2]
                    }
                }
            }
            val km = kmSinceClear
            if (km != null) {
                val w = warmupsSinceClear
                scanInfo += "Последний сброс ошибок: " + km + " км" + (if (w != null) " и " + w + " прогревов" else "") + " назад."
                if (km < 300) {
                    scanInfo += "Ошибки стирали недавно: это может скрывать неисправность, а готовность систем после сброса неполная. " +
                        "Бывает и после обычного ремонта: уточните у владельца."
                }
            }

            // стоп-кадр
            scanProgress = "Читаю стоп-кадр…"
            val ff = runCatching { e.query("020200", retries = 0) }.getOrNull()
                ?.filterIsInstance<Reply.Data>()
                ?.firstOrNull { it.bytes.size >= 5 && it.bytes[0] == 0x42 }
            if (ff != null && !(ff.bytes[3] == 0 && ff.bytes[4] == 0)) {
                val code = com.evdiag.obd.Dtc.decode(ff.bytes[3], ff.bytes[4])
                scanInfo += "Стоп-кадр сохранён для ошибки " + code + ": " + com.evdiag.obd.Dtc.describe(code)
                for (pid in listOf(0x04, 0x05, 0x06, 0x07, 0x0B, 0x0C, 0x0D, 0x0F, 0x10, 0x11, 0x42)) {
                    val r = runCatching { e.query("02" + "%02X".format(pid) + "00", retries = 0) }.getOrNull()
                        ?.filterIsInstance<Reply.Data>()
                        ?.firstOrNull { it.bytes.size >= 4 && it.bytes[0] == 0x42 && it.bytes[1] == pid } ?: continue
                    val def = com.evdiag.obd.StandardPids.find(pid) ?: continue
                    val shifted = intArrayOf(0x41, pid) + r.bytes.drop(3)
                    freezeRows += ScanRow(pid, def.name, def.format(shifted), ecuLabel(r.ecu))
                }
            } else {
                scanInfo += "Стоп-кадра нет (или блок его не отдаёт)."
            }
            scanInfo += "Прочитано параметров: ${scanRows.size}"
            scanProgress = ""
        }
    }

    fun saveScanReport(): File {
        val dir = app.getExternalFilesDir("logs") ?: app.filesDir
        dir.mkdirs()
        val f = File(dir, "evdiag-scan-${stamp()}.txt")
        val lines = mutableListOf("EV Diag: полное сканирование", "Дата: ${stamp()}", "VIN: ${vin ?: "-"}", "")
        lines += scanInfo
        if (freezeRows.isNotEmpty()) {
            lines += ""
            lines += "Стоп-кадр:"
            for (r in freezeRows) lines += r.name + ": " + r.value + " (" + r.ecu + ")"
        }
        lines += ""
        lines += "Параметры:"
        for (r in scanRows) lines += "%02X".format(r.pid) + " " + r.name + ": " + r.value + " (" + r.ecu + ")"
        f.writeText(lines.joinToString("\n"))
        return f
    }

    fun saveAdapterReport(): File {
        val dir = app.getExternalFilesDir("logs") ?: app.filesDir
        dir.mkdirs()
        val f = File(dir, "evdiag-adapter-${stamp()}.txt")
        f.writeText((adapterReport + "" + "--- журнал команд ---" + logLines.takeLast(150)).joinToString("\n"))
        return f
    }

    fun saveLog(): File {
        val dir = app.getExternalFilesDir("logs") ?: app.filesDir
        dir.mkdirs()
        val f = File(dir, "evdiag-log-${stamp()}.txt")
        f.writeText(logLines.joinToString("\n"))
        return f
    }

    // ---------- Бренд мастера ----------

    fun setLanguage(tg: Boolean) {
        settings.language = if (tg) "tg" else "ru"
        Lang.tajik = tg
    }

    fun saveBrand(name: String, comp: String, ph: String, defPrice: String) {
        inspectorName = name
        company = comp
        phone = ph
        price = defPrice
        settings.inspector = name
        settings.company = comp
        settings.phone = ph
        settings.defaultPrice = defPrice
        toast = "Сохранено"
    }

    fun setLogo(uri: Uri) {
        viewModelScope.launch {
            try {
                val f = withContext(Dispatchers.IO) {
                    val bmp = app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                        ?: error("не удалось открыть изображение")
                    val maxSide = 300
                    val scale = maxSide.toFloat() / maxOf(bmp.width, bmp.height)
                    val out = if (scale < 1f) {
                        Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true)
                    } else bmp
                    val file = File(app.filesDir, "logo.png")
                    file.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    file
                }
                logoFile = f
                toast = "Логотип сохранён"
            } catch (ex: Exception) {
                toast = "Не удалось загрузить логотип: ${ex.message}"
            }
        }
    }

    fun clearLogo() {
        File(app.filesDir, "logo.png").delete()
        logoFile = null
    }

    // ---------- Служебное ----------

    // ---------- Отчёт для мастера ----------

    fun createMasterReport(): File? {
        val p = profile ?: return null
        val now = System.currentTimeMillis()
        val id = (if (isDemo) "DEMO-" else "MS-") + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date(now)) + "-" +
            UUID.randomUUID().toString().take(4).uppercase()
        val masterDtc = dtcs.map { d ->
            val head = d.code + " — " + d.description + " (" + d.source + (if (d.status != null) ", " + d.status else "") + ")"
            head to (com.evdiag.obd.Dtc.hint(d.code) ?: "")
        }
        val data = ReportData(
            reportId = id,
            ts = now,
            inspector = inspectorName,
            company = company,
            phone = phone,
            logoPath = logoFile?.absolutePath,
            vehicle = p.name,
            profileVerified = true,
            vin = vin,
            mileage = mileage,
            client = clientName,
            verdict = verdict(),
            soh = null,
            indicators = emptyList(),
            cells = emptyList(),
            dtcLines = dtcs.map { "${it.code} — ${it.description} (${it.source})" },
            demo = isDemo,
            autoFindings = autoFindings.toList(),
            notes = notes.trim(),
            photoPaths = photos.filter { it.exists() }.map { it.absolutePath },
            ice = true,
            master = true,
            protocolInfo = protocolText,
            masterDtc = masterDtc,
            freezeLines = freezeRows.map { it.name to (it.value) },
            systemLines = scanInfo.toList(),
            paramRows = scanRows.map { Triple(it.name, it.value, it.ecu) },
            moduleLines = moduleLines.toList(),
        )
        return try {
            val file = ReportGenerator.create(app, data)
            lastMasterReport = file
            toast = "Отчёт для мастера создан"
            file
        } catch (ex: Exception) {
            toast = "Не удалось создать отчёт: ${ex.message}"
            null
        }
    }

    // ---------- Поиск блоков управления (экспериментально) ----------

    fun stopModuleScan() {
        moduleStop = true
    }

    /**
     * Опрашивает адреса диагностических блоков CAN 11 бит (0x700–0x7DF) безопасным запросом TesterPresent (3E 00).
     * Блоки, которые ответили, пробуем прочитать по UDS (19 02 FF). Только чтение.
     */
    fun runModuleScan() = runExclusive {
        val e = elm ?: return@runExclusive
        moduleStop = false
        moduleLines.clear()
        val found = mutableListOf<Int>()
        ioLock.withLock {
            runCatching { e.raw("ATST19", 1500); e.raw("ATAT0", 1500) }
            var n = 0
            for (id in 0x700..0x7DF) {
                if (moduleStop) break
                n++
                checkProgress = "Поиск блоков: %03X (%d из %d)".format(id, n, 0x7DF - 0x700 + 1)
                val tx = "%03X".format(id)
                val rx = "%03X".format(id + 8)
                val ans = runCatching {
                    e.selectEcu(tx, rx)
                    e.query("3E00", 700, 0)
                }.getOrNull().orEmpty()
                if (ans.any { it is Reply.Data || it is Reply.Negative }) found += id
            }
            for (id in found) {
                val tx = "%03X".format(id)
                val rx = "%03X".format(id + 8)
                val name = when (id) {
                    0x7E0 -> " (двигатель)"
                    0x7E1 -> " (коробка)"
                    else -> ""
                }
                var line = "Блок $tx$name: отвечает (ответ с $rx)."
                val dtcAns = runCatching {
                    e.selectEcu(tx, rx)
                    e.query("1902FF", 1500, 0)
                }.getOrNull().orEmpty()
                val data = dtcAns.filterIsInstance<Reply.Data>().firstOrNull()
                val neg = dtcAns.filterIsInstance<Reply.Negative>().firstOrNull()
                line += when {
                    data != null && data.bytes.isNotEmpty() && data.bytes[0] == 0x59 -> {
                        val codes = com.evdiag.obd.Dtc.fromUds(data.bytes)
                        if (codes.isEmpty()) " Ошибок нет."
                        else " Ошибок: ${codes.size}: " + codes.joinToString(", ") { c ->
                            c.code + "-" + "%02X".format(c.ftb) + " (" + com.evdiag.obd.Dtc.describe(c.code) + ")"
                        }
                    }
                    neg != null -> " Чтение ошибок по UDS не поддерживается (код ${"%02X".format(neg.code)})."
                    else -> " Чтение ошибок не удалось."
                }
                moduleLines += line
            }
            if (found.isEmpty()) moduleLines += "Блоки не ответили на запрос. Проверьте зажигание, возможно, машина использует другой протокол."
            else moduleLines.add(0, "Найдено блоков: ${found.size}. Это экспериментальная функция: список зависит от марки и года машины.")
            runCatching { e.raw("ATAT1", 1500); e.raw("ATST32", 1500) }
            runCatching { e.selectEcu("7DF", null) }
        }
        checkProgress = ""
    }

    // ---------- Проверки (генератор, коррекции, прогрев, режим 06) ----------

    private suspend fun readPidNum(e: Elm327, pid: Int): Double? {
        val rs = runCatching { e.query("01" + "%02X".format(pid), retries = 0) }.getOrNull()
            ?.filterIsInstance<Reply.Data>().orEmpty()
        val r = rs.firstOrNull { it.bytes.size >= 3 && it.bytes[0] == 0x41 && it.bytes[1] == pid } ?: return null
        return com.evdiag.obd.StandardPids.find(pid)?.value(r.bytes)
    }

    /** Среднее по нескольким замерам параметра (около 3 секунд). */
    private suspend fun avgPid(e: Elm327, pid: Int, n: Int = 4): Double? {
        val list = mutableListOf<Double>()
        repeat(n) {
            readPidNum(e, pid)?.let { list += it }
            delay(600)
        }
        return if (list.isEmpty()) null else list.average()
    }

    fun resetChecks() {
        altVals.clear()
        trimVals.clear()
        checkResults.clear()
        checkProgress = ""
        warmupStop = true
    }

    /** step: off, idle, rev, load. */
    fun measureAlternator(step: String) = runExclusive {
        val e = elm ?: return@runExclusive
        checkProgress = "Замеряю…"
        ioLock.withLock {
            e.selectEcu("7DF", null)
            val v = avgPid(e, 0x42) ?: run {
                val t = runCatching { e.raw("ATRV", 3000) }.getOrNull().orEmpty()
                Regex("[0-9]+[.,][0-9]+").find(t)?.value?.replace(',', '.')?.toDoubleOrNull()
            }
            val rpm = readPidNum(e, 0x0C)
            if (v == null) {
                toast = "Машина не отдала напряжение"
            } else {
                altVals[step] = v
                if (step == "rev" && rpm != null && rpm < 1800) toast = "Обороты были ${rpm.toInt()}: держите около 2500"
                if ((step == "idle" || step == "load") && rpm != null && rpm < 300) toast = "Двигатель не работает: для этого шага его нужно завести"
            }
        }
        checkResults.clear()
        checkResults.addAll(AlternatorCheck.evaluate(altVals["off"], altVals["idle"], altVals["rev"], altVals["load"]))
        checkProgress = ""
    }

    /** step: idle или rev. */
    fun measureTrims(step: String) = runExclusive {
        val e = elm ?: return@runExclusive
        checkProgress = "Замеряю…"
        ioLock.withLock {
            e.selectEcu("7DF", null)
            val st = avgPid(e, 0x06)
            val lt = avgPid(e, 0x07)
            if (st == null && lt == null) toast = "Машина не отдала коррекции топлива" else trimVals[step] = Pair(st, lt)
        }
        val pts = listOfNotNull(
            trimVals["idle"]?.let { FuelTrimCheck.Point("холостые", it.first, it.second) },
            trimVals["rev"]?.let { FuelTrimCheck.Point("2500 об/мин", it.first, it.second) },
        )
        checkResults.clear()
        checkResults.addAll(FuelTrimCheck.evaluate(pts))
        checkProgress = ""
    }

    fun stopWarmup() {
        warmupStop = true
    }

    fun runWarmup(maxMinutes: Int = 12) = runExclusive {
        val e = elm ?: return@runExclusive
        warmupStop = false
        checkResults.clear()
        var start: Double? = null
        var last = 0.0
        var to75: Int? = null
        val t0 = System.nanoTime()
        var sec = 0
        while (!warmupStop && sec < maxMinutes * 60) {
            val t = ioLock.withLock {
                e.selectEcu("7DF", null)
                readPidNum(e, 0x05)
            }
            if (t == null) {
                toast = "Машина не отдала температуру"
                break
            }
            if (start == null) start = t
            last = t
            sec = ((System.nanoTime() - t0) / 1e9).toInt()
            if (to75 == null && t >= 75) {
                to75 = sec
                break
            }
            checkProgress = "Прогрев: %.0f °C, %d:%02d (нажмите «Остановить», чтобы закончить)".format(Locale.US, t, sec / 60, sec % 60)
            delay(2000)
        }
        if (start != null) checkResults.addAll(WarmupCheck.evaluate(start, last, to75, sec))
        checkProgress = ""
    }

    /** Читает результаты самопроверок ЭБУ (режим 06). Вызывать, уже владея ioLock. */
    private suspend fun readMode06Tests(e: Elm327, showProgress: Boolean = false): List<Mode06.Test> {
        val tests = mutableListOf<Mode06.Test>()
        e.selectEcu("7DF", null)
        var base = 0
        val mids = sortedSetOf<Int>()
        while (base <= 0xA0) {
            val rs = runCatching { e.query("06" + "%02X".format(base), retries = 0) }.getOrNull()
                ?.filterIsInstance<Reply.Data>().orEmpty()
            val r = rs.firstOrNull { it.bytes.size >= 6 && it.bytes[0] == 0x46 } ?: break
            var mask = 0L
            for (k in 0 until 4) mask = (mask shl 8) or r.bytes[2 + k].toLong()
            for (b in 0 until 32) if ((mask shr (31 - b)) and 1L == 1L) mids += base + b + 1
            if ((mask and 1L) == 0L) break
            base += 0x20
        }
        val todo = mids.filter { it % 0x20 != 0 }
        for ((k, mid) in todo.withIndex()) {
            if (showProgress) checkProgress = "Самопроверки: ${k + 1} из ${todo.size}"
            val rs = runCatching { e.query("06" + "%02X".format(mid), retries = 0) }.getOrNull()
                ?.filterIsInstance<Reply.Data>().orEmpty()
            for (r in rs) if (r.bytes.isNotEmpty() && r.bytes[0] == 0x46) tests += Mode06.parse(r.bytes)
        }
        return tests
    }

    fun runMode06() = runExclusive {
        val e = elm ?: return@runExclusive
        checkResults.clear()
        checkProgress = "Читаю самопроверки ЭБУ…"
        val tests = ioLock.withLock { readMode06Tests(e, true) }
        checkResults.addAll(Mode06.summarize(tests))
        checkProgress = ""
    }

    fun stopAccel() {
        accelStop = true
    }

    /** Замер разгона: ждём остановки, затем засекаем время от старта до 60 и 100 км/ч (до 90 секунд). */
    fun runAccelTest() = runExclusive {
        val e = elm ?: return@runExclusive
        accelStop = false
        checkResults.clear()
        val timer = AccelTimer()
        val t0 = System.nanoTime()
        var failed = 0
        var lastSpeed = 0
        while (!accelStop && !timer.done) {
            val sp = ioLock.withLock {
                e.selectEcu("7DF", null)
                readPidNum(e, 0x0D)
            }
            if (sp == null) {
                failed++
                if (failed >= 5) { toast = "Машина не отдаёт скорость"; break }
                continue
            }
            failed = 0
            lastSpeed = sp.toInt()
            val now = (System.nanoTime() - t0) / 1_000_000
            timer.feed(now, lastSpeed)
            val waited = now / 1000
            checkProgress = when {
                timer.running -> "Разгон: $lastSpeed км/ч, %.1f с".format(Locale.US, (now - (timer.startMs ?: now)) / 1000.0)
                timer.ready() -> "Готово. Жмите газ: сейчас $lastSpeed км/ч"
                else -> "Остановитесь полностью (сейчас $lastSpeed км/ч)"
            }
            if (timer.running && (now - (timer.startMs ?: now)) > 90_000) break
            if (!timer.running && waited > 180) break
        }
        checkResults.addAll(timer.result())
        checkProgress = ""
    }

    /** Проверка адаптера: версия, напряжение и скорость/надёжность ответов. */
    fun runAdapterTest() = runExclusive {
        val e = elm ?: return@runExclusive
        checkResults.clear()
        checkProgress = "Проверяю адаптер…"
        val input = ioLock.withLock {
            val ver = runCatching { e.raw("ATI", 2500) }.getOrNull()?.lines()?.firstOrNull { it.isNotBlank() }?.trim()
            val dp = runCatching { e.raw("ATDP", 2000) }.getOrNull()?.replace("\n", " ")?.trim()
            val rv = runCatching { e.raw("ATRV", 2000) }.getOrNull().orEmpty()
            val volt = Regex("[0-9]+[.,][0-9]+").find(rv)?.value?.replace(',', '.')?.toDoubleOrNull()
            e.selectEcu("7DF", null)
            val lat = mutableListOf<Long>()
            var bad = 0
            val n = 10
            repeat(n) {
                val t = System.nanoTime()
                val ok = runCatching { e.query("010C", 2500, 0) }.getOrNull()
                    ?.any { it is Reply.Data } == true
                if (ok) lat += (System.nanoTime() - t) / 1_000_000 else bad++
            }
            AdapterCheck.Input(ver, dp, volt, lat, bad, n)
        }
        checkResults.addAll(AdapterCheck.evaluate(input))
        checkProgress = ""
    }

    private fun runExclusive(block: suspend () -> Unit) {
        if (busy || !connected) return
        viewModelScope.launch {
            busy = true
            try {
                block()
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                status = "Ошибка: ${ex.message}"
            } finally {
                busy = false
            }
        }
    }

    override fun onCleared() {
        disconnect()
    }
}
