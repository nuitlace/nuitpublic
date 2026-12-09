package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.ScanRecordEntity
import com.example.data.local.TrainedProfileEntity
import com.example.engine.PerceptualHashEngine
import com.example.ui.AdvisorUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdvisorScreen(
    profiles: List<TrainedProfileEntity>,
    scanRecords: List<ScanRecordEntity>,
    query: String,
    advisorState: AdvisorUiState,
    onQueryChange: (String) -> Unit,
    onAskAdvisor: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTargetTab by remember { mutableIntStateOf(0) } // 0 = Telefon, 1 = Bulut
    val totalDeleted = scanRecords.sumOf { it.deletedCount }
    val totalFreedBytes = scanRecords.sumOf { it.estimatedBytesSaved }

    val quickPrompts = listOf(
        "Telefon ve bulut (Drive/GCS) için otomatik benzer fotoğraf tarama mimarisi nasıl kurulur?",
        "Sadece 3-5 örnek görselle model eğitmeden (few-shot) yüksek doğruluk nasıl alınır?",
        "dHash Hamming mesafesi + Gemini doğrulaması hibrit algoritması nasıl çalıştırılır?",
        "Cloud Run / Cloud Functions üzerinde çalışacak Python tarama ve silme taslağı yaz"
    )

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Bulut & Algoritma Laboratuvarı",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        text = "Telefon ve bulut depoları için çalışan hibrit mimari + Gemini 4 Carbon (High Thinking) danışmanı",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricTile(
                        title = "Eğitilen Profil",
                        value = "${profiles.size}",
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        title = "Silinen Kopya",
                        value = "$totalDeleted",
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        title = "Açılan Alan",
                        value = PerceptualHashEngine.formatBytes(totalFreedBytes),
                        modifier = Modifier.weight(1f)
                    )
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
                        Text(
                            text = "Algoritma Nasıl Çalışır & Çalıştırılır?",
                            style = MaterialTheme.typography.titleLarge
                        )

                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            SegmentedButton(
                                selected = selectedTargetTab == 0,
                                onClick = { selectedTargetTab = 0 },
                                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                                icon = {
                                    Icon(Icons.Filled.PhoneAndroid, contentDescription = null)
                                }
                            ) {
                                Text("Telefon (Android)")
                            }
                            SegmentedButton(
                                selected = selectedTargetTab == 1,
                                onClick = { selectedTargetTab = 1 },
                                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                                icon = {
                                    Icon(Icons.Filled.CloudQueue, contentDescription = null)
                                }
                            ) {
                                Text("Bulut (Drive / Cloud)")
                            }
                        }

                        if (selectedTargetTab == 0) {
                            PipelineStepRow("1", "Few-Shot Eğitim", "2–5 örnek görselden 64-bit dHash, aHash ve renk histogramı çıkarılır; Gemini 4 Neon ortak görsel imzayı özetler.")
                            PipelineStepRow("2", "Hızlı Ön Eleme (O(N))", "Seçilen galeri öğelerinin dHash'i milisaniyede hesaplanır; Hamming mesafesi ≤ 14 olanlar aday seçilir.")
                            PipelineStepRow("3", "Semantik Doğrulama", "Sadece eşleşen adaylar Gemini 4 Neon'a gönderilir; yanlış pozitifler elenir.")
                            PipelineStepRow("4", "Güvenli Silme", "MediaStore.createDeleteRequest ile Android sistem onay penceresi açılarak dosyalar kalıcı/çöpe silinir.")
                        } else {
                            PipelineStepRow("1", "Bulut İndeksleme", "Google Cloud Storage / Drive'a düşen her yeni dosya Cloud Function tetikleyicisiyle 9x8 dHash + Vektör Embedding alır.")
                            PipelineStepRow("2", "Örnek Tabanlı Sorgu", "Eğittiğiniz 2–5 görselin ortalama imzası Firestore/Vertex AI Vector Search içinde en yakın komşu (k-NN) ile taranır.")
                            PipelineStepRow("3", "AI Onay & Karantina", "Yüksek skorlu adaylar Gemini 4 Neon ile doğrulanır; doğrudan silmek yerine önce 'Karantina / Çöp' klasörüne taşınır.")
                            PipelineStepRow("4", "Zamanlanmış Çalıştırma", "Cloud Scheduler + Cloud Run ile haftalık otomatik tarama raporları oluşturulur.")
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
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Psychology,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column {
                                Text(
                                    text = "Gemini 4 Carbon — Derin Düşünme Modu",
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = "ThinkingLevel.HIGH • Karmaşık algoritma, Python/Kotlin ve bulut mimari soruları",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            quickPrompts.forEach { preset ->
                                AssistChip(
                                    onClick = { onAskAdvisor(preset) },
                                    label = {
                                        Text(
                                            text = preset,
                                            maxLines = 2
                                        )
                                    }
                                )
                            }
                        }

                        OutlinedTextField(
                            value = query,
                            onValueChange = onQueryChange,
                            label = { Text("Algoritma veya Bulut Sorunuz") },
                            placeholder = { Text("Örn: 50.000 bulut fotoğrafı için Python + dHash + Gemini scripti nasıl yazılır?") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("advisor_query_input")
                        )

                        Button(
                            onClick = { onAskAdvisor(null) },
                            enabled = advisorState !is AdvisorUiState.Thinking && advisorState !is AdvisorUiState.Streaming,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("advisor_send_button")
                        ) {
                            if (advisorState is AdvisorUiState.Thinking) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Derin Düşünülüyor (Gemini 4 Carbon)...")
                            } else {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Derin Analiz Al (Thinking HIGH)")
                            }
                        }

                        when (advisorState) {
                            AdvisorUiState.Idle -> Unit
                            AdvisorUiState.Thinking -> {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Gemini 4 Carbon (ThinkingLevel.HIGH) telefon + bulut mimarinizi planlıyor...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }
                            is AdvisorUiState.Streaming -> {
                                AdvisorAnswerCard(text = advisorState.text, isStreaming = true)
                            }
                            is AdvisorUiState.Success -> {
                                AdvisorAnswerCard(text = advisorState.text, isStreaming = false)
                            }
                            is AdvisorUiState.Error -> {
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = advisorState.message,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    title: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PipelineStepRow(stepNumber: String, title: String, detail: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = MaterialTheme.shapes.extraSmall,
            modifier = Modifier.size(26.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = stepNumber,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun AdvisorAnswerCard(text: String, isStreaming: Boolean) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = if (isStreaming) "Yanıt Akışı (Gemini 4 Carbon)..." else "Mimari & Algoritma Yanıtı",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                if (isStreaming) {
                    CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.5.dp)
                }
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge
            )
        }
    }
}
