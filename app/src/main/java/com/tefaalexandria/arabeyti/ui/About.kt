package com.tefaalexandria.arabeyti.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.tefaalexandria.arabeyti.UpdateChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val version = remember { UpdateChecker.versionLabel(ctx) }
    var error by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("عن التطبيق", fontWeight = FontWeight.Bold) },
            actions = { TextButton(onClick = onBack) { Text("رجوع") } }
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("Momen OBD2", fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text("الإصدار " + version, fontSize = 15.sp, color = Color.Gray)
            Spacer(Modifier.height(24.dp))
            Button(
                enabled = !busy,
                onClick = {
                    error = null
                    status = "بيدوّر على تحديث…"
                    busy = true
                    scope.launch {
                        val rel = withContext(Dispatchers.IO) { UpdateChecker.latestRelease() }
                        if (rel == null) {
                            busy = false
                            status = ""
                            error = "مش قادر أتأكد من التحديث. اتأكد من الإنترنت وجرّب تاني."
                            return@launch
                        }
                        if (!UpdateChecker.isNewer(rel.tag, UpdateChecker.versionName(ctx))) {
                            busy = false
                            status = "انت على آخر إصدار (" + rel.version + ")."
                            return@launch
                        }
                        status = "فيه إصدار أحدث: " + rel.version + " — بنزّل…"
                        val file = withContext(Dispatchers.IO) {
                            UpdateChecker.downloadApk(ctx, rel) { pct -> status = "بنزّل التحديث… " + pct + "%" }
                        }
                        busy = false
                        if (file == null) {
                            status = ""
                            error = "مش قادر أنزّل التحديث دلوقتي، أو الملف مش مطابق للبصمة. جرّب تاني بعدين."
                        } else {
                            status = "التنزيل خلص. كمّل من نافذة التثبيت."
                            UpdateChecker.installApk(ctx, file)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (busy) "بيدوّر..." else "ابحث عن تحديث") }
            if (status.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(status, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
            }
            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "الزرار بينزّل التحديث من جيت هاب ويتأكد من بصمته قبل ما يفتح مثبّت أندرويد.",
                fontSize = 11.sp,
                color = Color.Gray,
                textAlign = TextAlign.Center
            )
        }
    }
}
