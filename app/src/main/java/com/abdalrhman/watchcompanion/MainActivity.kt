package com.abdalrhman.watchcompanion

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

class MainActivity : ComponentActivity() {

    private val runtimeGranted = mutableStateOf(false)
    private val callGranted = mutableStateOf(false)
    private val listenerEnabled = mutableStateOf(false)
    private val hcStatus = mutableStateOf(HcStatus.NOT_INSTALLED)

    private val runtimePermissions: Array<String> = buildList {
        if (Build.VERSION.SDK_INT >= 29) add(Manifest.permission.ACTIVITY_RECOGNITION)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        add(Manifest.permission.ANSWER_PHONE_CALLS)
    }.toTypedArray()

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            refreshPermissions()
        }

    private val healthLauncher =
        registerForActivityResult(PermissionController.createRequestPermissionResultContract()) {
            refreshPermissions()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Tracker.init(this)
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    Surface(Modifier.fillMaxSize()) { Screen() }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissions()
    }

    private fun refreshPermissions() {
        runtimeGranted.value = runtimePermissions.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
        callGranted.value = CallController.hasPermission(this)
        listenerEnabled.value = WhatsAppListenerService.isEnabled(this)
        lifecycleScope.launch {
            val hc = Tracker.healthConnect
            hcStatus.value = when {
                !hc.isAvailable() -> HcStatus.NOT_INSTALLED
                hc.hasPermissions() -> HcStatus.CONNECTED
                else -> HcStatus.NEEDS_PERMISSION
            }
        }
    }

    private fun openHealthConnectInstall() {
        val uri = Uri.parse("market://details?id=com.google.android.apps.healthdata")
        startActivity(Intent(Intent.ACTION_VIEW, uri))
    }

    @Composable
    private fun Screen() {
        val state by Tracker.state.collectAsState()
        val runtimeOk by runtimeGranted
        val callOk by callGranted
        val hc by hcStatus

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("مرافق الساعة", fontSize = 22.sp, fontWeight = FontWeight.Bold)

            // ---- الخطوات ----
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("خطوات النهارده")
                    Text("${state.stepsToday}", fontSize = 56.sp, fontWeight = FontWeight.Bold)
                    if (state.pendingSteps > 0) {
                        Text("${state.pendingSteps} خطوة بتتأكد...", fontSize = 13.sp)
                    }
                    Spacer(Modifier.size(8.dp))
                    Text(
                        if (!state.running) "التتبع واقف"
                        else if (state.inVehicle) "راكب عربية: العدّ واقف"
                        else "العدّ شغال",
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text("خطوات اتشالت (ركوب وهزّات): ${state.rejectedToday}", fontSize = 13.sp)
                }
            }

            // ---- الصلاحيات والتشغيل ----
            if (!runtimeOk) {
                Section("الصلاحيات", "محتاج صلاحية النشاط البدني عشان يعرف إمتى انت راكب، والإشعارات، والتحكم في المكالمات.") {
                    Button(onClick = { permissionLauncher.launch(runtimePermissions) }) {
                        Text("إدّي الصلاحيات")
                    }
                }
            }

            Section("التتبع", "شغّله مرة واحدة، وهيفضل شغال في الخلفية وبعد ريستارت الموبايل.") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = StepTrackingService.hasActivityPermission(this@MainActivity) && !state.running,
                        onClick = { StepTrackingService.start(this@MainActivity) },
                    ) { Text("شغّل") }
                    OutlinedButton(
                        enabled = state.running,
                        onClick = { StepTrackingService.stop(this@MainActivity) },
                    ) { Text("وقّف") }
                }
            }

            // ---- Health Connect ----
            val hcText = when (hc) {
                HcStatus.NOT_INSTALLED -> "Health Connect مش موجود على الموبايل."
                HcStatus.NEEDS_PERMISSION -> "محتاج تسمح للتطبيق يكتب الخطوات في Health Connect."
                HcStatus.CONNECTED -> buildString {
                    append("متوصل. الخطوات بتتبعت كل 5 دقايق.")
                    if (state.lastSyncMs > 0) {
                        append("\nآخر مزامنة: ")
                        append(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(state.lastSyncMs)))
                    }
                    append("\n\nمهم: في Health Connect ← أولوية البيانات ← الخطوات، خلّي التطبيق ده فوق، عشان الخطوات ما تتحسبش مرتين.")
                }
            }
            Section("Google Health", hcText) {
                when (hc) {
                    HcStatus.NOT_INSTALLED -> Button(onClick = ::openHealthConnectInstall) { Text("ثبّت Health Connect") }
                    HcStatus.NEEDS_PERMISSION -> Button(onClick = {
                        healthLauncher.launch(Tracker.healthConnect.permissions)
                    }) { Text("اربط Health Connect") }
                    HcStatus.CONNECTED -> OutlinedButton(onClick = {
                        lifecycleScope.launch { Tracker.syncHealthConnect() }
                    }) { Text("زامن دلوقتي") }
                }
            }

            // ---- المكالمات ----
            Section(
                "إنهاء المكالمات",
                if (callOk) "جاهز. من الإشعار تقدر تدوس \"إنهاء المكالمة\" وانت بتتكلم أو الموبايل بيرن.\n\nربطه بزرار الرفض في الساعة هيشتغل لما السيستم بتاع الساعة يتوصل بالتطبيق."
                else "محتاج صلاحية التحكم في المكالمات.",
            ) {}

            // ---- واتساب ----
            val chats by MessageHub.chats.collectAsState()
            val listenerOk by listenerEnabled
            Section(
                "رسايل واتساب",
                when {
                    !listenerOk -> "محتاج إذن قراية الإشعارات عشان يقدر يرد على واتساب.\n\nلو الإذن مقفول ومش راضي يتفعّل: ادخل على معلومات التطبيق، ودوس على النقط التلاتة فوق، واختار \"السماح بالإعدادات المقيدة\"، وبعدين ارجع هنا."
                    chats.isEmpty() -> "مفيش رسايل مستنية رد. أول ما يجيلك واتساب هيظهر هنا."
                    else -> "دوس على رد جاهز أو اكتب ردك. ده نفس اللي هيحصل من الساعة لما تتوصل بالتطبيق."
                },
            ) {
                if (!listenerOk) {
                    Button(onClick = {
                        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    }) { Text("افتح إذن الإشعارات") }
                } else {
                    chats.take(5).forEach { chat -> ChatRow(chat) }
                }
            }

            // ---- تجربة من غير عربية ----
            Section("تجربة", "جرّب الفلتر من غير ما تركب: شغّل وضع الركوب وامشي، والخطوات المفروض ما تتحسبش.") {
                OutlinedButton(onClick = {
                    Tracker.onVehicle(!state.inVehicle, System.currentTimeMillis())
                }) {
                    Text(if (state.inVehicle) "اقفل وضع الركوب" else "شغّل وضع الركوب")
                }
            }
        }
    }

    @Composable
    private fun ChatRow(chat: MessageHub.Chat) {
        var draft by remember(chat.id) { mutableStateOf("") }
        var status by remember(chat.id) { mutableStateOf<String?>(null) }

        fun send(text: String) {
            val ok = MessageHub.reply(this@MainActivity, chat.id, text)
            status = if (ok) "اتبعت: $text" else "ما اتبعتش. الإشعار اتشال، رد من واتساب نفسه."
            if (ok) draft = ""
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${chat.title}  ·  ${chat.app}", fontWeight = FontWeight.SemiBold)
            Text(chat.lastText, fontSize = 13.sp, maxLines = 2)
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MessageHub.quickReplies.forEach { reply ->
                    OutlinedButton(onClick = { send(reply) }) { Text(reply) }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text("اكتب رد...") },
                )
                Button(enabled = draft.isNotBlank(), onClick = { send(draft) }) { Text("ابعت") }
            }
            status?.let { Text(it, fontSize = 12.sp) }
        }
    }

    @Composable
    private fun Section(title: String, body: String, content: @Composable () -> Unit) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(body, fontSize = 14.sp)
                content()
            }
        }
    }

    private enum class HcStatus { NOT_INSTALLED, NEEDS_PERMISSION, CONNECTED }
}
