package com.example.ui.screens

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FilterCenterFocus
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.local.TrainedProfileEntity
import com.example.engine.PerceptualHashEngine
import com.example.ui.ActionStatus
import com.example.ui.ScannedMediaItem
import com.example.ui.ScannerUiState

@Composable
fun ScannerScreen(
    state: ScannerUiState,
    profiles: List<TrainedProfileEntity>,
    onSelectProfile: (TrainedProfileEntity?) -> Unit,
    onThresholdChange: (Int) -> Unit,
    onMediaPicked: (List<Uri>) -> Unit,
    onToggleSelectDelete: (Uri) -> Unit,
    onVerifyItemAi: (Uri) -> Unit,
    onBatchVerifyAi: () -> Unit,
    onRequestDeleteSelected: () -> Unit,
    onSystemDeleteResult: (Boolean) -> Unit,
    onClearResults: () -> Unit,
    modifier: Modifier = Modifier
) {
    val batchMediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 30)
    ) { uris ->
        if (uris.isNotEmpty()) {
            onMediaPicked(uris)
        }
    }

    val singleVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onMediaPicked(listOf(uri))
        }
    }

    val systemDeleteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        onSystemDeleteResult(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(state.pendingDeleteIntentSender) {
        val sender = state.pendingDeleteIntentSender
        if (sender != null) {
            systemDeleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
        }
    }

    val selectedCount = state.items.count { it.isSelectedForDelete }
    val selectedBytes = state.items.filter { it.isSelectedForDelete }.sumOf { it.sizeBytes }
    val matchedCount = state.items.count { it.similarityPercent >= state.thresholdPercent }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Akıllı Tarama & Temizlik",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        text = "Aşama 1: Hızlı dHash/aHash ön taraması • Aşama 2: Gemini 4 Neon görsel & video doğrulaması",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Hedef Karşılaştırma Modu",
                        style = MaterialTheme.typography.labelLarge
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = state.selectedProfileId == null,
                                onClick = { onSelectProfile(null) },
                                label = { Text("Otomatik Kopya Kümeleme") }
                            )
                        }
                        items(profiles, key = { it.id }) { profile ->
                            FilterChip(
                                selected = state.selectedProfileId == profile.id,
                                onClick = { onSelectProfile(profile) },
                                label = { Text(profile.name) }
                            )
                        }
                    }
                }
            }

            item {
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    batchMediaPicker.launch(
                                        PickVisualMediaRequest(
                                            ActivityResultContracts.PickVisualMedia.ImageAndVideo
                                        )
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("pick_scan_media_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PhotoLibrary,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Medya Seç & Tara")
                            }

                            FilledTonalButton(
                                onClick = {
                                    singleVideoPicker.launch(
                                        PickVisualMediaRequest(
                                            ActivityResultContracts.PickVisualMedia.VideoOnly
                                        )
                                    )
                                },
                                modifier = Modifier
                                    .height(50.dp)
                                    .testTag("pick_single_video_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Videocam,
                                    contentDescription = "Video analiz et",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Video")
                            }
                        }

                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Benzerlik Eşiği",
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Text(
                                    text = "%${state.thresholdPercent}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = state.thresholdPercent.toFloat(),
                                onValueChange = { onThresholdChange(it.toInt()) },
                                valueRange = 50f..96f,
                                modifier = Modifier.testTag("threshold_slider")
                            )
                        }

                        AnimatedVisibility(visible = state.status !is ActionStatus.Idle) {
                            StatusBanner(status = state.status)
                        }
                    }
                }
            }

            if (state.items.isNotEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${state.items.size} Taranan • $matchedCount Eşleşen",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Silinecek: $selectedCount (${PerceptualHashEngine.formatBytes(selectedBytes)})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = onBatchVerifyAi,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("batch_verify_ai_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("AI Doğrula (Neon)")
                                }

                                Button(
                                    onClick = onRequestDeleteSelected,
                                    enabled = selectedCount > 0,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        contentColor = MaterialTheme.colorScheme.onError
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("delete_selected_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Delete,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Seçilileri Sil ($selectedCount)")
                                }
                            }

                            OutlinedButton(
                                onClick = onClearResults,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Tarama Listesini Temizle")
                            }
                        }
                    }
                }

                items(state.items, key = { it.uri.toString() }) { item ->
                    ScannedMediaCard(
                        item = item,
                        threshold = state.thresholdPercent,
                        onToggleDelete = { onToggleSelectDelete(item.uri) },
                        onVerifyAi = { onVerifyItemAi(item.uri) }
                    )
                }
            } else {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.FilterCenterFocus,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = "Taramaya Başlamak İçin Medya Seçin",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Google Play gizlilik kurallarına uygun sıfır-izinli Fotoğraf Seçici ile galerinizden fotoğraf veya video seçin. Sistem önce milisaniyeler içinde dHash karşılaştırması yapar, ardından Gemini 4 Neon ile doğrulayıp güvenle silmenizi sağlar.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScannedMediaCard(
    item: ScannedMediaItem,
    threshold: Int,
    onToggleDelete: () -> Unit,
    onVerifyAi: () -> Unit
) {
    val isMatch = item.similarityPercent >= threshold
    val matchColor = when {
        item.similarityPercent >= 82 -> MaterialTheme.colorScheme.error
        isMatch -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.secondary
    }

    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (item.isSelectedForDelete) {
                    Modifier.border(
                        width = 1.5.dp,
                        color = MaterialTheme.colorScheme.error,
                        shape = MaterialTheme.shapes.medium
                    )
                } else Modifier
            ),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .clip(MaterialTheme.shapes.small)
                ) {
                    AsyncImage(
                        model = item.uri,
                        contentDescription = item.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (item.isVideo) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(4.dp)
                                .background(
                                    Color.Black.copy(alpha = 0.72f),
                                    RoundedCornerShape(6.dp)
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "VIDEO",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = item.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${PerceptualHashEngine.formatBytes(item.sizeBytes)} • dHash: ${item.signature.dHashHex.take(8)}… • H:${item.hammingDistance}/64",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LinearProgressIndicator(
                            progress = { (item.similarityPercent / 100f).coerceIn(0f, 1f) },
                            color = matchColor,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier
                                .weight(1f)
                                .height(6.dp)
                                .clip(CircleShape)
                        )
                        Text(
                            text = "%${item.similarityPercent}",
                            style = MaterialTheme.typography.labelMedium,
                            color = matchColor,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Checkbox(
                    checked = item.isSelectedForDelete,
                    onCheckedChange = { onToggleDelete() }
                )
            }

            if (item.aiImageResult != null) {
                val res = item.aiImageResult
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Gemini 4 Neon: ${res.detectedSubject} (${res.qualityVerdict})",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "AI Benzerlik: %${res.aiSimilarityScore} • ${if (res.shouldDeleteSuggestion) "Silinebilir Kopya/Benzer" else "Korunması Önerilir"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (res.shouldDeleteSuggestion) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                        )
                        if (res.explanation.isNotBlank()) {
                            Text(
                                text = res.explanation,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (item.aiVideoResult != null) {
                val v = item.aiVideoResult
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Gemini 4 Neon Video Analizi (Benzerlik: %${v.similarityScore})",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = v.summary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (v.keyMoments.isNotEmpty()) {
                            Text(
                                text = "Öne Çıkan Anlar: ${v.keyMoments.joinToString(" • ")}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "Kalite: ${v.visualQuality} — ${v.cleanupAdvice}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (v.matchesTargetProfile) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }

            if (!item.aiError.isNullOrBlank()) {
                Text(
                    text = item.aiError,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }

            FilledTonalButton(
                onClick = onVerifyAi,
                enabled = !item.isAnalyzingAi,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ai_verify_item_button")
            ) {
                if (item.isAnalyzingAi) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Gemini 4 Neon Analiz Ediyor...")
                } else {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (item.isVideo) "Videoyu Analiz Et (Gemini 4 Neon)" else "Fotoğrafı İncele (Gemini 4 Neon)")
                }
            }
        }
    }
}
