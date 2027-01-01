package com.alisalah.mind

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.alisalah.mind.data.local.SourceType
import com.alisalah.mind.ui.theme.AliSalahMindTheme
import kotlinx.coroutines.launch

class ShareReceiverActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as MindApp
        val settings = app.settingsStore.load()

        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().trim()
        val sharedSubject = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty().trim()
        val sharedUris = extractSharedUris(intent)

        if (sharedText.isEmpty() && sharedUris.isEmpty()) {
            Toast.makeText(this, "لم يتم العثور على محتوى للمشاركة", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        setContent {
            AliSalahMindTheme(themeMode = settings.themeMode) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    ShareSaveOverlay(
                        app = app,
                        sharedSubject = sharedSubject,
                        sharedText = sharedText,
                        sharedUris = sharedUris,
                        onDone = { msg ->
                            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                            finish()
                        },
                        onCancel = { finish() }
                    )
                }
            }
        }
    }

    private fun extractSharedUris(intent: Intent): List<Uri> {
        return when (intent.action) {
            Intent.ACTION_SEND -> {
                val single = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                listOfNotNull(single)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                list?.filterNotNull().orEmpty()
            }
            else -> emptyList()
        }
    }
}

@Composable
private fun ShareSaveOverlay(
    app: MindApp,
    sharedSubject: String,
    sharedText: String,
    sharedUris: List<Uri>,
    onDone: (String) -> Unit,
    onCancel: () -> Unit
) {
    val collections by app.repository.collectionsFlow.collectAsState(initial = emptyList())
    var selectedCollectionId by remember { mutableLongStateOf(1L) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(collections) {
        if (collections.isNotEmpty() && collections.none { it.id == selectedCollectionId }) {
            selectedCollectionId = collections.first().id
        }
    }

    val isUrl = sharedUris.isEmpty() &&
        Regex("^https?://\\S+$", RegexOption.IGNORE_CASE).matches(sharedText)

    val previewText = when {
        sharedUris.size == 1 -> "ملف / صورة / صوت مشارك (1 عنصر)"
        sharedUris.size > 1 -> "مشاركة متعددة (${sharedUris.size} ملفات)"
        isUrl -> sharedText
        else -> sharedText.take(180)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f)),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
        ) {
            Column(modifier = Modifier.padding(22.dp)) {
                Text(
                    text = "حفظ في عقلي",
                    style = MaterialTheme.typography.titleLarge
                )
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = previewText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text("اختر القسم:", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    collections.forEach { col ->
                        FilterChip(
                            selected = col.id == selectedCollectionId,
                            onClick = { selectedCollectionId = col.id },
                            label = { Text(col.name) }
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
                if (saving) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator()
                        Spacer(Modifier.padding(6.dp))
                        Text("جارٍ الحفظ والفهرسة...")
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = onCancel) { Text("إلغاء") }
                        Spacer(Modifier.padding(4.dp))
                        Button(
                            shape = RoundedCornerShape(14.dp),
                            onClick = {
                                saving = true
                                scope.launch {
                                    val settings = app.settingsStore.load()
                                    val msg = when {
                                        sharedUris.isNotEmpty() -> {
                                            var ok = 0
                                            sharedUris.forEach { uri ->
                                                app.repository.ingestUri(uri, selectedCollectionId, settings)
                                                    .onSuccess { ok++ }
                                            }
                                            "تم حفظ $ok عنصر في عقلي ✓"
                                        }
                                        isUrl -> {
                                            app.repository.ingestUrl(sharedText, selectedCollectionId)
                                                .fold(
                                                    onSuccess = { "تم حفظ الرابط وجلب محتواه ✓" },
                                                    onFailure = { it.message ?: "تعذر حفظ الرابط" }
                                                )
                                        }
                                        else -> {
                                            app.repository.addTextKnowledge(
                                                title = sharedSubject,
                                                content = sharedText,
                                                collectionId = selectedCollectionId,
                                                sourceType = SourceType.CLIPBOARD
                                            )
                                            "تم حفظ النص في عقلي ✓"
                                        }
                                    }
                                    onDone(msg)
                                }
                            }
                        ) {
                            Text("حفظ", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
