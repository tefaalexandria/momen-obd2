package com.tefaalexandria.arabeyti

import android.app.Application
import android.bluetooth.BluetoothSocket
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tefaalexandria.arabeyti.obd.Act
import com.tefaalexandria.arabeyti.obd.DASHBOARD
import com.tefaalexandria.arabeyti.obd.Dtc
import com.tefaalexandria.arabeyti.obd.Elm327
import com.tefaalexandria.arabeyti.obd.ObdBt
import com.tefaalexandria.arabeyti.obd.h2
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

data class BtnState(val ok: Boolean?, val reason: String)

data class Msg(val title: String, val body: String)

data class DevItem(val name: String, val address: String)

data class CarProfile(val id: String, val name: String, val expected: String, val notes: String)

sealed interface Conn {
    data object Idle : Conn
    data class Working(val text: String) : Conn
    data class Ready(val name: String, val raw: String) : Conn
    data class Failed(val text: String) : Conn
}

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val _conn = MutableStateFlow<Conn>(Conn.Idle)
    val conn = _conn.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    private val _states = MutableStateFlow<Map<Act, BtnState>>(emptyMap())
    val states = _states.asStateFlow()
    private val _msg = MutableStateFlow<Msg?>(null)
    val msg = _msg.asStateFlow()
    private val _liveRows = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val liveRows = _liveRows.asStateFlow()
    private val _liveOpen = MutableStateFlow(false)
    val liveOpen = _liveOpen.asStateFlow()
    private val _gaugesOpen = MutableStateFlow(false)
    val gaugesOpen = _gaugesOpen.asStateFlow()
    private val _gaugeValues = MutableStateFlow<Map<Int, Float>>(emptyMap())
    val gaugeValues = _gaugeValues.asStateFlow()
    private val _samplesPerSec = MutableStateFlow(0f)
    val samplesPerSec = _samplesPerSec.asStateFlow()
    private val _cycleMs = MutableStateFlow(0)
    val cycleMs = _cycleMs.asStateFlow()
    private var gaugeJob: Job? = null

    private val _updateTag = MutableStateFlow<String?>(null)
    val updateTag = _updateTag.asStateFlow()
    private var updateChecked = false

    /** فحص التحديث في الخلفية، مرة واحدة، ولو مفيش نت بيسكت. */
    fun checkUpdate(currentVersion: String) {
        if (updateChecked) return
        updateChecked = true
        viewModelScope.launch(Dispatchers.IO) {
            val tag = UpdateChecker.latestTag() ?: return@launch
            if (UpdateChecker.isNewer(tag, currentVersion)) _updateTag.value = tag
        }
    }

    fun dismissUpdate() {
        _updateTag.value = null
    }

    private val _history = MutableStateFlow<List<String>>(emptyList())
    val history = _history.asStateFlow()
    private val _log = MutableStateFlow("")
    val connLog = _log.asStateFlow()
    private val logBuf = StringBuilder()

    fun log(line: String) {
        synchronized(logBuf) {
            logBuf.appendLine(line)
            if (logBuf.length > 30000) logBuf.delete(0, logBuf.length - 20000)
            _log.value = logBuf.toString()
        }
    }

    private val _devices = MutableStateFlow<List<DevItem>>(emptyList())
    val devices = _devices.asStateFlow()
    private val _scanning = MutableStateFlow(false)
    val scanning = _scanning.asStateFlow()
    private val _pickerOpen = MutableStateFlow(false)
    val pickerOpen = _pickerOpen.asStateFlow()
    private val _last = MutableStateFlow(loadLast())
    val lastDevice = _last.asStateFlow()
    private val _cars = MutableStateFlow(loadCars())
    val cars = _cars.asStateFlow()

    private var elm: Elm327? = null
    private var socket: BluetoothSocket? = null
    private var liveJob: Job? = null

    init {
        _states.value = DASHBOARD.associate { it.act to BtnState(false, "اتصل بالدنقل الأول") }
    }

    fun note(title: String, body: String) {
        _msg.value = Msg(title, body)
    }

    fun dismissMsg() {
        _msg.value = null
    }

    fun openLive(open: Boolean) {
        _liveOpen.value = open
        if (open) startLive() else stopLive()
    }

    fun openGauges(open: Boolean) {
        _gaugesOpen.value = open
        if (open) startGauges() else stopGauges()
    }

    private fun startGauges() {
        val e = elm ?: return
        gaugeJob?.cancel()
        _gaugeValues.value = emptyMap()
        _samplesPerSec.value = 0f
        _cycleMs.value = 0
        gaugeJob = viewModelScope.launch(Dispatchers.IO) {
            val pids = listOf(0x0C, 0x05, 0x0D, 0x11, 0x0F, 0x2F)
            var samples = 0
            var cycles = 0
            val t0 = System.currentTimeMillis()
            while (isActive) {
                for (p in pids) {
                    if (!isActive) break
                    val d = try {
                        e.pid(p)
                    } catch (t: Throwable) {
                        null
                    } ?: continue
                    val v = gaugeValue(p, d) ?: continue
                    val m = _gaugeValues.value.toMutableMap()
                    m[p] = v
                    _gaugeValues.value = m
                    samples++
                }
                cycles++
                val elapsed = (System.currentTimeMillis() - t0) / 1000f
                if (elapsed > 0.4f) {
                    _samplesPerSec.value = samples / elapsed
                    _cycleMs.value = ((System.currentTimeMillis() - t0) / cycles).toInt()
                }
            }
        }
    }

    private fun stopGauges() {
        gaugeJob?.cancel()
        gaugeJob = null
    }

    private fun gaugeValue(pid: Int, d: List<Int>): Float? = when (pid) {
        0x0C -> if (d.size >= 2) ((d[0] * 256) + d[1]) / 4f else null
        0x05 -> if (d.isNotEmpty()) (d[0] - 40).toFloat() else null
        0x0D -> if (d.isNotEmpty()) d[0].toFloat() else null
        0x11 -> if (d.isNotEmpty()) d[0] * 100f / 255f else null
        0x0F -> if (d.isNotEmpty()) (d[0] - 40).toFloat() else null
        0x2F -> if (d.isNotEmpty()) d[0] * 100f / 255f else null
        else -> null
    }

    fun saveCar(c: CarProfile) {
        _cars.value = _cars.value.map { if (it.id == c.id) c else it }
        persistCars()
    }

    fun addCar() {
        val c = CarProfile("car" + System.currentTimeMillis(), "عربية جديدة", "بيتقرأ من العربية", "")
        _cars.value = _cars.value + c
        persistCars()
    }

    private fun loadCars(): List<CarProfile> {
        val sp = getApplication<Application>().getSharedPreferences("cars", 0)
        val raw = sp.getString("list", null)
        if (raw.isNullOrBlank()) return listOf(
            CarProfile("lanos", "لانوس 2016", "K-line أو CAN — بيتقرأ من العربية", "البروتوكول بيتحدد من ATDPN كل كونكت."),
            CarProfile("sunny", "نيسان صني 2018 (ميرا / فيرسا)", "CAN في الغالب — بيتقرأ من العربية", "فتيس أوتوماتيك 4 سرعات. لو كنترول الفتيس مش بيرد، القراءات من كنترول الموتور.")
        )
        return raw.split("\n").filter { it.isNotBlank() }.map { line ->
            val p = line.split(";;")
            CarProfile(
                p.getOrElse(0) { "car" },
                p.getOrElse(1) { "عربية" },
                p.getOrElse(2) { "" },
                p.getOrElse(3) { "" }
            )
        }
    }

    private fun persistCars() {
        val sp = getApplication<Application>().getSharedPreferences("cars", 0)
        sp.edit().putString(
            "list",
            _cars.value.joinToString("\n") { "${it.id};;${it.name};;${it.expected};;${it.notes}" }
        ).apply()
    }

    fun connect() {
        connectLast()
    }

    fun connectLast() {
        val l = _last.value
        if (l == null) {
            openPicker()
            return
        }
        connectTo(l.address, l.name)
    }

    fun openPicker() {
        _pickerOpen.value = true
        startScan()
    }

    fun closePicker() {
        _pickerOpen.value = false
    }

    fun startScan() {
        if (_scanning.value) return
        viewModelScope.launch {
            _devices.value = emptyList()
            _scanning.value = true
            _conn.value = Conn.Working("بيدور على أجهزة بلوتوث…")
            try {
                val ctx = getApplication<Application>()
                val adapter = withContext(Dispatchers.IO) { ObdBt.adapter(ctx) }
                    ?: throw IllegalStateException("الجهاز مش فيه بلوتوث")
                withContext(Dispatchers.IO) {
                    try {
                        adapter.bondedDevices?.forEach { d ->
                            val n = try {
                                d.name
                            } catch (t: Throwable) {
                                null
                            } ?: "بدون اسم"
                            addDevice(n + " (مقترن)", d.address)
                        }
                    } catch (_: Throwable) {
                    }
                    ObdBt.scan(ctx, adapter, 12000L) { d ->
                        val n = try {
                            d.name
                        } catch (t: Throwable) {
                            null
                        } ?: "بدون اسم"
                        addDevice(n, d.address)
                    }
                }
                _conn.value = if (_devices.value.isEmpty())
                    Conn.Failed("مفيش أجهزة ظهرت. اتأكد إن الدنقل في العربية والكونتاكت مفتوح")
                else
                    Conn.Idle
            } catch (t: Throwable) {
                _conn.value = Conn.Failed(t.message ?: "البحث فشل")
            } finally {
                _scanning.value = false
            }
        }
    }

    private fun addDevice(name: String, address: String) {
        if (_devices.value.any { it.address == address }) return
        _devices.value = _devices.value + DevItem(name, address)
    }

    private fun saveLast(name: String, address: String) {
        getApplication<Application>().getSharedPreferences("cars", 0).edit()
            .putString("last", name + ";;" + address).apply()
        _last.value = DevItem(name, address)
    }

    private fun loadLast(): DevItem? {
        val v = getApplication<Application>().getSharedPreferences("cars", 0).getString("last", null)
            ?: return null
        val p = v.split(";;")
        return if (p.size == 2) DevItem(p[0], p[1]) else null
    }

    fun connectTo(address: String, name: String) {
        if (_busy.value) return
        _pickerOpen.value = false
        viewModelScope.launch {
            closeAll()
            _busy.value = true
            synchronized(logBuf) { logBuf.setLength(0) }
            _log.value = ""
            log("=== اتصال جديد: " + name + " (" + address + ") ===")
            _conn.value = Conn.Working("بيتصل بـ " + name)
            try {
                val ctx = getApplication<Application>()
                val adapter = withContext(Dispatchers.IO) { ObdBt.adapter(ctx) }
                    ?: throw IllegalStateException("الجهاز مش فيه بلوتوث")
                val device = withContext(Dispatchers.IO) { adapter.getRemoteDevice(address) }
                val bonded = withContext(Dispatchers.IO) { device.bondState } == android.bluetooth.BluetoothDevice.BOND_BONDED
                if (!bonded) {
                    _conn.value = Conn.Working("بيقترن بـ " + name + "…")
                    val ok = withContext(Dispatchers.IO) {
                        ObdBt.ensureBond(ctx, device) { m ->
                            log(m)
                            _conn.value = Conn.Working(m)
                        }
                    }
                    if (!ok) throw IllegalStateException("الاقتران فشل أو اتلغى. اقترن مرة واحدة من إعدادات البلوتوث (الباسورد غالبًا 1234 أو 0000 أو 6789) وبعدها ارجع جرّب")
                }
                _conn.value = Conn.Working("بيفتح الاتصال…")
                val s = withContext(Dispatchers.IO) {
                    ObdBt.openSocket(device) { m ->
                        log(m)
                        _conn.value = Conn.Working(m)
                    }
                }
                log("اتفتح السوكيت")
                socket = s
                _conn.value = Conn.Working("بيجهّز الدنقل")
                _conn.value = Conn.Working("بيقرا البروتوكول… على K-line ممكن ياخد 20 ثانية، استنى")
                val e = Elm327(s) { l ->
                    log(l)
                    if (l.contains("--- محاولة:")) {
                        _conn.value = Conn.Working(l.substringAfter("محاولة:").trim() + " — استنى، كل محاولة بتاخد لحد 20 ثانية")
                    }
                }
                val sp0 = getApplication<Application>().getSharedPreferences("cars", 0)
                val savedSetup = (sp0.getString("proto", null) ?: "")
                    .split(",").map { it.trim() }.filter { it.isNotEmpty() }
                withContext(Dispatchers.IO) { e.init(savedSetup) }
                if (e.winningSetup.isNotEmpty()) {
                    sp0.edit().putString("proto", e.winningSetup.joinToString(",")).apply()
                }
                log("البروتوكول: " + e.protocolRaw + " — " + e.protocolName)
                elm = e
                saveLast(name, address)
                _conn.value = Conn.Ready(e.protocolName, e.protocolRaw)
                _states.value = DASHBOARD.associate { it.act to BtnState(null, "بيتجرب…") }
                probe(e)
            } catch (t: Throwable) {
                closeAll()
                val reason = t.message ?: "مش عارف يتصل"
                log("!! " + reason)
                _conn.value = Conn.Failed(reason)
                _states.value = DASHBOARD.associate { it.act to BtnState(false, "اتصل بالدنقل الأول") }
                _states.value = _states.value + (Act.CONN_LOG to BtnState(true, "متاح"))
                _msg.value = Msg("مش عارف يتصل", reason + "\n\nاضغط «سجل الاتصال» وشوف آخر الأوامر، وفيه زر نسخ.")
            } finally {
                _busy.value = false
            }
        }
    }

    fun disconnect() {
        stopLive()
        stopGauges()
        _gaugesOpen.value = false
        closeAll()
        _conn.value = Conn.Idle
        _states.value = DASHBOARD.associate { it.act to BtnState(false, "اتصل بالدنقل الأول") }
    }

    private fun closeAll() {
        try {
            elm?.close()
        } catch (_: Throwable) {
        }
        elm = null
        socket = null
    }

    private suspend fun probe(e: Elm327) = withContext(Dispatchers.IO) {
        val st = HashMap<Act, BtnState>()
        fun set(a: Act, ok: Boolean?, r: String) {
            st[a] = BtnState(ok, r)
        }
        val pids = HashSet<Int>()
        for (base in intArrayOf(0x00, 0x20, 0x40, 0x60)) pids.addAll(e.supportedPids(base))
        val kline = e.protocolRaw.isNotEmpty() && e.protocolRaw.last().uppercaseChar() in listOf('3', '4', '5')

        set(Act.PROTOCOL, true, "متاح")
        set(Act.DEVICE_INFO, true, "متاح")
        set(Act.VOLTAGE, true, "متاح")
        set(Act.QUICK_CHECK, true, "متاح")
        set(Act.RESET_DONGLE, true, "متاح")
        set(Act.DISCONNECT, true, "متاح")
        set(Act.CONN_LOG, true, "متاح")

        val stored = e.hasMode(0x03)
        val pending = e.hasMode(0x07)
        val permanent = e.hasMode(0x0A)
        set(Act.DTC_STORED, stored, if (stored) "متاح" else "العربية دي مش بتدعمه")
        set(Act.DTC_PENDING, pending, if (pending) "متاح" else "العربية دي مش بتدعمه")
        set(Act.DTC_PERMANENT, permanent, if (permanent) "متاح" else "العربية دي مش بتدعمه")
        set(Act.DTC_ALL, stored || pending || permanent, "متاح")
        set(Act.DTC_CLEAR, stored, if (stored) "متاح" else "العربية دي مش بتدعمه")
        val status = e.status()
        set(Act.MIL, status != null, if (status != null) "متاح" else "العربية دي مش بتدعمه")
        set(Act.READINESS, status != null, if (status != null) "متاح" else "العربية دي مش بتدعمه")
        set(Act.DTC_SEARCH, true, "متاح")
        set(Act.DTC_HISTORY, true, "متاح")

        fun pidAct(a: Act, pid: Int) = set(a, pid in pids, if (pid in pids) "متاح" else "العربية دي مش بتدعمه")
        pidAct(Act.RPM, 0x0C)
        pidAct(Act.SPEED, 0x0D)
        pidAct(Act.COOLANT, 0x05)
        pidAct(Act.IAT, 0x0F)
        pidAct(Act.LOAD, 0x04)
        pidAct(Act.THROTTLE, 0x11)
        pidAct(Act.MAP, 0x0B)
        pidAct(Act.MAF, 0x10)
        pidAct(Act.TIMING, 0x0E)
        pidAct(Act.TRIM, 0x06)
        pidAct(Act.O2, 0x14)
        pidAct(Act.FUEL, 0x2F)
        pidAct(Act.OILTEMP, 0x5C)
        set(Act.LIVE, 0x0C in pids || 0x0D in pids, "متاح")

        set(Act.GAUGES, true, "متاح")

        val ff = e.hasMode(0x02, "00")
        set(Act.FF_READ, ff, if (ff) "متاح" else "العربية دي مش بتدعمه")
        set(Act.FF_CODE, ff, if (ff) "متاح" else "العربية دي مش بتدعمه")
        set(Act.FF_COMPARE, ff, if (ff) "متاح" else "العربية دي مش بتدعمه")

        val vin = e.vin()
        set(Act.VIN, vin != null, if (vin != null) "متاح" else "العربية دي مش بتدعمه")
        val cal = e.infoText(0x04)
        set(Act.CALID, cal != null, if (cal != null) "متاح" else "العربية دي مش بتدعمه")
        val cvn = e.infoText(0x06)
        set(Act.CVN, cvn != null, if (cvn != null) "متاح" else "العربية دي مش بتدعمه")
        val ecu = e.infoText(0x0A)
        set(Act.ECUNAME, ecu != null, if (ecu != null) "متاح" else "العربية دي مش بتدعمه")
        set(Act.OBDSTD, 0x1C in pids, if (0x1C in pids) "متاح" else "العربية دي مش بتدعمه")
        set(Act.PIDMASKS, pids.isNotEmpty(), "متاح")
        set(Act.ODO, 0x31 in pids || 0x1F in pids, if (0x31 in pids || 0x1F in pids) "متاح" else "العربية دي مش بتدعمه")

        val tcm = try {
            e.command("22F187", 4000)
            var ok22 = e.lastRaw.uppercase().contains("62")
            e.command("ATSH 7E1", 1500)
            e.command("0100", 4000)
            val ok7e1 = e.lastRaw.uppercase().contains("41")
            for (c in e.winningSetup) e.command(c, 1500)
            ok22 || ok7e1
        } catch (t: Throwable) {
            false
        }
        set(Act.TRANSMISSION, tcm, if (tcm) "متاح" else "العربية دي مش بتدعمه")

        val m05 = kline && e.hasMode(0x05, "0100")
        set(Act.MODE05, m05, if (m05) "متاح" else if (kline) "العربية دي مش بتدعمه" else "بيشتغل على K-line بس")
        val m06 = !kline && e.hasMode(0x06, "00")
        set(Act.MODE06, m06, if (m06) "متاح" else if (!kline) "العربية دي مش بتدعمه" else "بيشتغل على CAN بس")
        set(Act.MODE08, false, "العربية دي مش بتدعمه")
        set(Act.ACTUATOR, false, "العربية دي مش بتدعمه")
        set(Act.MONITOR_ALL, true, "متاح")
        set(Act.CAN_STATUS, !kline, if (!kline) "متاح" else "بيشتغل على CAN بس")


        set(Act.HELP_CODE, true, "متاح")
        set(Act.HELP_CONNECT, true, "متاح")

        _states.value = DASHBOARD.associate { it.act to (st[it.act] ?: BtnState(false, "العربية دي مش بتدعمه")) }
    }

    fun run(act: Act) {
        when (act) {
            Act.CONNECT -> {
                connect(); return
            }
            Act.DISCONNECT -> {
                disconnect(); return
            }
            Act.LIVE -> {
                openLive(true); return
            }
            Act.GAUGES -> {
                openGauges(true); return
            }
            else -> Unit
        }
        val st = _states.value[act]
        if (st != null && st.ok == false) {
            _msg.value = Msg("مش متاح", st.reason)
            return
        }
        val e = elm ?: run {
            _msg.value = Msg("اتصل الأول", "وصّل الدنقل بالعربية واضغط اتصال")
            return
        }
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            try {
                val r = withContext(Dispatchers.IO) { execute(act, e) }
                _msg.value = r
                if (act == Act.DTC_ALL || act == Act.DTC_STORED || act == Act.DTC_PENDING || act == Act.DTC_PERMANENT) {
                    _history.value = (listOf(r.body) + _history.value).take(20)
                }
            } catch (t: Throwable) {
                _msg.value = Msg("حصلت مشكلة", t.message ?: "مش عارف أقرأ من الدنقل")
            } finally {
                _busy.value = false
            }
        }
    }

    private fun execute(act: Act, e: Elm327): Msg = when (act) {
        Act.CONN_LOG -> Msg("سجل الاتصال", if (_log.value.isBlank()) "لسه مفيش أوامر" else _log.value)
        Act.PROTOCOL -> Msg("البروتوكول", "الرقم: ${e.protocolRaw}\nالاسم: ${e.protocolName}")
        Act.DEVICE_INFO -> Msg("بيانات الدنقل", "النسخة: ${e.command("ATI").ifBlank { "مش معروف" }}\nالوصف: ${e.command("AT@1").ifBlank { "مش معروف" }}")
        Act.VOLTAGE -> Msg("فولت البطارية", e.battery() + " فولت\n\nلو أقل من 12 والموتور مقفول، البطارية ضعيفة.")
        Act.QUICK_CHECK -> Msg(
            "فحص سريع",
            "الدنقل: ${e.command("ATI")}\nالبروتوكول: ${e.protocolName}\nالفولت: ${e.battery()}\n" +
                "لمبة الموتور: ${e.status()?.let { if (it.first) "شغالة" else "مطفية" } ?: "مش معروف"}\n" +
                "عدد الأعطال المخزنة: ${e.status()?.second ?: 0}"
        )
        Act.RESET_DONGLE -> {
            e.init()
            Msg("تم", "الدنقل اتعاد تشغيله والبروتوكول: ${e.protocolName}")
        }
        Act.DTC_ALL -> {
            val b = StringBuilder()
            b.appendLine(dtcBlock(e, 0x03, "أعطال مخزنة"))
            b.appendLine(dtcBlock(e, 0x07, "أعطال معلقة"))
            b.appendLine(dtcBlock(e, 0x0A, "أعطال دائمة"))
            Msg("الأعطال", b.toString().trim())
        }
        Act.DTC_STORED -> Msg("أعطال مخزنة", dtcBlock(e, 0x03, "مخزنة"))
        Act.DTC_PENDING -> Msg("أعطال معلقة", dtcBlock(e, 0x07, "معلقة"))
        Act.DTC_PERMANENT -> Msg("أعطال دائمة", dtcBlock(e, 0x0A, "دائمة"))
        Act.DTC_CLEAR -> {
            val ok = e.clearDtcs()
            Msg("مسح الأعطال", if (ok) "اتمسحت. لمبة الموتور هتطفي لو السبب اتصلح.\nخد بالك: الجاهزية اتصفّرت." else "الدنقل مردّش. جرّب تاني.")
        }
        Act.MIL -> {
            val s = e.status()
            Msg("لمبة الموتور", if (s == null) "مش معروف" else if (s.first) "شغالة — فيه عطل مسجل (${s.second})" else "مطفية — مفيش عطل مسجل (${s.second})")
        }
        Act.READINESS -> Msg("جاهزية الفحص", readinessText(e))
        Act.DTC_SEARCH -> Msg("معنى كود", "الأمثلة:\nP0300 — ${Dtc.describe("P0300")}\nP0420 — ${Dtc.describe("P0420")}\nP0171 — ${Dtc.describe("P0171")}")
        Act.DTC_HISTORY -> Msg("سجل الأعطال", if (_history.value.isEmpty()) "لسه مفيش قراءات" else _history.value.joinToString("\n\n"))
        Act.RPM -> pidMsg(e, 0x0C, "لفات الموتور") { d -> f((d[0] * 256 + d[1]) / 4.0, 0) + " لفة/دقيقة" }
        Act.SPEED -> pidMsg(e, 0x0D, "السرعة") { d -> "${d[0]} كم/س" }
        Act.COOLANT -> pidMsg(e, 0x05, "حرارة المية") { d -> "${d[0] - 40} °م" }
        Act.IAT -> pidMsg(e, 0x0F, "حرارة هوا السحب") { d -> "${d[0] - 40} °م" }
        Act.LOAD -> pidMsg(e, 0x04, "حمل الموتور") { d -> f(d[0] * 100.0 / 255.0, 1) + " %" }
        Act.THROTTLE -> pidMsg(e, 0x11, "موضع الخنق") { d -> f(d[0] * 100.0 / 255.0, 1) + " %" }
        Act.MAP -> pidMsg(e, 0x0B, "ضغط المنفولد") { d -> "${d[0]} كيلو باسكال" }
        Act.MAF -> pidMsg(e, 0x10, "تدفق الهوا") { d -> f((d[0] * 256 + d[1]) / 100.0, 2) + " جم/ث" }
        Act.TIMING -> pidMsg(e, 0x0E, "توقيت الشرارة") { d -> f(d[0] / 2.0 - 64, 1) + " درجة" }
        Act.TRIM -> Msg("تصحيح الوقود", trimText(e))
        Act.O2 -> Msg("حساسات الأكسجين", o2Text(e))
        Act.FUEL -> pidMsg(e, 0x2F, "مستوى البنزين") { d -> f(d[0] * 100.0 / 255.0, 0) + " %" }
        Act.OILTEMP -> pidMsg(e, 0x5C, "حرارة الزيت") { d -> "${d[0] - 40} °م" }
        Act.FF_READ -> Msg("لحظة العطل", freezeText(e))
        Act.FF_CODE -> {
            val b = e.hex(e.command("0202", 10000))
            if (b.size < 4 || b[0] != 0x42) Msg("كود العطل المسجّل", "مفيش عطل مسجّل") else {
                val c = Dtc.code((b[2] shl 8) or b[3])
                Msg("كود العطل المسجّل", "$c\n${Dtc.describe(c)}")
            }
        }
        Act.FF_COMPARE -> Msg("مقارنة", "القراءة الحالية:\n" + liveSnapshot(e) + "\n\nلحظة العطل:\n" + freezeText(e))
        Act.VIN -> Msg("رقم الشاسيه", e.vin() ?: "مش متاح على العربية دي")
        Act.CALID -> Msg("كود المعايرة", e.infoText(0x04) ?: "مش متاح على العربية دي")
        Act.CVN -> Msg("بصمة الكنترول", e.infoText(0x06) ?: "مش متاح على العربية دي")
        Act.ECUNAME -> Msg("اسم الكنترول", e.infoText(0x0A) ?: "مش متاح على العربية دي")
        Act.OBDSTD -> pidMsg(e, 0x1C, "معيار OBD") { d -> obdStandard(d[0]) }
        Act.PIDMASKS -> Msg("القراءات المدعومة", pidsText(e))
        Act.ODO -> Msg("العداد الكلي", odoText(e))
        Act.TRANSMISSION -> Msg("بيانات الفتيس", transmissionText(e))
        Act.MODE05 -> Msg("اختبار حساسات O2", rawBlock(e, "050100"))
        Act.MODE06 -> Msg("اختبارات المكونات", rawBlock(e, "0600"))
        Act.MODE08 -> Msg("اختبار تسريب البنزين", "الأمر ده بيشغّل اختبار على العربية. متعملهوش والعربية ماشية.\n\n" + rawBlock(e, "0801"))
        Act.ACTUATOR -> Msg("تشغيل مكوّن", "مش كل العربيات بتسمح.\n\n" + rawBlock(e, "0800"))
        Act.MONITOR_ALL -> Msg("مراقبة الباص", "ATMA بيراقب كل الرسايل لمدة 5 ثواني.\n\n" + e.command("ATMA", 5000))
        Act.CAN_STATUS -> Msg("حالة شبكة CAN", e.command("ATCS").ifBlank { "مفيش بيانات" })
        Act.HELP_CODE -> Msg("إيه معنى الكود؟", "الحرف بيقول النظام: P موتور، C شاسيه، B بودي، U اتصال. والأربع أرقام بيقولوا العطل نفسه. اضغط «معنى كود».")
        Act.HELP_CONNECT -> Msg("الدنقل مش شغال؟", "1. الدنقل في المنفذ والكونتاكت مفتوح.\n2. البلوتوث شغال والدنقل مقترن.\n3. لمبة الدنقل منورة.\n4. اقفل البرنامج وافتحه تاني.")
        else -> Msg("مش متاح", "العربية دي مش بتدعمه")
    }

    private fun pidMsg(e: Elm327, pid: Int, name: String, fmt: (List<Int>) -> String): Msg {
        val d = e.pid(pid) ?: return Msg(name, "مش متاح على العربية دي")
        if (d.isEmpty()) return Msg(name, "مش متاح على العربية دي")
        return Msg(name, fmt(d))
    }

    private fun dtcBlock(e: Elm327, mode: Int, title: String): String {
        val list = e.dtcs(mode)
        if (list.isEmpty()) return "$title: مفيش"
        return "$title:\n" + list.joinToString("\n") { "• ${Dtc.code(it)} — ${Dtc.describe(Dtc.code(it))}" }
    }

    private fun readinessText(e: Elm327): String {
        val d = e.monitorBytes()
        if (d == null || d.size < 3) return "مش متاح على العربية دي"
        val b = d[0]
        val c = d[1]
        val items = listOf(
            "اشتعال" to (b and 0x01),
            "نظام الوقود" to (b and 0x02),
            "المكونات" to (b and 0x04),
            "الكاتالايزر" to (b and 0x08),
            "تسخين الكاتالايزر" to (b and 0x10),
            "بخار البنزين" to (b and 0x20),
            "الهوا الثانوي" to (b and 0x40),
            "حساس الأكسجين" to (c and 0x01),
            "سخان حساس الأكسجين" to (c and 0x02),
            "EGR" to (c and 0x04)
        )
        val sb = StringBuilder()
        for ((n, v) in items) sb.appendLine(if (v == 0) "• $n: جاهز" else "• $n: لسه")
        return sb.toString().trim()
    }

    private fun trimText(e: Elm327): String {
        val sb = StringBuilder()
        val pairs = listOf(0x06 to "قصير بنك1", 0x07 to "طويل بنك1", 0x08 to "قصير بنك2", 0x09 to "طويل بنك2")
        for ((p, n) in pairs) {
            val d = e.pid(p)
            if (d != null && d.isNotEmpty()) sb.appendLine("• $n: " + f(d[0] * 100.0 / 128.0 - 100.0, 1) + " %")
        }
        return sb.toString().ifBlank { "مش متاح على العربية دي" }.trim()
    }

    private fun o2Text(e: Elm327): String {
        val sb = StringBuilder()
        for (p in 0x14..0x1B) {
            val d = e.pid(p)
            if (d != null && d.size >= 2) sb.appendLine("• حساس ${p - 0x13}: " + f(d[0] / 200.0, 2) + " فولت")
        }
        return sb.toString().ifBlank { "مش متاح على العربية دي" }.trim()
    }

    private fun freezeText(e: Elm327): String {
        val b = e.hex(e.command("0200", 10000))
        if (b.isEmpty() || b[0] != 0x42) return "مفيش لحظة عطل مسجلة"
        val sb = StringBuilder()
        for (p in intArrayOf(0x04, 0x05, 0x0B, 0x0C, 0x0D, 0x0F, 0x11)) {
            val d = e.hex(e.command("02" + h2(p) + "00", 8000))
            if (d.size >= 4 && d[0] == 0x42) {
                sb.appendLine("• " + pidName(p) + ": " + quickFmt(p, d.drop(3)))
            }
        }
        return sb.toString().ifBlank { "مفيش بيانات" }.trim()
    }

    private fun liveSnapshot(e: Elm327): String {
        val sb = StringBuilder()
        for (p in intArrayOf(0x0C, 0x05, 0x0D, 0x04)) {
            val d = e.pid(p) ?: continue
            sb.appendLine("• " + pidName(p) + ": " + quickFmt(p, d))
        }
        return sb.toString().trim()
    }

    private fun pidName(p: Int): String = when (p) {
        0x04 -> "حمل الموتور"
        0x05 -> "حرارة المية"
        0x0B -> "ضغط المنفولد"
        0x0C -> "لفات الموتور"
        0x0D -> "السرعة"
        0x0F -> "حرارة هوا السحب"
        0x11 -> "موضع الخنق"
        else -> "PID " + h2(p)
    }

    private fun quickFmt(p: Int, d: List<Int>): String = when (p) {
        0x04 -> f(d[0] * 100.0 / 255.0, 1) + " %"
        0x05 -> "${d[0] - 40} °م"
        0x0B -> "${d[0]} كيلو باسكال"
        0x0C -> f((d[0] * 256 + d.getOrElse(1) { 0 }) / 4.0, 0) + " لفة/دقيقة"
        0x0D -> "${d[0]} كم/س"
        0x0F -> "${d[0] - 40} °م"
        0x11 -> f(d[0] * 100.0 / 255.0, 1) + " %"
        else -> d.joinToString(" ") { h2(it) }
    }

    private fun obdStandard(v: Int): String = when (v) {
        1 -> "OBD-II (CARB)"
        2 -> "OBD-II (EPA)"
        3 -> "OBD و OBD-II"
        4 -> "OBD-I"
        5 -> "OBD-II بدون تحكم في الانبعاثات"
        6 -> "EOBD"
        7 -> "EOBD و OBD-II"
        8 -> "EOBD و OBD"
        9 -> "EOBD و OBD و OBD-II"
        else -> "معيار رقم $v"
    }

    private fun pidsText(e: Elm327): String {
        val all = ArrayList<Int>()
        for (base in intArrayOf(0x00, 0x20, 0x40, 0x60)) all.addAll(e.supportedPids(base))
        if (all.isEmpty()) return "مش عارف أقرأ القائمة"
        return "العربية بتدعم ${all.size} قراءة:\n" + all.joinToString(", ") { h2(it) }
    }

    private fun odoText(e: Elm327): String {
        val sb = StringBuilder()
        val d = e.pid(0x31)
        if (d != null && d.size >= 2) sb.appendLine("• المسافة من آخر مسح أعطال: ${d[0] * 256 + d[1]} كم")
        val t = e.pid(0x1F)
        if (t != null && t.size >= 2) sb.appendLine("• زمن تشغيل الموتور: " + f((t[0] * 256 + t[1]) / 3600.0, 1) + " ساعة")
        sb.appendLine()
        sb.appendLine("محاولة قراءة العداد من الكنترول:")
        for (cmd in listOf("22F190", "22DD01", "21F1")) {
            e.command("ATSH 7E0", 2000)
            val resp = e.command(cmd, 6000)
            sb.appendLine("• $cmd → " + resp.ifBlank { "مفيش رد" })
        }
        e.command("ATSH 7DF", 2000)
        sb.appendLine()
        sb.append("لو كلهم «مفيش رد» أو «?» يبقى الكنترول مش بيسمح بقراءة العداد الكلي.")
        return sb.toString().trim()
    }

    private fun transmissionText(e: Elm327): String {
        val sb = StringBuilder()
        for (h in listOf("7E1", "7E2", "7E3")) {
            e.command("ATSH " + h, 2000)
            val r1 = e.command("0100", 6000)
            val r2 = e.command("22F187", 6000)
            sb.appendLine("• " + h + " → 0100: " + r1.ifBlank { "مفيش رد" } + " | 22F187: " + r2.ifBlank { "مفيش رد" })
        }
        e.command("ATSH 7DF", 2000)
        sb.appendLine()
        sb.append("لو كلهم «مفيش رد» يبقى كنترول الفتيس مش بيرد على الدنقل ده. القراءات اللي في الصفحة من كنترول الموتور.")
        return sb.toString().trim()
    }

    private fun rawBlock(e: Elm327, cmd: String): String {
        val r = e.command(cmd, 10000)
        return if (r.isBlank()) "مفيش رد — يعني العربية مش بتدعم الأمر ده" else "الرد الخام:\n$r"
    }

    private fun startLive() {
        stopLive()
        val e = elm ?: return
        liveJob = viewModelScope.launch {
            while (true) {
                val rows = withContext(Dispatchers.IO) {
                    val out = ArrayList<Pair<String, String>>()
                    for (p in intArrayOf(0x0C, 0x0D, 0x05, 0x04, 0x11)) {
                        val d = e.pid(p) ?: continue
                        out.add(pidName(p) to quickFmt(p, d))
                    }
                    out.add("فولت البطارية" to e.battery() + " فولت")
                    out
                }
                _liveRows.value = rows
                delay(700)
            }
        }
    }

    private fun stopLive() {
        liveJob?.cancel()
        liveJob = null
        _liveRows.value = emptyList()
    }

    private fun f(v: Double, d: Int): String = String.format(Locale.US, "%.${d}f", v)

    override fun onCleared() {
        stopLive()
        closeAll()
        super.onCleared()
    }
}
