package com.alisalah.mind.ui.screens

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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.alisalah.mind.data.local.AppSettingsState
import com.alisalah.mind.data.local.AssistantPersona
import com.alisalah.mind.data.local.ProviderType
import com.alisalah.mind.data.local.ThemeMode
import com.alisalah.mind.data.local.VaultStats
import com.alisalah.mind.data.local.VoiceEngine
import com.alisalah.mind.ui.theme.OneUiCard
import com.alisalah.mind.ui.theme.OneUiChip
import com.alisalah.mind.ui.theme.OneUiIconBadge
import com.alisalah.mind.ui.theme.OneUiPillButton
import com.alisalah.mind.ui.theme.OneUiSectionLabel
import com.alisalah.mind.ui.theme.OneUiSettingsDivider
import com.alisalah.mind.ui.theme.OneUiSwitch
import com.alisalah.mind.ui.theme.oneUiBadgeColors

@Composable
fun SettingsScreen(
    settings: AppSettingsState,
    stats: VaultStats,
    embeddedChunkCount: Int,
    connectionTestStatus: String?,
    isPreviewingVoice: Boolean,
    onSaveSettings: (AppSettingsState) -> Unit,
    onTestConnection: () -> Unit,
    onIndexEmbeddings: () -> Unit,
    onPreviewVoice: (AppSettingsState) -> Unit,
    onStopVoicePreview: () -> Unit,
    onDesignVoice: (displayName: String, description: String, gender: String) -> Unit,
    onProcessPending: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit
) {
    var showGeminiKey by remember { mutableStateOf(false) }
    var showOpenAiKey by remember { mutableStateOf(false) }
    var showVoiceDesignDialog by remember { mutableStateOf(false) }

    val blue = oneUiBadgeColors("blue")
    val violet = oneUiBadgeColors("violet")
    val green = oneUiBadgeColors("green")
    val orange = oneUiBadgeColors("orange")
    val pink = oneUiBadgeColors("pink")
    val teal = oneUiBadgeColors("teal")

    if (showVoiceDesignDialog) {
        var voiceLabel by remember { mutableStateOf("صوت ${settings.assistantName}") }
        var voiceDesc by remember {
            mutableStateOf("A warm, calm young Arab man in his late 20s with a friendly, natural conversational voice and clear Arabic pronunciation.")
        }
        var gender by remember { mutableStateOf("male") }

        AlertDialog(
            onDismissRequest = { showVoiceDesignDialog = false },
            title = { Text("تصميم صوت خاص لـ «${settings.assistantName}»") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "صف الشخصية الصوتية التي تريدها (يُفضّل بالإنجليزية لأدق نتيجة) وسينشئ Gemini صوتاً دائماً ويحفظ معرّفه تلقائياً.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = voiceLabel,
                        onValueChange = { voiceLabel = it },
                        label = { Text("اسم الصوت") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OneUiChip(label = "رجالي", selected = gender == "male", onClick = { gender = "male" })
                        OneUiChip(label = "نسائي", selected = gender == "female", onClick = { gender = "female" })
                        OneUiChip(label = "محايد", selected = gender == "neutral", onClick = { gender = "neutral" })
                    }
                    OutlinedTextField(
                        value = voiceDesc,
                        onValueChange = { voiceDesc = it },
                        label = { Text("وصف الصوت") },
                        minLines = 3,
                        maxLines = 5,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = voiceDesc.isNotBlank(),
                    onClick = {
                        showVoiceDesignDialog = false
                        onDesignVoice(voiceLabel, voiceDesc, gender)
                    }
                ) { Text("تصميم وحفظ") }
            },
            dismissButton = {
                TextButton(onClick = { showVoiceDesignDialog = false }) { Text("إلغاء") }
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
        Text(
            "الإعدادات",
            style = MaterialTheme.typography.headlineLarge,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
        )

        // Vault Stats
        OneUiSectionLabel("قاعدة معرفتك", Icons.Rounded.Storage)
        OneUiCard(contentPadding = PaddingValues(18.dp), modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                StatCell("العناصر", stats.totalItems.toString())
                StatCell("المقاطع", stats.totalChunks.toString())
                StatCell("الأقسام", stats.totalCollections.toString())
                StatCell("المحادثات", stats.totalSessions.toString())
            }
            if (stats.pendingItems + stats.errorItems > 0) {
                Spacer(Modifier.height(14.dp))
                OneUiPillButton(
                    text = "معالجة العناصر المعلّقة (${stats.pendingItems + stats.errorItems})",
                    leadingIcon = Icons.Rounded.Refresh,
                    accentColor = orange.tint,
                    onClick = onProcessPending,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(14.dp))
            OneUiSettingsDivider(startPadding = 0.dp)
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("البحث الدلالي الذكي (Gemini)", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "يفهم المعنى حتى لو تغيّرت الكلمات • $embeddedChunkCount / ${stats.totalChunks} مقطع مفهرس (مجاني في Free Tier)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                OneUiSwitch(
                    checked = settings.semanticSearchEnabled,
                    onCheckedChange = { onSaveSettings(settings.copy(semanticSearchEnabled = it)) }
                )
            }
            if (settings.semanticSearchEnabled && stats.totalChunks > 0) {
                Spacer(Modifier.height(10.dp))
                val allEmbedded = embeddedChunkCount >= stats.totalChunks
                OneUiPillButton(
                    text = if (allEmbedded) "جميع المقاطع مفهرسة دلالياً ✓"
                    else "فهرسة البحث الدلالي الآن (${stats.totalChunks - embeddedChunkCount} متبقٍ)",
                    leadingIcon = Icons.Rounded.AutoAwesome,
                    filled = !allEmbedded,
                    accentColor = blue.tint,
                    onClick = onIndexEmbeddings,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(12.dp))
            OneUiSettingsDivider(startPadding = 0.dp)
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("الترتيب ومنع التكرار التلقائي", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "يدمج المعلومات المكررة أو المتشابهة تلقائياً ويفرز العناصر الجديدة لأنسب قسم عند الحفظ",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                OneUiSwitch(
                    checked = settings.autoOrganizeOnSave,
                    onCheckedChange = { onSaveSettings(settings.copy(autoOrganizeOnSave = it)) }
                )
            }
        }

        // AI Provider
        OneUiSectionLabel("الذكاء الاصطناعي والمفاتيح", Icons.Rounded.Key)
        OneUiCard(contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
            Text(
                "المفاتيح مشفّرة محلياً عبر Android Keystore ولا تُرسل إلا للمزوّد الذي تختاره.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ProviderType.entries.forEach { pt ->
                    OneUiChip(
                        label = pt.labelAr,
                        selected = settings.providerType == pt,
                        onClick = { onSaveSettings(settings.copy(providerType = pt)) }
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            if (settings.providerType == ProviderType.GEMINI) {
                OutlinedTextField(
                    value = settings.geminiApiKey,
                    onValueChange = { onSaveSettings(settings.copy(geminiApiKey = it)) },
                    label = { Text("مفتاح Gemini API") },
                    singleLine = true,
                    visualTransformation = if (showGeminiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showGeminiKey = !showGeminiKey }) {
                            Icon(
                                if (showGeminiKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "إظهار/إخفاء"
                            )
                        }
                    },
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppSettingsState.RECOMMENDED_GEMINI_MODELS.forEach { (modelId, _) ->
                        OneUiChip(
                            label = modelId,
                            selected = settings.geminiModel == modelId,
                            onClick = { onSaveSettings(settings.copy(geminiModel = modelId)) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = settings.geminiModel,
                    onValueChange = { onSaveSettings(settings.copy(geminiModel = it)) },
                    label = { Text("النموذج المفعّل (أو نموذج مخصّص)") },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                OutlinedTextField(
                    value = settings.openAiBaseUrl,
                    onValueChange = { onSaveSettings(settings.copy(openAiBaseUrl = it)) },
                    label = { Text("Base URL (مثال: https://openrouter.ai/api/v1)") },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = settings.openAiApiKey,
                    onValueChange = { onSaveSettings(settings.copy(openAiApiKey = it)) },
                    label = { Text("API Key (اختياري للخادم المحلي)") },
                    singleLine = true,
                    visualTransformation = if (showOpenAiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showOpenAiKey = !showOpenAiKey }) {
                            Icon(
                                if (showOpenAiKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "إظهار/إخفاء"
                            )
                        }
                    },
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = settings.openAiModel,
                    onValueChange = { onSaveSettings(settings.copy(openAiModel = it)) },
                    label = { Text("اسم النموذج") },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(14.dp))
            OneUiPillButton(
                text = "اختبار الاتصال",
                leadingIcon = Icons.Rounded.CheckCircle,
                onClick = onTestConnection,
                modifier = Modifier.fillMaxWidth()
            )
            if (!connectionTestStatus.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    connectionTestStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        // Human-like Voice (Gemini 3.8 TTS)
        OneUiSectionLabel("الصوت البشري (${settings.assistantName} TTS)", Icons.Rounded.GraphicEq)
        OneUiCard(contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
            Text(
                "يعمل بنفس مفتاح Gemini API وبث صوتي فوري (يدعم العربية الفصحى والمصرية والطبقة المجانية) مع تحويل تلقائي لصوت الهاتف عند انقطاع النت.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VoiceEngine.entries.forEach { eng ->
                    OneUiChip(
                        label = eng.labelAr,
                        selected = settings.voiceEngine == eng,
                        onClick = { onSaveSettings(settings.copy(voiceEngine = eng)) }
                    )
                }
            }

            if (settings.voiceEngine != VoiceEngine.DEVICE) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "اختر الصوت:",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppSettingsState.RECOMMENDED_TTS_VOICES.forEach { (voiceId, desc) ->
                        OneUiChip(
                            label = "$voiceId • $desc",
                            selected = settings.geminiTtsVoice == voiceId,
                            onClick = { onSaveSettings(settings.copy(geminiTtsVoice = voiceId)) }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = settings.geminiTtsVoice,
                    onValueChange = { onSaveSettings(settings.copy(geminiTtsVoice = it)) },
                    label = { Text("اسم الصوت أو معرّف مخصّص (voice_...)") },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = settings.geminiTtsStyle,
                    onValueChange = { onSaveSettings(settings.copy(geminiTtsStyle = it)) },
                    label = { Text("أسلوب ونبرة الصوت (speech_metadata.style)") },
                    minLines = 2,
                    maxLines = 3,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "التحويل التلقائي لصوت الهاتف عند انقطاع النت",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    OneUiSwitch(
                        checked = settings.voiceFallbackToDevice,
                        onCheckedChange = { onSaveSettings(settings.copy(voiceFallbackToDevice = it)) }
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OneUiPillButton(
                        text = if (isPreviewingVoice) "إيقاف المعاينة" else "جرّب الصوت",
                        leadingIcon = if (isPreviewingVoice) Icons.Rounded.Stop else Icons.Rounded.VolumeUp,
                        accentColor = if (isPreviewingVoice) orange.tint else pink.tint,
                        onClick = {
                            if (isPreviewingVoice) onStopVoicePreview()
                            else onPreviewVoice(settings)
                        },
                        modifier = Modifier.weight(1f)
                    )
                    OneUiPillButton(
                        text = "تصميم صوت خاص",
                        leadingIcon = Icons.Rounded.AutoFixHigh,
                        filled = false,
                        accentColor = violet.tint,
                        onClick = { showVoiceDesignDialog = true },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Behavior & Persona
        OneUiSectionLabel("الشخصية والسلوك", Icons.Rounded.AutoAwesome)
        OneUiCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                OutlinedTextField(
                    value = settings.assistantName,
                    onValueChange = { onSaveSettings(settings.copy(assistantName = it)) },
                    label = { Text("اسم المساعد الشخصي") },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = settings.customInstructions,
                    onValueChange = { onSaveSettings(settings.copy(customInstructions = it)) },
                    label = { Text("تعليمات خاصة بك (مثال: أجب باختصار)") },
                    minLines = 2,
                    maxLines = 5,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            OneUiSettingsDivider(startPadding = 16.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OneUiIconBadge(
                    icon = Icons.Rounded.Tune,
                    tint = violet.tint,
                    background = violet.background,
                    size = 40.dp,
                    iconSize = 20.dp
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("الوضع الافتراضي: معلوماتي فقط", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "يمنع التأليف ويلتزم بما حفظته فقط",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                OneUiSwitch(
                    checked = settings.strictModeDefault,
                    onCheckedChange = { onSaveSettings(settings.copy(strictModeDefault = it)) }
                )
            }
            OneUiSettingsDivider(startPadding = 16.dp)
            Column(modifier = Modifier.padding(16.dp)) {
                Text("الوضع/الشخصية النشطة", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AssistantPersona.entries.forEach { p ->
                        OneUiChip(
                            label = p.labelAr,
                            selected = settings.persona == p,
                            onClick = { onSaveSettings(settings.copy(persona = p)) }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("قفل التطبيق بالبصمة / قفل الشاشة", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "يحمي ذاكرتك الخاصة ومحادثاتك عند فتح التطبيق",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    OneUiSwitch(
                        checked = settings.biometricLockEnabled,
                        onCheckedChange = { onSaveSettings(settings.copy(biometricLockEnabled = it)) }
                    )
                }
            }
        }

        // Theme
        OneUiSectionLabel("المظهر", Icons.Rounded.Palette)
        OneUiCard(contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ThemeMode.entries.forEach { mode ->
                    OneUiChip(
                        label = mode.labelAr,
                        selected = settings.themeMode == mode,
                        onClick = { onSaveSettings(settings.copy(themeMode = mode)) }
                    )
                }
            }
        }

        // Backup
        OneUiSectionLabel("النسخ الاحتياطي", Icons.Rounded.Backup)
        OneUiCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onExportBackup)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OneUiIconBadge(Icons.Rounded.Backup, tint = green.tint, background = green.background, size = 40.dp, iconSize = 20.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("تصدير نسخة احتياطية (ZIP)", style = MaterialTheme.typography.titleSmall)
                    Text("يحفظ كل المعلومات والمحادثات بدون مفاتيح API", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            OneUiSettingsDivider(startPadding = 68.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onImportBackup)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OneUiIconBadge(Icons.Rounded.Restore, tint = teal.tint, background = teal.background, size = 40.dp, iconSize = 20.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("استيراد نسخة احتياطية", style = MaterialTheme.typography.titleSmall)
                    Text("يدمج البيانات الجديدة بأمان دون تكرار", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        Text(
            "عقلي v6.0.3 • One UI • com.alisalah.mind",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(vertical = 8.dp)
        )
    }
}

@Composable
private fun StatCell(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
