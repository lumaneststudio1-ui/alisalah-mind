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
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import com.alisalah.mind.data.local.ProviderType
import com.alisalah.mind.data.local.ThemeMode
import com.alisalah.mind.data.local.VaultStats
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
    connectionTestStatus: String?,
    onSaveSettings: (AppSettingsState) -> Unit,
    onTestConnection: () -> Unit,
    onProcessPending: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit
) {
    var showGeminiKey by remember { mutableStateOf(false) }
    var showOpenAiKey by remember { mutableStateOf(false) }

    val blue = oneUiBadgeColors("blue")
    val violet = oneUiBadgeColors("violet")
    val green = oneUiBadgeColors("green")
    val orange = oneUiBadgeColors("orange")
    val teal = oneUiBadgeColors("teal")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 16.dp, bottom = 104.dp),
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
            "عقلي v2.0.0 • One UI • com.alisalah.mind",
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
