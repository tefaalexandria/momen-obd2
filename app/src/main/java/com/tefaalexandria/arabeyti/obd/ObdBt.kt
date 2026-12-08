package com.tefaalexandria.arabeyti.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import kotlinx.coroutines.delay
import java.util.UUID

object ObdBt {
    private val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private val HINTS = listOf("obd", "elm", "v-link", "vlink", "techzone", "konnwei", "vgate", "vscan", "icar", "obdii")

    fun adapter(ctx: Context): BluetoothAdapter? =
        (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private fun looksLikeDongle(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        val n = name.lowercase()
        return HINTS.any { n.contains(it) }
    }

    @SuppressLint("MissingPermission")
    suspend fun findDevice(ctx: Context, adapter: BluetoothAdapter, onStep: (String) -> Unit): BluetoothDevice? {
        val bonded = try {
            adapter.bondedDevices
        } catch (t: Throwable) {
            null
        }
        bonded?.firstOrNull { looksLikeDongle(it.name) }?.let { return it }
        onStep("بيدور على الدنقل")
        val found = discover(ctx, adapter, 15000L)
        if (found == null) return null
        if (found.bondState != BluetoothDevice.BOND_BONDED) {
            onStep("بيقترن بالدنقل")
            if (!ensureBond(ctx, found)) return null
        }
        return found
    }

    @SuppressLint("MissingPermission")
    suspend fun scan(ctx: Context, adapter: BluetoothAdapter, timeoutMs: Long, onFound: (BluetoothDevice) -> Unit) {
        val seen = HashSet<String>()
        val receiver = object : BroadcastReceiver() {
            @SuppressLint("MissingPermission")
            override fun onReceive(c: Context?, intent: Intent?) {
                if (intent?.action != BluetoothDevice.ACTION_FOUND) return
                val d = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
                if (seen.add(d.address)) {
                    try {
                        onFound(d)
                    } catch (_: Throwable) {
                    }
                }
            }
        }
        val filter = IntentFilter(BluetoothDevice.ACTION_FOUND)
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            ctx.registerReceiver(receiver, filter)
        }
        try {
            try {
                adapter.cancelDiscovery()
            } catch (_: Throwable) {
            }
            if (!adapter.startDiscovery()) {
                // discovery refused; caller still has bonded devices
            }
            val end = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < end) {
                delay(300)
            }
        } finally {
            try {
                adapter.cancelDiscovery()
            } catch (_: Throwable) {
            }
            try {
                ctx.unregisterReceiver(receiver)
            } catch (_: Throwable) {
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun discover(ctx: Context, adapter: BluetoothAdapter, timeoutMs: Long): BluetoothDevice? {
        var found: BluetoothDevice? = null
        val receiver = object : BroadcastReceiver() {
            @SuppressLint("MissingPermission")
            override fun onReceive(c: Context?, intent: Intent?) {
                if (intent?.action != BluetoothDevice.ACTION_FOUND) return
                val d = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                if (d != null && looksLikeDongle(d.name) && found == null) found = d
            }
        }
        val filter = IntentFilter(BluetoothDevice.ACTION_FOUND)
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            ctx.registerReceiver(receiver, filter)
        }
        try {
            if (!adapter.isDiscovering) adapter.startDiscovery()
            val end = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < end) {
                if (found != null) return found
                delay(300)
            }
            return found
        } finally {
            try {
                adapter.cancelDiscovery()
            } catch (_: Throwable) {
            }
            try {
                ctx.unregisterReceiver(receiver)
            } catch (_: Throwable) {
            }
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun ensureBond(ctx: Context, device: BluetoothDevice, onStep: (String) -> Unit = {}): Boolean {
        if (device.bondState == BluetoothDevice.BOND_BONDED) return true
        var state = device.bondState
        var sawBonding = false
        val startedAt = System.currentTimeMillis()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                if (intent?.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) return
                val d = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
                if (d.address != device.address) return
                val st = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                if (st == BluetoothDevice.BOND_BONDING) sawBonding = true
                if (st != BluetoothDevice.ERROR) state = st
            }
        }
        val filter = IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            ctx.registerReceiver(receiver, filter)
        }
        try {
            onStep("بيطلب اقتران… لو الموبايل طلب باسورد جرّب 1234 أو 0000 أو 6789")
            val requested = try {
                device.createBond()
            } catch (t: Throwable) {
                false
            }
            if (!requested && device.bondState != BluetoothDevice.BOND_BONDING && device.bondState != BluetoothDevice.BOND_BONDED) {
                return false
            }
            val end = System.currentTimeMillis() + 60000
            while (System.currentTimeMillis() < end) {
                if (state == BluetoothDevice.BOND_BONDED) return true
                if (!sawBonding && state == BluetoothDevice.BOND_NONE && System.currentTimeMillis() - startedAt > 8000) {
                    return false
                }
                if (sawBonding && state == BluetoothDevice.BOND_NONE) {
                    delay(1500)
                    if (device.bondState == BluetoothDevice.BOND_NONE) return false
                }
                delay(300)
            }
            return device.bondState == BluetoothDevice.BOND_BONDED
        } finally {
            try {
                ctx.unregisterReceiver(receiver)
            } catch (_: Throwable) {
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun openSocket(device: BluetoothDevice, onStep: (String) -> Unit = {}): BluetoothSocket {
        var last: Throwable? = null
        onStep("بيفتح الاتصال (SPP)…")
        try {
            val s = device.createRfcommSocketToServiceRecord(SPP)
            s.connect()
            Thread.sleep(400)
            return s
        } catch (t: Throwable) {
            last = t
        }
        for (ch in 1..30) {
            onStep("بيجرب قناة " + ch + "…")
            try {
                val m = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                val s = m.invoke(device, ch) as BluetoothSocket
                s.connect()
                Thread.sleep(400)
                return s
            } catch (t: Throwable) {
                last = t
            }
        }
        throw IllegalStateException(reasonOf(last), last)
    }

    private fun reasonOf(t: Throwable?): String {
        var e = t
        while (e is java.lang.reflect.InvocationTargetException && e.cause != null) e = e.cause
        return when (e) {
            null -> "مش عارف يفتح الاتصال بالدنقل"
            is SecurityException -> "الموبايل رفض الاتصال بالدنقل (صلاحيات)"
            is java.net.SocketTimeoutException -> "انتهت المهلة قبل ما الدنقل يرد"
            is java.io.IOException -> "الاتصال اتقفل أو الدنقل مش مستجيب" + (e.message?.let { ": $it" } ?: "")
            else -> "فشل الاتصال: " + (e.message ?: e.javaClass.simpleName)
        }
    }
}
