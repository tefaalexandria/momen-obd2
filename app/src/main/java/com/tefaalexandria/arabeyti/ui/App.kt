package com.tefaalexandria.arabeyti.ui

import kotlinx.coroutines.launch
import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tefaalexandria.arabeyti.BtnState
import com.tefaalexandria.arabeyti.CarProfile
import com.tefaalexandria.arabeyti.Conn
import com.tefaalexandria.arabeyti.DevItem
import com.tefaalexandria.arabeyti.MainViewModel
import com.tefaalexandria.arabeyti.Msg
import com.tefaalexandria.arabeyti.obd.Act
import com.tefaalexandria.arabeyti.obd.Btn
import com.tefaalexandria.arabeyti.obd.DASHBOARD

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(vm: MainViewModel = viewModel()) {
    val conn by vm.conn.collectAsState()
    val busy by vm.busy.collectAsState()
    val states by vm.states.collectAsState()
    val msg by vm.msg.collectAsState()
    val liveRows by vm.liveRows.collectAsState()
    val liveOpen by vm.liveOpen.collectAsState()
    val gaugesOpen by vm.gaugesOpen.collectAsState()
    val cars by vm.cars.collectAsState()
    val devices by vm.devices.collectAsState()
    val scanning by vm.scanning.collectAsState()
    val pickerOpen by vm.pickerOpen.collectAsState()
    val lastDev by vm.lastDevice.collectAsState()
    val updateTag by vm.updateTag.collectAsState()

    val context = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var confirmClear by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<CarProfile?>(null) }
    var crashText by remember { mutableStateOf<String?>(null) }
    var aboutOpen by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        crashText = com.tefaalexandria.arabeyti.CrashHandler.take(context)
        vm.checkUpdate(com.tefaalexandria.arabeyti.UpdateChecker.versionName(context))
    }

    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val act = pending
        pending = null
        if (res.values.all { it }) act?.invoke()
        else vm.note("محتاج إذن البلوتوث", "من غير إذن البلوتوث البرنامج مش هيقدر يتكلم مع الدنقل. من الإعدادات: التطبيقات > Momen OBD2 > الأذونات > الأجهزة القريبة.")
    }
    val enableBt = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val act = pending
        pending = null
        if (r.resultCode == android.app.Activity.RESULT_OK) act?.invoke()
        else vm.note("البلوتوث مقفول", "البرنامج محتاج البلوتوث شغال عشان يوصل للدنقل.")
    }
    val ready: (() -> Unit) -> Unit = { action ->
        pending = action
        startConnect(context, vm, perms, enableBt) {
            pending = null
            action()
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Momen OBD2", fontWeight = FontWeight.Bold) },
            actions = { TextButton(onClick = { aboutOpen = true }) { Text("عن التطبيق") } }
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            StatusCard(
                conn, busy, lastDev,
                onConnect = { ready { vm.connectLast() } },
                onPick = { ready { vm.openPicker() } },
                onDisconnect = vm::disconnect
            )

            val general = tab == cars.size
            val currentCar = if (general) null else cars.getOrNull(tab)
            CarTabs(cars, tab, onSelect = { tab = it }, onEdit = { editing = it }, onAdd = { vm.addCar(); tab = cars.size })
            if (currentCar != null) {
                Text(
                    "متوقع: " + currentCar.expected + (if (currentCar.notes.isNotBlank()) " — " + currentCar.notes else ""),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            } else {
                Text(
                    "صفحة عامة: بتشتغل مع أي عربية بتتكلم OBD2.",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }

            val connected = conn is Conn.Ready
            val groups = DASHBOARD.groupBy { it.group }
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                for ((group, items) in groups) {
                    item(span = { GridItemSpan(2) }) {
                        Text(group, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    items(items.size) { i ->
                        val b = items[i]
                        val st = states[b.act]
                        DashButton(b, st, enabled = connected && !busy) {
                            if (b.act == Act.DTC_CLEAR) confirmClear = true
                            else if (b.act == Act.GAUGES) vm.openGauges(true)
                            else vm.run(b.act)
                        }
                    }
                }
            }
        }
    }

    if (gaugesOpen) GaugeScreen(vm)

    if (aboutOpen) AboutScreen(onBack = { aboutOpen = false })

    updateTag?.let { tag ->
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val progress = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(-1) }
        val failed = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { vm.dismissUpdate() },
            title = { Text("فيه تحديث جديد") },
            text = {
                Text(
                    when {
                        progress.value >= 0 -> "بنزّل التحديث… ${progress.value}%"
                        failed.value -> "مش قادر أنزّل التحديث دلوقتي، أو الملف مش مطابق للبصمة. جرّب تاني بعدين."
                        else -> "نزلت نسخة " + tag.removePrefix("v") + ". التطبيق هينزّل الملف ويتأكد من بصمته قبل التثبيت."
                    }
                )
            },
            confirmButton = {
                TextButton(enabled = progress.value < 0, onClick = {
                    val ctx = context
                    failed.value = false
                    progress.value = 0
                    scope.launch {
                        val file = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            val r = com.tefaalexandria.arabeyti.UpdateChecker.latestRelease()
                            if (r == null) null
                            else com.tefaalexandria.arabeyti.UpdateChecker.downloadApk(ctx, r) { p -> progress.value = p }
                        }
                        progress.value = -1
                        if (file != null) {
                            vm.dismissUpdate()
                            if (!com.tefaalexandria.arabeyti.UpdateChecker.installApk(ctx, file)) {
                                com.tefaalexandria.arabeyti.UpdateChecker.openReleases(ctx)
                            }
                        } else failed.value = true
                    }
                }) { Text("تحميل") }
            },
            dismissButton = { TextButton(onClick = { vm.dismissUpdate() }) { Text("بعدين") } }
        )
    }

    msg?.let { m -> MsgDialog(m, vm::dismissMsg) }

    crashText?.let { trace ->
        MsgDialog(Msg("التطبيق قفل المرة اللي فاتت", trace), onDismiss = { crashText = null })
    }

    if (liveOpen) {
        AlertDialog(
            onDismissRequest = { vm.openLive(false) },
            confirmButton = { TextButton(onClick = { vm.openLive(false) }) { Text("قفل") } },
            title = { Text("بيانات حية") },
            text = {
                Column {
                    if (liveRows.isEmpty()) Text("بيقرأ…")
                    liveRows.forEach { (k, v) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(k)
                            Text(v, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("تمسح الأعطال؟") },
            text = { Text("المسح بيطفي لمبة الموتور ويصفّر الجاهزية. لو السبب لسه موجود العطل هيرجع.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    vm.run(Act.DTC_CLEAR)
                }) { Text("امسح") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("إلغاء") } }
        )
    }

    if (pickerOpen) {
        AlertDialog(
            onDismissRequest = { vm.closePicker() },
            confirmButton = { TextButton(onClick = { vm.startScan() }) { Text("إعادة البحث") } },
            dismissButton = { TextButton(onClick = { vm.closePicker() }) { Text("إلغاء") } },
            title = { Text("اختار الدنقل") },
            text = {
                Column {
                    if (scanning) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.width(18.dp), strokeWidth = 2.dp)
                            Text("  بيدور…", fontSize = 13.sp)
                        }
                    }
                    if (devices.isEmpty() && !scanning) {
                        Text("مفيش أجهزة ظهرت. اتأكد إن الدنقل في العربية والكونتاكت مفتوح.", fontSize = 13.sp)
                    }
                    devices.forEach { d ->
                        TextButton(onClick = { vm.connectTo(d.address, d.name) }, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(d.name, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(d.address, fontSize = 11.sp, color = Color.Gray)
                            }
                        }
                    }
                }
            }
        )
    }

    editing?.let { car -> EditCarDialog(car, onSave = { vm.saveCar(it); editing = null }, onDismiss = { editing = null }) }
}

private fun startConnect(
    context: Context,
    vm: MainViewModel,
    perms: androidx.activity.result.ActivityResultLauncher<Array<String>>,
    enableBt: androidx.activity.result.ActivityResultLauncher<Intent>? = null,
    action: () -> Unit = {}
) {
    val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    val adapter = bm?.adapter
    if (adapter == null) {
        vm.note("مفيش بلوتوث", "الجهاز ده مش فيه بلوتوث")
        return
    }
    val needed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    val missing = needed.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
    if (missing.isNotEmpty()) {
        perms.launch(missing.toTypedArray())
        return
    }
    val on = try {
        adapter.isEnabled
    } catch (t: Throwable) {
        vm.note("مشكلة صلاحيات", "البرنامج مش قادر يقرأ حالة البلوتوث. اقفل التطبيق وافتحه ووافق على إذن البلوتوث.")
        return
    }
    if (!on) {
        try {
            enableBt?.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        } catch (t: Throwable) {
            vm.note("البلوتوث مقفول", "شغّل البلوتوث من إعدادات الموبايل وجرّب تاني.")
        }
        return
    }
    action()
}

@Composable
private fun StatusCard(
    conn: Conn,
    busy: Boolean,
    last: DevItem?,
    onConnect: () -> Unit,
    onPick: () -> Unit,
    onDisconnect: () -> Unit
) {
    Card(Modifier.fillMaxWidth().padding(12.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val (title, color) = when (conn) {
                    is Conn.Idle -> "مش متصل" to Color(0xFF8A6D00)
                    is Conn.Working -> conn.text to MaterialTheme.colorScheme.primary
                    is Conn.Ready -> "متصل — " + conn.name to Color(0xFF1B7F3B)
                    is Conn.Failed -> conn.text to MaterialTheme.colorScheme.error
                }
                Text(title, color = color, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (busy) CircularProgressIndicator(Modifier.width(20.dp), strokeWidth = 2.dp)
            }
            if (last != null && conn !is Conn.Ready) {
                Text("آخر دنقل: " + last.name, fontSize = 11.sp, color = Color.Gray, modifier = Modifier.padding(top = 4.dp))
            }
            Row(Modifier.padding(top = 8.dp)) {
                if (conn is Conn.Ready) {
                    OutlinedButton(onClick = onDisconnect, modifier = Modifier.fillMaxWidth()) { Text("قطع الاتصال") }
                } else {
                    Button(onClick = onConnect, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Text(if (last != null) "اتصال" else "اتصال بالدنقل")
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = onPick, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Text("اختار دنقل")
                    }
                }
            }
        }
    }
}

@Composable
private fun CarTabs(cars: List<CarProfile>, selected: Int, onSelect: (Int) -> Unit, onEdit: (CarProfile) -> Unit, onAdd: () -> Unit) {
    val titles = cars.map { it.name } + "كل العربيات"
    ScrollableTabRow(selectedTabIndex = selected, edgePadding = 8.dp) {
        titles.forEachIndexed { i, t ->
            Tab(selected = i == selected, onClick = { onSelect(i) }, text = { Text(t, fontSize = 13.sp) })
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = {
            if (selected < cars.size) onEdit(cars[selected]) else onAdd()
        }) {
            Text(if (selected < cars.size) "تعديل بيانات العربية" else "إضافة عربية", fontSize = 12.sp)
        }
    }
}

@Composable
private fun DashButton(b: Btn, st: BtnState?, enabled: Boolean, onClick: () -> Unit) {
    val ok = st?.ok
    val reason = st?.reason ?: ""
    val color = when (ok) {
        true -> Color(0xFF1B7F3B)
        false -> MaterialTheme.colorScheme.error
        else -> Color(0xFF8A6D00)
    }
    OutlinedButton(
        onClick = onClick,
        enabled = enabled && ok != false,
        modifier = Modifier.fillMaxWidth().heightIn(min = 62.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(b.label, fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            if (reason.isNotBlank()) Text(reason, fontSize = 10.sp, color = color, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun MsgDialog(m: Msg, onDismiss: () -> Unit) {
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("تمام") } },
        dismissButton = {
            TextButton(onClick = {
                clip.setText(androidx.compose.ui.text.AnnotatedString(m.title + "\n" + m.body))
            }) { Text("انسخ التفاصيل") }
        },
        title = { Text(m.title) },
        text = { Text(m.body) }
    )
}

@Composable
private fun EditCarDialog(car: CarProfile, onSave: (CarProfile) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(car.name) }
    var expected by remember { mutableStateOf(car.expected) }
    var notes by remember { mutableStateOf(car.notes) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("بيانات العربية") },
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("اسم العربية") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = expected, onValueChange = { expected = it }, label = { Text("البروتوكول المتوقع") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("ملاحظات") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = { onSave(car.copy(name = name, expected = expected, notes = notes)) }) { Text("حفظ") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}
