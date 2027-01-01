package com.alisalah.mind.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Launch
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.alisalah.mind.data.agent.AppIntegrationHelper
import com.alisalah.mind.data.agent.DeviceControlHelper
import com.alisalah.mind.data.agent.MindAccessibilityService
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.RecordVoiceOver
import com.alisalah.mind.data.local.AppSettingsState
import com.alisalah.mind.data.local.CapturedEventEntity
import com.alisalah.mind.data.local.FileCatalogEntity
import com.alisalah.mind.data.local.PersonProfileEntity
import com.alisalah.mind.data.mcp.McpServerConfig
import com.alisalah.mind.data.niko.FileCatalogSearcher
import com.alisalah.mind.data.niko.MindNotificationService
import com.alisalah.mind.ui.components.formatRelativeDate
import com.alisalah.mind.ui.theme.GalaxyAiBadge
import com.alisalah.mind.ui.theme.OneUiBlue
import com.alisalah.mind.ui.theme.OneUiCard
import com.alisalah.mind.ui.theme.OneUiChip
import com.alisalah.mind.ui.theme.OneUiIconBadge
import com.alisalah.mind.ui.theme.OneUiPillButton
import com.alisalah.mind.ui.theme.OneUiSectionLabel
import com.alisalah.mind.ui.theme.OneUiSettingsDivider
import com.alisalah.mind.ui.theme.OneUiSwitch
import com.alisalah.mind.ui.theme.oneUiBadgeColors

private val ALLOWED_APP_PRESETS = listOf(
    "com.whatsapp" to "واتساب",
    "com.whatsapp.w4b" to "واتساب أعمال",
    "org.telegram.messenger" to "تيليجرام",
    "org.fossify.messages" to "Fossify SMS",
    "com.google.android.apps.messaging" to "رسائل جوجل",
    "com.google.android.gm" to "Gmail"
)

@Composable
fun NikoHubScreen(
    settings: AppSettingsState,
    people: List<PersonProfileEntity>,
    recentEvents: List<CapturedEventEntity>,
    isVoiceRunning: Boolean,
    voiceStatusText: String,
    voiceLastHeard: String,
    rootStatusText: String?,
    fileCatalogCount: Int,
    catalogSearchResults: List<FileCatalogEntity>,
    mcpServers: List<McpServerConfig>,
    deepResearchStatus: String?,
    onSaveSettings: (AppSettingsState) -> Unit,
    onAddMcpServer: (name: String, url: String, token: String) -> Unit,
    onToggleMcpServer: (id: String, enabled: Boolean) -> Unit,
    onTestMcpServer: (McpServerConfig) -> Unit,
    onDeleteMcpServer: (id: String) -> Unit,
    onStartLiveCall: () -> Unit,
    onStartDeepResearch: (String) -> Unit,
    onCancelDeepResearch: () -> Unit,
    onToggleAlwaysOnVoice: (Boolean) -> Unit,
    onSavePerson: (PersonProfileEntity) -> Unit,
    onDeletePerson: (PersonProfileEntity) -> Unit,
    onClearEvents: () -> Unit,
    onSyncContacts: () -> Unit,
    onSyncCallLog: () -> Unit,
    onSyncSms: () -> Unit,
    onSyncCalendar: () -> Unit,
    onCheckRoot: () -> Unit,
    onIndexFullStorage: () -> Unit,
    onSearchCatalog: (String) -> Unit,
    onScanRootFolder: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onToast: (String) -> Unit
) {
    val context = LocalContext.current
    val blue = oneUiBadgeColors("blue")
    val violet = oneUiBadgeColors("violet")
    val green = oneUiBadgeColors("green")
    val orange = oneUiBadgeColors("orange")
    val pink = oneUiBadgeColors("pink")
    val teal = oneUiBadgeColors("teal")
    val red = oneUiBadgeColors("red")

    val lifecycleOwner = LocalLifecycleOwner.current
    var notifGranted by remember { mutableStateOf(MindNotificationService.isPermissionGranted(context)) }
    var a11yGranted by remember { mutableStateOf(MindAccessibilityService.isEnabled(context)) }
    var dndGranted by remember { mutableStateOf(DeviceControlHelper.hasDndAccess(context)) }
    var writeSettingsGranted by remember { mutableStateOf(DeviceControlHelper.hasWriteSettings(context)) }
    var answerCallsGranted by remember { mutableStateOf(DeviceControlHelper.hasAnswerCallsPermission(context)) }
    var showAddMcpDialog by remember { mutableStateOf(false) }
    var ignoringBattery by remember {
        mutableStateOf(
            context.getSystemService(PowerManager::class.java)
                ?.isIgnoringBatteryOptimizations(context.packageName) == true
        )
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notifGranted = MindNotificationService.isPermissionGranted(context)
                a11yGranted = MindAccessibilityService.isEnabled(context)
                dndGranted = DeviceControlHelper.hasDndAccess(context)
                writeSettingsGranted = DeviceControlHelper.hasWriteSettings(context)
                answerCallsGranted = DeviceControlHelper.hasAnswerCallsPermission(context)
                ignoringBattery = context.getSystemService(PowerManager::class.java)
                    ?.isIgnoringBatteryOptimizations(context.packageName) == true
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var editingPerson by remember { mutableStateOf<PersonProfileEntity?>(null) }
    var showCreatePerson by remember { mutableStateOf(false) }

    // Runtime permission launchers
    val voicePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val micOk = result[Manifest.permission.RECORD_AUDIO] == true
        if (micOk) onToggleAlwaysOnVoice(true)
        else onToast("يلزم إذن الميكروفون لتشغيل يزن الصوتي 24 ساعة")
    }

    val contactsPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { ok -> if (ok) onSyncContacts() else onToast("لم يُمنح إذن جهات الاتصال") }

    val callsPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { ok -> if (ok) onSyncCallLog() else onToast("لم يُمنح إذن سجل المكالمات") }

    val smsPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { ok -> if (ok) onSyncSms() else onToast("لم يُمنح إذن الرسائل SMS") }

    val calendarPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { ok -> if (ok) onSyncCalendar() else onToast("لم يُمنح إذن التقويم") }

    val answerCallsPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { ok ->
        answerCallsGranted = ok
        onToast(if (ok) "تم منح إذن الرد على المكالمات ✓" else "لم يُمنح إذن الرد على المكالمات")
    }

    if (showCreatePerson || editingPerson != null) {
        val target = editingPerson
        var name by remember(target?.id) { mutableStateOf(target?.name.orEmpty()) }
        var phone by remember(target?.id) { mutableStateOf(target?.phone.orEmpty()) }
        var relation by remember(target?.id) { mutableStateOf(target?.relationship.orEmpty()) }
        var tone by remember(target?.id) { mutableStateOf(target?.preferredTone.orEmpty()) }
        var notes by remember(target?.id) { mutableStateOf(target?.notes.orEmpty()) }
        var sample by remember(target?.id) { mutableStateOf(target?.styleSamples.orEmpty()) }

        AlertDialog(
            onDismissRequest = {
                showCreatePerson = false
                editingPerson = null
            },
            title = { Text(if (target == null) "إضافة شخص" else "تعديل ملف «${target.name}»") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = name, onValueChange = { name = it },
                        label = { Text("الاسم") }, singleLine = true,
                        shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = phone, onValueChange = { phone = it },
                        label = { Text("رقم الهاتف (للواتساب/SMS/الاتصال)") }, singleLine = true,
                        shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = relation, onValueChange = { relation = it },
                        label = { Text("العلاقة (مثال: أخ، صديق، مدير، عميل)") }, singleLine = true,
                        shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = tone, onValueChange = { tone = it },
                        label = { Text("أسلوب مراسلتك معه (مثال: ودّي يمني، رسمي مختصر)") }, singleLine = true,
                        shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = sample, onValueChange = { sample = it },
                        label = { Text("مثال من رسالتك المعتادة له") }, minLines = 2,
                        shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = notes, onValueChange = { notes = it },
                        label = { Text("ملاحظات إضافية عنه") }, minLines = 2,
                        shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = name.isNotBlank(),
                    onClick = {
                        onSavePerson(
                            (target ?: PersonProfileEntity(name = name)).copy(
                                name = name.trim(),
                                phone = phone.trim(),
                                relationship = relation.trim(),
                                preferredTone = tone.trim(),
                                styleSamples = sample.trim(),
                                notes = notes.trim(),
                                autoCreated = false
                            )
                        )
                        showCreatePerson = false
                        editingPerson = null
                    }
                ) { Text("حفظ") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showCreatePerson = false
                    editingPerson = null
                }) { Text("إلغاء") }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GalaxyAiBadge(size = 46.dp, animating = isVoiceRunning)
            Spacer(Modifier.width(12.dp))
            Column {
                Text("وضع يزن والهاتف", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "مساعد صوتي 24 ساعة • يعرف شخصيتك ومن تراسل",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 0) Piaaz-beating Floating Orb Visual Phone Agent
        OneUiSectionLabel("كرة يزن العائمة (الوكيل البصري فوق التطبيقات)", Icons.Rounded.Visibility)
        OneUiCard(contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
            var testGoal by remember { mutableStateOf("") }
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OneUiIconBadge(Icons.Rounded.SmartToy, tint = blue.tint, background = blue.background)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("الكرة العائمة التفاعلية (مثل بياز وأقوى)", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (a11yGranted && settings.floatingOrbEnabled) "نشطة ✓ — اضغط عليها من أي تطبيق وتكلّم مباشرة"
                        else if (!a11yGranted) "يلزم تفعيل تسهيلات الاستخدام لتظهر فوق التطبيقات"
                        else "مخفية حالياً — شغّل المفتاح لإظهارها",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (a11yGranted && settings.floatingOrbEnabled) green.tint else orange.tint
                    )
                }
                Spacer(Modifier.width(8.dp))
                OneUiSwitch(
                    checked = settings.floatingOrbEnabled,
                    onCheckedChange = { onSaveSettings(settings.copy(floatingOrbEnabled = it)) }
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("رؤية الشاشة بالتصوير الذكي (Vision)", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                OneUiSwitch(
                    checked = settings.screenAgentVisionEnabled,
                    onCheckedChange = { onSaveSettings(settings.copy(screenAgentVisionEnabled = it)) }
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("الاستماع المتواصل بعد التنفيذ", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "يبقى يسمع أوامرك التالية تلقائياً — قل «توقف» أو «خلاص» أو اضغط ■ للإغلاق",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                OneUiSwitch(
                    checked = settings.continuousOrbListening,
                    onCheckedChange = { onSaveSettings(settings.copy(continuousOrbListening = it)) }
                )
            }
            Spacer(Modifier.height(10.dp))
            OneUiPillButton(
                text = if (a11yGranted) "تحدّث مع يزن بالكرة العائمة الآن" else "تفعيل تسهيلات الاستخدام لإظهار الكرة",
                leadingIcon = Icons.Rounded.GraphicEq,
                accentColor = OneUiBlue,
                onClick = {
                    if (!a11yGranted) {
                        runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                    } else {
                        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                        if (!hasMic) {
                            voicePermLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                        } else {
                            onSaveSettings(settings.copy(floatingOrbEnabled = true))
                            if (!MindAccessibilityService.triggerOrbVoiceCommand()) {
                                onToast("أعد تفعيل «تحكم وقارئ شاشة يزن» في تسهيلات الاستخدام")
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
            if (a11yGranted) {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = testGoal,
                    onValueChange = { testGoal = it },
                    label = { Text("أو اكتب أمراً بصرياً لتنفيذه على الشاشة") },
                    placeholder = { Text("مثال: افتح إنستغرام وقلّب 3 ريلز") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OneUiPillButton(
                        text = "نفّذ الآن",
                        filled = true,
                        onClick = {
                            if (testGoal.isNotBlank()) {
                                MindAccessibilityService.triggerTextGoal(testGoal)
                                testGoal = ""
                            } else onToast("اكتب أمراً أولاً")
                        },
                        modifier = Modifier.weight(1f)
                    )
                    OneUiPillButton(
                        text = "إيقاف",
                        filled = false,
                        accentColor = red.tint,
                        onClick = { MindAccessibilityService.stopActiveOrbTask() },
                        modifier = Modifier.weight(0.55f)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "الكرة تسجّل صوتك مباشرة بـ AudioRecord (تفهم اللهجة اليمنية بدقة بدون عطل Google STT)، وترى الشاشة بالتصوير + شجرة العناصر، وتنفّذ الضغط والسحب والرسم الحر على أي تطبيق.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // 1) 24/7 Always-On Voice Assistant
        OneUiSectionLabel("المساعد الصوتي 24 ساعة", Icons.Rounded.GraphicEq)
        OneUiCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OneUiIconBadge(Icons.Rounded.GraphicEq, tint = pink.tint, background = pink.background)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("الاستماع المستمر (24 ساعة)", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (isVoiceRunning) "نشط: $voiceStatusText" else "متوقف — شغّله ثم قل «يا يزن»",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isVoiceRunning) pink.tint else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                OneUiSwitch(
                    checked = isVoiceRunning,
                    onCheckedChange = { enable ->
                        if (enable) {
                            val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                perms.add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            val allGranted = perms.all {
                                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
                            }
                            if (allGranted) onToggleAlwaysOnVoice(true)
                            else voicePermLauncher.launch(perms.toTypedArray())
                        } else {
                            onToggleAlwaysOnVoice(false)
                        }
                    }
                )
            }
            if (voiceLastHeard.isNotBlank()) {
                Text(
                    "آخر ما سمعته: «$voiceLastHeard»",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
            OneUiSettingsDivider(startPadding = 16.dp)
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                OutlinedTextField(
                    value = settings.wakeWords,
                    onValueChange = { onSaveSettings(settings.copy(wakeWords = it)) },
                    label = { Text("كلمات التنبيه (مفصولة بفاصلة)") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("نطق الردود صوتياً تلقائياً", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    OneUiSwitch(
                        checked = settings.voiceAutoSpeakReply,
                        onCheckedChange = { onSaveSettings(settings.copy(voiceAutoSpeakReply = it)) }
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("التشغيل تلقائياً بعد إعادة تشغيل الهاتف", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    OneUiSwitch(
                        checked = settings.voiceStartOnBoot,
                        onCheckedChange = { onSaveSettings(settings.copy(voiceStartOnBoot = it)) }
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenSettings)
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "محرّك الصوت: ${settings.voiceEngine.labelAr}" +
                            if (settings.voiceEngine.modelId != null) " • ${settings.geminiTtsVoice}" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "تغيير / معاينة",
                        style = MaterialTheme.typography.labelMedium,
                        color = OneUiBlue
                    )
                }
                Spacer(Modifier.height(8.dp))
                OneUiPillButton(
                    text = "مكالمة حيّة الآن (Gemini 3.8 Live)",
                    leadingIcon = Icons.Rounded.Call,
                    accentColor = green.tint,
                    onClick = onStartLiveCall,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OneUiPillButton(
                    text = if (ignoringBattery) "البطارية مستثناة (ممتاز للعمل 24 ساعة ✓)" else "استثناء من توفير البطارية",
                    leadingIcon = Icons.Rounded.BatteryChargingFull,
                    filled = !ignoringBattery,
                    onClick = {
                        runCatching {
                            val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                            context.startActivity(i)
                        }.onFailure {
                            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "نصيحة: يمكنك أيضاً إضافة زر «يزن الصوتي» في ستارة الإعدادات السريعة لتشغيله وإيقافه بلمسة واحدة.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 2) Personality & Messaging Style
        OneUiSectionLabel("شخصيتي وأسلوب كلامي", Icons.Rounded.Person)
        OneUiCard(contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("تفعيل شخصية «يزن» الدافئة + أفعال الهاتف", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "يتكلم كصديق قريب ويصيغ الرسائل بنفس أسلوبك",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                OneUiSwitch(
                    checked = settings.nikoEnabled,
                    onCheckedChange = { onSaveSettings(settings.copy(nikoEnabled = it)) }
                )
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = settings.userName,
                onValueChange = { onSaveSettings(settings.copy(userName = it)) },
                label = { Text("اسمك") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = settings.userBio,
                onValueChange = { onSaveSettings(settings.copy(userBio = it)) },
                label = { Text("نبذة عنك (عملك، اهتماماتك، مدينتك)") },
                minLines = 2,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = settings.defaultDialect,
                onValueChange = { onSaveSettings(settings.copy(defaultDialect = it)) },
                label = { Text("لهجتك/نبرتك الافتراضية") },
                placeholder = { Text("مثال: لهجة يمنية ودّية طبيعية") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = settings.communicationStyleSamples,
                onValueChange = { onSaveSettings(settings.copy(communicationStyleSamples = it)) },
                label = { Text("عينات من طريقتك في المراسلة") },
                placeholder = { Text("أضف 2-3 رسائل حقيقية من أسلوبك ليقلّدها عند الرد على الناس") },
                minLines = 3,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }

        // 3) Live Notification Reader
        OneUiSectionLabel("قراءة إشعارات الرسائل (آمن بدون كسر تشفير)", Icons.Rounded.NotificationsActive)
        OneUiCard(contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OneUiIconBadge(Icons.Rounded.NotificationsActive, tint = green.tint, background = green.background, size = 40.dp, iconSize = 20.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("التقاط رسائل التطبيقات المختارة", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (notifGranted) "الإذن مفعّل ✓ • يحجب البنوك وOTP تلقائياً"
                        else "يلزم تفعيل إذن الوصول للإشعارات",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (notifGranted) green.tint else orange.tint
                    )
                }
                OneUiSwitch(
                    checked = settings.notifCaptureEnabled,
                    onCheckedChange = { onSaveSettings(settings.copy(notifCaptureEnabled = it)) }
                )
            }
            if (!notifGranted) {
                Spacer(Modifier.height(10.dp))
                OneUiPillButton(
                    text = "فتح إعدادات الوصول للإشعارات",
                    onClick = {
                        runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ALLOWED_APP_PRESETS.forEach { (pkg, label) ->
                    val enabled = pkg in settings.allowedNotifPackages
                    OneUiChip(
                        label = label,
                        selected = enabled,
                        onClick = {
                            val updated = settings.allowedNotifPackages.toMutableSet().apply {
                                if (enabled) remove(pkg) else add(pkg)
                            }
                            onSaveSettings(settings.copy(allowedNotifPackages = updated))
                        }
                    )
                }
            }
            if (recentEvents.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "آخر ${recentEvents.size} إشعار محفوظ محلياً",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onClearEvents) { Text("مسح السجل", color = MaterialTheme.colorScheme.error) }
                }
                recentEvents.take(4).forEach { ev ->
                    Text(
                        "• [${formatRelativeDate(ev.timestamp)}] ${ev.senderName}: ${ev.messageText.take(80)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // 4) Non-Root Device Sync
        OneUiSectionLabel("قراءة بيانات الهاتف (بإذنك فقط)", Icons.Rounded.Security)
        OneUiCard(modifier = Modifier.fillMaxWidth()) {
            SyncRow(Icons.Rounded.Contacts, "جهات الاتصال", "ليعرف أسماء وأرقام من تراسلهم", blue.tint, blue.background) {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) onSyncContacts()
                else contactsPermLauncher.launch(Manifest.permission.READ_CONTACTS)
            }
            OneUiSettingsDivider(startPadding = 68.dp)
            SyncRow(Icons.Rounded.Call, "سجل المكالمات", "يرتّب أكثر الأشخاص تواصلاً معك", violet.tint, violet.background) {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED) onSyncCallLog()
                else callsPermLauncher.launch(Manifest.permission.READ_CALL_LOG)
            }
            OneUiSettingsDivider(startPadding = 68.dp)
            SyncRow(Icons.Rounded.Sms, "الرسائل القصيرة (SMS)", "يحجب رموز التحقق وكلمات السر تلقائياً", teal.tint, teal.background) {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED) onSyncSms()
                else smsPermLauncher.launch(Manifest.permission.READ_SMS)
            }
            OneUiSettingsDivider(startPadding = 68.dp)
            SyncRow(Icons.Rounded.CalendarMonth, "التقويم والمواعيد", "يستورد مواعيدك لـ 30 يوماً قادمة", orange.tint, orange.background) {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) onSyncCalendar()
                else calendarPermLauncher.launch(Manifest.permission.READ_CALENDAR)
            }
        }

        // 5) Relationships & Person Profiles
        OneUiSectionLabel("أشخاصي وأسلوب المراسلة (${people.size})", Icons.Rounded.People)
        OneUiCard(contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
            OneUiPillButton(
                text = "إضافة شخص يدوياً",
                leadingIcon = Icons.Rounded.Add,
                onClick = { showCreatePerson = true },
                modifier = Modifier.fillMaxWidth()
            )
            if (people.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                people.take(15).forEachIndexed { idx, p ->
                    if (idx > 0) OneUiSettingsDivider(startPadding = 0.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.titleSmall)
                            val meta = buildString {
                                if (p.relationship.isNotBlank()) append(p.relationship)
                                if (p.preferredTone.isNotBlank()) {
                                    if (isNotEmpty()) append(" • ")
                                    append(p.preferredTone)
                                }
                                if (p.interactionCount > 0) {
                                    if (isNotEmpty()) append(" • ")
                                    append("${p.interactionCount} تواصل")
                                }
                            }.ifBlank { p.phone.ifBlank { "بدون تفاصيل بعد" } }
                            Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { editingPerson = p }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "تعديل", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { onDeletePerson(p) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "حذف", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        // 6) Optional Safe Root Access
        OneUiSectionLabel("وضع الروت الاختياري (آمن ومحصور)", Icons.Rounded.Terminal)
        OneUiCard(contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OneUiIconBadge(Icons.Rounded.Terminal, tint = red.tint, background = red.background, size = 40.dp, iconSize = 20.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("تفعيل فحص المجلدات وحالة الجهاز بالروت", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "يحظر النظام والبنوك وكلمات السر تلقائياً — يقرأ ملفات نصية داخل /sdcard/ فقط",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OneUiSwitch(
                    checked = settings.rootEnabled,
                    onCheckedChange = { onSaveSettings(settings.copy(rootEnabled = it)) }
                )
            }
            if (settings.rootEnabled) {
                var catalogQuery by remember { mutableStateOf("") }
                val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
                Spacer(Modifier.height(12.dp))
                OneUiPillButton(
                    text = if (fileCatalogCount > 0) "تحديث فهرس الذاكرة الكاملة ($fileCatalogCount ملف)"
                    else "فهرسة الذاكرة الكاملة (/sdcard)",
                    leadingIcon = Icons.Rounded.FolderOpen,
                    accentColor = OneUiBlue,
                    onClick = onIndexFullStorage,
                    modifier = Modifier.fillMaxWidth()
                )
                if (fileCatalogCount > 0) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = catalogQuery,
                        onValueChange = {
                            catalogQuery = it
                            onSearchCatalog(it)
                        },
                        label = { Text("ابحث فوراً في ملفات الذاكرة (اسم أو صيغة)") },
                        placeholder = { Text("مثال: pdf أو hisabati أو apk") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (catalogSearchResults.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        catalogSearchResults.take(8).forEach { f ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        clipboard.setText(androidx.compose.ui.text.AnnotatedString(f.path))
                                        onToast("تم نسخ مسار الملف ✓")
                                    }
                                    .padding(vertical = 5.dp)
                            ) {
                                Text(
                                    text = "${f.name}  (${FileCatalogSearcher.formatSize(f.sizeBytes)})",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = f.path,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                OneUiSettingsDivider(startPadding = 0.dp)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = settings.rootScanPath,
                    onValueChange = { onSaveSettings(settings.copy(rootScanPath = it)) },
                    label = { Text("استيراد محتوى النصوص من مجلد (اختياري)") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OneUiPillButton(
                        text = "فحص الروت",
                        filled = false,
                        onClick = onCheckRoot,
                        modifier = Modifier.weight(1f)
                    )
                    OneUiPillButton(
                        text = "استيراد النصوص",
                        leadingIcon = Icons.Rounded.FolderOpen,
                        filled = false,
                        onClick = { onScanRootFolder(settings.rootScanPath) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (!rootStatusText.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(rootStatusText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        // 7) Autonomous Agent + MCP + Screen Reader (Phase 1 & Phase 2)
        OneUiSectionLabel("الوكيل الذاتي • MCP • قراءة الشاشة", Icons.Rounded.SmartToy)
        OneUiCard(contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OneUiIconBadge(Icons.Rounded.SmartToy, tint = violet.tint, background = violet.background)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("وضع الوكيل الذاتي (Function Calling)", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "يخطّط وينفّذ أدوات الذاكرة والملفات والويب وMCP في حلقة متعددة الخطوات",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                OneUiSwitch(
                    checked = settings.agentModeEnabled,
                    onCheckedChange = { onSaveSettings(settings.copy(agentModeEnabled = it)) }
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("بحث الويب الحيّ (Google Search)", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                OneUiSwitch(
                    checked = settings.agentGoogleSearchEnabled,
                    onCheckedChange = { onSaveSettings(settings.copy(agentGoogleSearchEnabled = it)) }
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("الذاكرة التلقائية (Auto-Memory)", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                OneUiSwitch(
                    checked = settings.agentAutoMemoryEnabled,
                    onCheckedChange = { onSaveSettings(settings.copy(agentAutoMemoryEnabled = it)) }
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("أوامر الفحص الآمنة (Read-Only Shell)", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "يتطلب تفعيل وضع الروت — يمنع أوامر الحذف والتعديل نهائياً",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                OneUiSwitch(
                    checked = settings.agentShellEnabled,
                    onCheckedChange = { onSaveSettings(settings.copy(agentShellEnabled = it)) }
                )
            }
            Spacer(Modifier.height(12.dp))
            OneUiSettingsDivider(startPadding = 0.dp)
            Spacer(Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OneUiIconBadge(Icons.Rounded.Visibility, tint = teal.tint, background = teal.background, size = 38.dp, iconSize = 19.dp)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("التحكم والتنقل وقراءة الشاشة (Accessibility)", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (a11yGranted) "مفعّلة ✓ — رجوع، رئيسية، تمرير، كتابة وضغط (تحجب البنوك وكلمات السر)"
                        else "غير مفعّلة — فعّلها ليتنقّل يزن ويتحكم بالهاتف عند طلبك",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (a11yGranted) green.tint else orange.tint
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            OneUiPillButton(
                text = if (a11yGranted) "إدارة إذن التحكم وقراءة الشاشة" else "تفعيل التحكم وقراءة الشاشة",
                filled = !a11yGranted,
                onClick = {
                    runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                        .onFailure { onToast("افتح إعدادات إمكانية الوصول يدوياً") }
                },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            OneUiSettingsDivider(startPadding = 0.dp)
            Spacer(Modifier.height(10.dp))
            Text("صلاحيات التحكم في الهاتف (مثل بياز)", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            ControlPermissionRow(
                icon = Icons.Rounded.DoNotDisturbOn,
                title = "وضع عدم الإزعاج والصامت (DND)",
                granted = dndGranted,
                tint = violet.tint,
                bg = violet.background,
                onClick = { DeviceControlHelper.openSystemSettings(context, "dnd") }
            )
            OneUiSettingsDivider(startPadding = 48.dp)
            ControlPermissionRow(
                icon = Icons.Rounded.Brightness6,
                title = "تعديل إعدادات النظام (السطوع)",
                granted = writeSettingsGranted,
                tint = orange.tint,
                bg = orange.background,
                onClick = { DeviceControlHelper.openSystemSettings(context, "write_settings") }
            )
            OneUiSettingsDivider(startPadding = 48.dp)
            ControlPermissionRow(
                icon = Icons.Rounded.Call,
                title = "الرد على المكالمات وإنهاؤها",
                granted = answerCallsGranted,
                tint = green.tint,
                bg = green.background,
                onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !answerCallsGranted) {
                        answerCallsPermLauncher.launch(Manifest.permission.ANSWER_PHONE_CALLS)
                    } else {
                        onToast("إذن المكالمات مفعّل بالفعل ✓")
                    }
                }
            )
            OneUiSettingsDivider(startPadding = 48.dp)
            ControlPermissionRow(
                icon = Icons.Rounded.RecordVoiceOver,
                title = "تعيين يزن كمساعد افتراضي للهاتف",
                granted = false,
                actionLabel = "فتح",
                tint = blue.tint,
                bg = blue.background,
                onClick = {
                    runCatching { context.startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }
                        .onFailure {
                            runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
                        }
                }
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OneUiChip(
                    label = "الكشاف تشغيل",
                    selected = false,
                    onClick = {
                        DeviceControlHelper.setFlashlight(context, true).onSuccess { onToast(it) }.onFailure { onToast(it.message ?: "تعذر") }
                    }
                )
                OneUiChip(
                    label = "الكشاف إطفاء",
                    selected = false,
                    onClick = {
                        DeviceControlHelper.setFlashlight(context, false).onSuccess { onToast(it) }.onFailure { onToast(it.message ?: "تعذر") }
                    }
                )
                OneUiChip(
                    label = "الواي فاي",
                    selected = false,
                    onClick = {
                        DeviceControlHelper.openSystemSettings(context, "wifi")
                    }
                )
                OneUiChip(
                    label = "رجوع للخلف",
                    selected = false,
                    onClick = {
                        MindAccessibilityService.performGlobalNavigation("back").onFailure { onToast(it.message ?: "فعّل تسهيلات الاستخدام") }
                    }
                )
            }
            Text(
                "كما يمكنك تحديد أي نص في أي تطبيق والضغط على «اسأل يزن» لإرساله مباشرة أو حفظه في المعرفة.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp)
            )
            Spacer(Modifier.height(12.dp))
            OneUiSettingsDivider(startPadding = 0.dp)
            Spacer(Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("خوادم MCP (${mcpServers.size})", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { showAddMcpDialog = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("إضافة خادم")
                }
            }
            if (mcpServers.isEmpty()) {
                Text(
                    "اربط أي خادم MCP خارجي (مثل جسر MCP أو GitHub أو Codemagic) ليستخدمه «يزن» كأدوات داخل المحادثة.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    mcpServers.forEach { srv ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(srv.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${srv.cachedTools.size} أداة • ${srv.url}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { onTestMcpServer(srv) }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "فحص وتحديث الأدوات", modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { onDeleteMcpServer(srv.id) }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Rounded.Delete, contentDescription = "حذف", tint = red.tint, modifier = Modifier.size(18.dp))
                            }
                            OneUiSwitch(
                                checked = srv.enabled,
                                onCheckedChange = { onToggleMcpServer(srv.id, it) }
                            )
                        }
                    }
                }
            }
        }

        // 8) Phase 4: Deep Research + Daily Morning Brief + Companion Apps
        OneUiSectionLabel("البحث المعمّق • الملخص اليومي • تطبيقاتك", Icons.Rounded.TravelExplore)
        OneUiCard(contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
            var researchTopic by remember { mutableStateOf("") }
            Text("وضع البحث المعمّق (Deep Research)", style = MaterialTheme.typography.titleSmall)
            Text(
                "يبحث لعدة دقائق في الخلفية ويحفظ لك تقريراً موثقاً في «دراسة ومراجع».",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = researchTopic,
                onValueChange = { researchTopic = it },
                label = { Text("موضوع البحث (مثال: أفضل بنية تطبيقات أندرويد 2027)") },
                minLines = 1,
                maxLines = 3,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            if (deepResearchStatus != null) {
                Text(deepResearchStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(6.dp))
                OneUiPillButton(
                    text = "إلغاء البحث",
                    filled = false,
                    accentColor = red.tint,
                    onClick = onCancelDeepResearch,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                OneUiPillButton(
                    text = "بدء البحث المعمّق",
                    leadingIcon = Icons.Rounded.TravelExplore,
                    accentColor = blue.tint,
                    onClick = {
                        if (researchTopic.isNotBlank()) onStartDeepResearch(researchTopic)
                        else onToast("اكتب موضوع البحث أولاً")
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(14.dp))
            OneUiSettingsDivider(startPadding = 0.dp)
            Spacer(Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OneUiIconBadge(Icons.Rounded.Schedule, tint = orange.tint, background = orange.background, size = 38.dp, iconSize = 19.dp)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("الملخص الصباحي التلقائي", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "إشعار يومي الساعة ${"%02d:%02d".format(settings.dailyBriefHour, settings.dailyBriefMinute)} بمواعيدك وبطاريتك وآخر إشعاراتك",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                OneUiSwitch(
                    checked = settings.dailyBriefEnabled,
                    onCheckedChange = { onSaveSettings(settings.copy(dailyBriefEnabled = it)) }
                )
            }
            if (settings.dailyBriefEnabled) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(6 to "6 ص", 7 to "7 ص", 8 to "8 ص", 9 to "9 ص", 10 to "10 ص").forEach { (hr, lbl) ->
                        OneUiChip(
                            label = lbl,
                            selected = settings.dailyBriefHour == hr,
                            onClick = { onSaveSettings(settings.copy(dailyBriefHour = hr, dailyBriefMinute = 0)) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            OneUiSettingsDivider(startPadding = 0.dp)
            Spacer(Modifier.height(12.dp))
            Text("تشغيل سريع لتطبيقاتك", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppIntegrationHelper.ALI_COMPANION_APPS.forEach { appEntry ->
                    OneUiChip(
                        label = appEntry.labelAr,
                        selected = false,
                        onClick = {
                            AppIntegrationHelper.launchByNameOrPackage(context, appEntry.labelAr)
                                .onFailure { onToast(it.message ?: "التطبيق غير مثبّت") }
                        }
                    )
                }
            }
        }

        if (showAddMcpDialog) {
            var mcpName by remember { mutableStateOf("") }
            var mcpUrl by remember { mutableStateOf("") }
            var mcpToken by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { showAddMcpDialog = false },
                title = { Text("إضافة خادم MCP") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = mcpName,
                            onValueChange = { mcpName = it },
                            label = { Text("الاسم (مثال: جسري)") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = mcpUrl,
                            onValueChange = { mcpUrl = it },
                            label = { Text("رابط الخادم (https://.../mcp)") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = mcpToken,
                            onValueChange = { mcpToken = it },
                            label = { Text("Bearer Token (اختياري ومشفّر محلياً)") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        enabled = mcpUrl.isNotBlank(),
                        onClick = {
                            onAddMcpServer(mcpName, mcpUrl, mcpToken)
                            showAddMcpDialog = false
                        }
                    ) { Text("ربط واكتشاف الأدوات") }
                },
                dismissButton = {
                    TextButton(onClick = { showAddMcpDialog = false }) { Text("إلغاء") }
                }
            )
        }
    }
}

@Composable
private fun SyncRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    tint: Color,
    bg: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OneUiIconBadge(icon, tint = tint, background = bg, size = 40.dp, iconSize = 20.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("مزامنة", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ControlPermissionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    granted: Boolean,
    tint: Color,
    bg: Color,
    actionLabel: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OneUiIconBadge(icon, tint = tint, background = bg, size = 34.dp, iconSize = 18.dp, corner = 12.dp)
        Spacer(Modifier.width(10.dp))
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(
            text = actionLabel ?: if (granted) "مفعّل ✓" else "تفعيل",
            style = MaterialTheme.typography.labelLarge,
            color = if (granted) Color(0xFF13A55A) else MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold
        )
    }
}
