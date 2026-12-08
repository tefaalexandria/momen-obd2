package com.tefaalexandria.arabeyti.obd

import android.bluetooth.BluetoothSocket
import java.io.Closeable

class Elm327(private val socket: BluetoothSocket, private val onLog: (String) -> Unit = {}) : Closeable {

    private val input = socket.inputStream
    private val output = socket.outputStream

    var protocolRaw: String = ""
        private set
    var protocolName: String = ""
        private set

    var lastRaw: String = ""
        private set
    var lastError: String = ""
        private set

    /** الإعدادات اللي نجحت، بتتخزن وتستخدم في كل مرة بعد كده */
    var winningSetup: List<String> = emptyList()
        private set

    private var headerOn = false

    private data class Attempt(val name: String, val setup: List<String>, val waitMs: Int)

    private val reset = listOf("ATD", "ATE0", "ATS0", "ATL0", "ATH0")

    fun init(preferred: List<String> = emptyList()) {
        onLog("=== تهيئة ===")
        val z = command("ATZ", 5000)
        if (z.isBlank() && lastRaw.isBlank()) {
            lastError = "السوكيت اتفتح بس الدنقل مش بيرد على ATZ"
            throw IllegalStateException(lastError + ". اقفل الدنقل من الكهربا وشغله تاني وجرّب.")
        }
        for (c in listOf("ATE0", "ATL0", "ATS0", "ATH0")) command(c, 2000)

        val attempts = ArrayList<Attempt>()
        if (preferred.isNotEmpty()) {
            attempts.add(Attempt("الإعداد اللي نجح قبل كده", preferred, 25000))
        }
        attempts.add(
            Attempt(
                "ATSP5 + ATIB 10",
                listOf("ATSP5", "ATIB 10", "ATKW0", "ATST 64", "ATAL"),
                25000
            )
        )
        attempts.add(
            Attempt(
                "ATSP5 + ATIB 10 + عنوان ECU 81 10 F1",
                listOf("ATSP5", "ATIB 10", "ATKW0", "ATST 64", "ATAL", "ATSH 81 10 F1"),
                25000
            )
        )
        attempts.add(
            Attempt(
                "ATSP5 افتراضي",
                listOf("ATSP5", "ATKW0", "ATST 64", "ATAL"),
                25000
            )
        )
        attempts.add(
            Attempt(
                "ATSP5 + ترويسة ظاهرة ATH1",
                listOf("ATSP5", "ATIB 10", "ATH1", "ATST 64", "ATAL", "ATSH 81 10 F1"),
                20000
            )
        )
        attempts.add(
            Attempt(
                "ATSP5 + ATIB 96 + عنوان ECU",
                listOf("ATSP5", "ATIB 96", "ATKW0", "ATST 64", "ATAL", "ATSH 81 10 F1"),
                20000
            )
        )
        attempts.add(
            Attempt(
                "ATSP5 + ATIIA 13",
                listOf("ATSP5", "ATIB 10", "ATKW0", "ATST 64", "ATAL", "ATSH 81 10 F1", "ATIIA 13"),
                20000
            )
        )
        attempts.add(
            Attempt(
                "ATSP4 (KWP slow init)",
                listOf("ATSP4", "ATKW0", "ATST 64", "ATAL"),
                20000
            )
        )
        attempts.add(
            Attempt(
                "ATSP3 (ISO 9141)",
                listOf("ATSP3", "ATKW0", "ATST 64", "ATAL"),
                20000
            )
        )
        attempts.add(Attempt("ATSP0 (تلقائي)", listOf("ATSP0"), 25000))
        attempts.add(Attempt("ATSP6 (CAN 11/500)", listOf("ATSP6"), 12000))
        attempts.add(Attempt("ATSP7 (CAN 29/500)", listOf("ATSP7"), 12000))

        val trail = ArrayList<String>()
        var connected = false
        val overallEnd = System.currentTimeMillis() + 260_000

        for (a in attempts) {
            if (System.currentTimeMillis() > overallEnd) {
                onLog("--- خلص الوقت المسموح للتجربة")
                break
            }
            onLog("--- محاولة: " + a.name)
            headerOn = a.setup.any { it.equals("ATH1", true) }
            for (c in reset + a.setup) command(c, 2500)
            val dpn = command("ATDPN", 5000)
            protocolRaw = dpn.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: ""
            protocolName = protocolNameOf(protocolRaw)

            var got = false
            val replies = ArrayList<String>()
            // 010C الأول لأن اللي بيشتغل على اللانوس بيرد عليه حتى لو 0100 بيرجع NO DATA
            val pids = listOf(0x0C to a.waitMs, 0x00 to 8000, 0x0D to 6000, 0x05 to 6000)
            for ((pid, wait) in pids) {
                val resp = command("01" + h2(pid), wait)
                val literal = lastRaw.replace('\r', ' ').replace('\n', ' ').trim().ifEmpty { "(مفيش رد)" }
                val ok = payloadOf(resp, 0x41, pid) != null
                replies.add(h2(pid) + (if (ok) " ✓ → " else " ✗ → ") + literal.take(120))
                if (ok) {
                    got = true
                    break
                }
            }
            trail.add("• " + a.name + " [" + protocolRaw + "]: " + replies.joinToString("  |  "))
            if (got) {
                connected = true
                winningSetup = a.setup.filter { !it.equals("ATH1", true) }
                if (headerOn) {
                    onLog("--- المحاولة نجحت بترويسة ظاهرة، برجع أخفيها")
                    command("ATH0", 2000)
                    headerOn = false
                    val again = command("010C", 8000)
                    if (payloadOf(again, 0x41, 0x0C) == null) {
                        onLog("--- الرد اتوه بعد إخفاء الترويسة، هرجع الترويسة")
                        command("ATH1", 2000)
                        headerOn = true
                    }
                }
                break
            }
        }

        if (connected) {
            onLog("=== نجح: " + protocolName + " — " + protocolRaw)
            return
        }

        lastError = "الدنقل شايف العربية بس مش قادر يقرا منها"
        throw IllegalStateException(
            lastError + ".\n\nآخر رد من الدنقل في كل محاولة:\n" + trail.joinToString("\n") +
                "\n\nاتأكد إن الكونتاكت مفتوح، واقفل Car Scanner أو أي برنامج تاني على الدنقل، وجرّب تاني. ولو فشل تاني اضغط «سجل الاتصال» وانسخ التفاصيل."
        )
    }

    private fun ts(): String =
        java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US).format(java.util.Date())

    private fun hexOf(raw: String): String {
        val b = raw.toByteArray(Charsets.ISO_8859_1)
        if (b.isEmpty()) return ""
        return b.joinToString(" ") { String.format("%02X", it) }
    }

    fun command(cmd: String, timeoutMs: Int = 6000): String {
        onLog(ts() + "  >> " + cmd)
        try {
            output.write((cmd + "\r\n").toByteArray(Charsets.US_ASCII))
            output.flush()
        } catch (t: Throwable) {
            onLog(ts() + "  !! فشل الإرسال: " + (t.message ?: t.javaClass.simpleName))
            throw IllegalStateException("الدنقل فصل أثناء الإرسال")
        }
        val raw = readUntilPrompt(timeoutMs)
        lastRaw = raw
        val shown = raw.replace('\r', ' ').replace('\n', ' ').trim()
        onLog(ts() + "  << " + (if (shown.isEmpty()) "(مفيش رد)" else shown.take(400)))
        val hx = hexOf(raw)
        if (hx.isNotEmpty()) onLog("        hex: " + hx.take(400))
        return clean(raw, cmd)
    }

    private fun readUntilPrompt(timeoutMs: Int): String {
        val sb = StringBuilder()
        val buf = ByteArray(1024)
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            val avail = try {
                input.available()
            } catch (t: Throwable) {
                throw IllegalStateException("الدنقل فصل")
            }
            if (avail > 0) {
                val n = input.read(buf, 0, minOf(avail, buf.size))
                if (n > 0) sb.append(String(buf, 0, n, Charsets.US_ASCII))
                if (sb.contains('>')) break
            } else {
                Thread.sleep(12)
            }
        }
        return sb.toString()
    }

    private val noise = listOf(
        "BUS INIT: OK",
        "BUS INIT: ERROR",
        "BUS INIT:",
        "SEARCHING...",
        "SEARCHING",
        "NO DATA",
        "STOPPED",
        "BUFFER FULL",
        "ERROR",
        "OK"
    )

    /** شيل «BUS INIT: OK» و«SEARCHING...» و«NO DATA» والصدى قبل أي تحليل */
    private fun stripNoise(line0: String): String {
        var l = line0.trim().removePrefix(">").trim()
        var again = true
        while (again) {
            again = false
            for (p in noise) {
                if (l.length >= p.length && l.substring(0, p.length).equals(p, true)) {
                    l = l.substring(p.length).trim()
                    if (l.startsWith(":")) l = l.substring(1).trim()
                    again = true
                }
            }
        }
        return l
    }

    private fun clean(raw: String, cmd: String): String {
        val out = ArrayList<String>()
        for (piece in raw.split('\r', '\n')) {
            val l = stripNoise(piece)
            if (l.isEmpty()) continue
            if (l.equals(cmd, true)) continue
            val up = l.uppercase()
            if (up.startsWith("ELM327") || up.startsWith("ELM 327")) continue
            out.add(l)
        }
        return out.joinToString("\n")
    }

    fun hex(text: String): List<Int> {
        val out = ArrayList<Int>()
        for (line in text.split('\n')) {
            var l = stripNoise(line).uppercase()
            if (l.isEmpty() || l == "?") continue
            l = l.replace(Regex("^[0-9A-F]{1,2}:"), "").trim()
            if (!Regex("^[0-9A-F\\s]+$").matches(l)) continue
            val compact = l.replace(Regex("\\s+"), "")
            if (compact.length % 2 != 0) continue
            var i = 0
            while (i + 1 < compact.length) {
                out.add(compact.substring(i, i + 2).toInt(16))
                i += 2
            }
        }
        return out
    }

    /**
     * بتدور على الرد الصح (mode + pid) وسط اللي رجع، وبتشيل الترويسة والـ checksum لو الترويسة ظاهرة.
     */
    private fun payloadOf(resp: String, mode: Int, pid: Int): List<Int>? {
        val b = hex(resp)
        var i = 0
        while (i + 1 < b.size) {
            if (b[i] == mode && b[i + 1] == pid) {
                var end = b.size
                if (headerOn && i >= 3) end -= 1
                if (end <= i + 2) return emptyList()
                return b.subList(i + 2, end)
            }
            i++
        }
        return null
    }

    fun pid(pid: Int): List<Int>? = payloadOf(command("01" + h2(pid), 8000), 0x41, pid)

    fun dtcs(mode: Int): List<Int> {
        val b = hex(command(h2(mode), 14000))
        val idx = b.indexOfFirst { it == 0x40 + mode }
        if (idx < 0 || idx + 1 >= b.size) return emptyList()
        var end = b.size
        if (headerOn && idx >= 3) end -= 1
        if (end <= idx + 2) return emptyList()
        var body = b.subList(idx + 2, end)
        if (body.size % 2 != 0) body = body.subList(0, body.size - 1)
        val out = ArrayList<Int>()
        var i = 0
        while (i + 1 < body.size) {
            val c = (body[i] shl 8) or body[i + 1]
            if (c != 0) out.add(c)
            i += 2
        }
        return out.distinct()
    }

    fun status(): Pair<Boolean, Int>? {
        val d = pid(0x01) ?: return null
        if (d.isEmpty()) return null
        val a = d[0]
        return Pair((a and 0x80) != 0, a and 0x7F)
    }

    fun monitorBytes(): List<Int>? = pid(0x01)?.drop(1)?.take(3)
    fun monitorBytesThisDrive(): List<Int>? = pid(0x41)?.take(4)

    fun infoText(pid: Int): String? {
        val d = payloadOf(command("09" + h2(pid), 14000), 0x49, pid) ?: return null
        val s = d.filter { it in 0x20..0x7E }.map { it.toChar() }.joinToString("").trim()
        return s.ifBlank { null }
    }

    fun vin(): String? {
        val d = payloadOf(command("0902", 14000), 0x49, 0x02) ?: return null
        val s = d.filter { it in 0x30..0x39 || it in 0x41..0x5A }.map { it.toChar() }.joinToString("")
        return if (s.length >= 11) s.take(17) else null
    }

    fun battery(): String {
        val r = command("ATRV", 3000)
        return r.lineSequence().firstOrNull { line -> line.any { it.isDigit() } }?.trim() ?: "?"
    }

    fun clearDtcs(): Boolean {
        val b = hex(command("04", 12000))
        return b.any { it == 0x44 }
    }

    fun supportedPids(base: Int): List<Int> {
        val d = pid(base) ?: return emptyList()
        if (d.size < 4) return emptyList()
        val out = ArrayList<Int>()
        for (i in 0 until 32) {
            val byte = d[i / 8]
            val bit = 7 - (i % 8)
            if ((byte shr bit) and 1 == 1) out.add(base + i + 1)
        }
        return out
    }

    fun hasMode(mode: Int, extra: String = ""): Boolean {
        val b = hex(command(h2(mode) + extra, 14000))
        return b.any { it == 0x40 + mode }
    }

    override fun close() {
        try {
            socket.close()
        } catch (_: Throwable) {
        }
    }
}

fun h2(v: Int): String = String.format("%02X", v)

fun protocolNameOf(raw: String): String {
    val t = raw.trim()
    if (t.isEmpty()) return "مش معروف"
    val auto = t.length > 1 && t[0].uppercaseChar() == 'A'
    val n = t.last().uppercaseChar()
    val base = when (n) {
        '1' -> "J1850 PWM"
        '2' -> "J1850 VPW"
        '3' -> "ISO 9141-2 (K-line)"
        '4' -> "ISO 14230-4 KWP بطيء (K-line)"
        '5' -> "ISO 14230-4 KWP سريع (K-line)"
        '6' -> "ISO 15765-4 CAN 11-bit 500k"
        '7' -> "ISO 15765-4 CAN 29-bit 500k"
        '8' -> "ISO 15765-4 CAN 11-bit 250k"
        '9' -> "ISO 15765-4 CAN 29-bit 250k"
        'A' -> "SAE J1939"
        'B' -> "CAN مخصص 1"
        'C' -> "CAN مخصص 2"
        else -> "مش معروف"
    }
    return if (auto) "$base — اتحدد أوتوماتيك" else base
}
