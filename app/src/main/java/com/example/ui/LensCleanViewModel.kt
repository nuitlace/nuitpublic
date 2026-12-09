package com.example.ui

import android.app.Application
import android.app.RecoverableSecurityException
import android.content.Intent
import android.content.IntentSender
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.ImageAnalysisResult
import com.example.ai.LensCleanAiService
import com.example.ai.VideoAnalysisResult
import com.example.ai.cloudAiMessage
import com.example.data.local.LensCleanDatabase
import com.example.data.local.ScanRecordEntity
import com.example.data.local.TrainedProfileEntity
import com.example.engine.PerceptualHashEngine
import com.example.engine.VisualSignature
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

private const val TAG = "LensCleanViewModel"

sealed interface ActionStatus {
    data object Idle : ActionStatus
    data class Loading(val message: String) : ActionStatus
    data class Success(val message: String) : ActionStatus
    data class Error(val message: String) : ActionStatus
}

sealed interface AdvisorUiState {
    data object Idle : AdvisorUiState
    data object Thinking : AdvisorUiState
    data class Streaming(val text: String) : AdvisorUiState
    data class Success(val text: String) : AdvisorUiState
    data class Error(val message: String) : AdvisorUiState
}

data class ScannedMediaItem(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long,
    val mimeType: String,
    val isVideo: Boolean,
    val durationMs: Long,
    val signature: VisualSignature,
    val similarityPercent: Int,
    val hammingDistance: Int,
    val isSelectedForDelete: Boolean,
    val aiImageResult: ImageAnalysisResult? = null,
    val aiVideoResult: VideoAnalysisResult? = null,
    val isAnalyzingAi: Boolean = false,
    val aiError: String? = null
)

data class TrainerUiState(
    val draftName: String = "",
    val draftNotes: String = "",
    val draftSampleUris: List<Uri> = emptyList(),
    val draftThresholdPercent: Int = 76,
    val status: ActionStatus = ActionStatus.Idle
)

data class ScannerUiState(
    val selectedProfileId: Long? = null,
    val thresholdPercent: Int = 75,
    val items: List<ScannedMediaItem> = emptyList(),
    val status: ActionStatus = ActionStatus.Idle,
    val pendingDeleteIntentSender: IntentSender? = null,
    val pendingDeleteUris: List<Uri> = emptyList()
)

class LensCleanViewModel(application: Application) : AndroidViewModel(application) {

    private val dao = LensCleanDatabase.getInstance(application).dao()
    private val aiService = LensCleanAiService()

    val profiles: StateFlow<List<TrainedProfileEntity>> = dao.observeProfiles()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val scanRecords: StateFlow<List<ScanRecordEntity>> = dao.observeScanRecords()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _trainerState = MutableStateFlow(TrainerUiState())
    val trainerState: StateFlow<TrainerUiState> = _trainerState.asStateFlow()

    private val _scannerState = MutableStateFlow(ScannerUiState())
    val scannerState: StateFlow<ScannerUiState> = _scannerState.asStateFlow()

    private val _advisorState = MutableStateFlow<AdvisorUiState>(AdvisorUiState.Idle)
    val advisorState: StateFlow<AdvisorUiState> = _advisorState.asStateFlow()

    private val _advisorQuery = MutableStateFlow("")
    val advisorQuery: StateFlow<String> = _advisorQuery.asStateFlow()

    // --- Trainer Actions ---

    fun updateDraftName(value: String) {
        _trainerState.update { it.copy(draftName = value) }
    }

    fun updateDraftNotes(value: String) {
        _trainerState.update { it.copy(draftNotes = value) }
    }

    fun updateDraftThreshold(value: Int) {
        _trainerState.update { it.copy(draftThresholdPercent = value.coerceIn(55, 95)) }
    }

    fun setDraftSampleUris(uris: List<Uri>) {
        val merged = (_trainerState.value.draftSampleUris + uris)
            .distinctBy { it.toString() }
            .take(5)
        _trainerState.update { it.copy(draftSampleUris = merged, status = ActionStatus.Idle) }
    }

    fun removeDraftSample(uri: Uri) {
        _trainerState.update { state ->
            state.copy(draftSampleUris = state.draftSampleUris.filterNot { it == uri })
        }
    }

    fun clearTrainerStatus() {
        _trainerState.update { it.copy(status = ActionStatus.Idle) }
    }

    fun trainAndSaveProfile() {
        val state = _trainerState.value
        val name = state.draftName.trim()
        if (name.isBlank()) {
            _trainerState.update {
                it.copy(status = ActionStatus.Error("Lütfen profil için kısa bir ad girin (ör. Benzer Ekran Görüntüleri)."))
            }
            return
        }
        if (state.draftSampleUris.isEmpty()) {
            _trainerState.update {
                it.copy(status = ActionStatus.Error("Eğitmek için telefonunuzdan en az 1 (tercihen 2-5) örnek görsel seçin."))
            }
            return
        }

        viewModelScope.launch {
            _trainerState.update {
                it.copy(status = ActionStatus.Loading("Örneklerin dHash imzaları çıkarılıyor ve Gemini 4 Neon ile eğitiliyor..."))
            }
            try {
                val context = getApplication<Application>()
                val extracted = withContext(Dispatchers.IO) {
                    val bitmaps = mutableListOf<Bitmap>()
                    val signatures = mutableListOf<VisualSignature>()
                    val savedPaths = mutableListOf<String>()
                    val timestamp = System.currentTimeMillis()

                    state.draftSampleUris.forEachIndexed { idx, uri ->
                        try {
                            context.contentResolver.takePersistableUriPermission(
                                uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                        } catch (_: Exception) {
                        }
                        val bmp = PerceptualHashEngine.loadScaledBitmap(context, uri, maxDim = 768)
                        if (bmp != null) {
                            bitmaps.add(bmp)
                            signatures.add(PerceptualHashEngine.computeSignature(bmp))
                            val savedPath = PerceptualHashEngine.saveLocalSampleThumbnail(
                                context,
                                uri,
                                "sample_${timestamp}_$idx"
                            )
                            if (savedPath != null) {
                                savedPaths.add(savedPath)
                            }
                        }
                    }

                    // Pairwise self-similarity across the user's few-shot samples
                    val pairwiseScores = mutableListOf<Int>()
                    for (i in signatures.indices) {
                        for (j in i + 1 until signatures.size) {
                            pairwiseScores.add(
                                PerceptualHashEngine.compareSignatures(signatures[i], signatures[j]).overallPercent
                            )
                        }
                    }
                    val avgSelfSim = if (pairwiseScores.isNotEmpty()) pairwiseScores.average().toInt() else 85

                    Triple(bitmaps, Pair(signatures, savedPaths), avgSelfSim)
                }

                val bitmaps = extracted.first
                val signatures = extracted.second.first
                val savedPaths = extracted.second.second
                val avgSelfSim = extracted.third

                if (signatures.isEmpty()) {
                    _trainerState.update {
                        it.copy(status = ActionStatus.Error("Seçilen görseller okunamadı. Lütfen farklı görseller deneyin."))
                    }
                    return@launch
                }

                var aiError: String? = null
                val aiInsight = try {
                    aiService.trainProfileFromSamples(
                        profileName = name,
                        userNotes = state.draftNotes.trim(),
                        sampleBitmaps = bitmaps,
                        avgSelfSimilarityPercent = avgSelfSim
                    )
                } catch (e: TimeoutCancellationException) {
                    aiError = "Bulut AI zaman aşımına uğradı."
                    null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Cloud training failed; saving the local profile", e)
                    aiError = e.cloudAiMessage("Bulut AI analizi tamamlanamadı.")
                    null
                }

                val threshold = aiInsight?.suggestedThresholdPercent ?: state.draftThresholdPercent
                val fullSummary = if (aiInsight != null) {
                    val markers = aiInsight.visualMarkers
                    if (markers.isEmpty()) aiInsight.summary
                    else "${aiInsight.summary}\nİşaretçiler: ${markers.joinToString(" • ")}"
                } else {
                    "Yerel görsel benzerlik profili (${signatures.size} örnek)."
                }

                val sigJson = JSONArray().apply {
                    signatures.forEach { put(it.toJson()) }
                }.toString()
                val pathJson = JSONArray().apply {
                    savedPaths.forEach { put(it) }
                }.toString()

                val entity = TrainedProfileEntity(
                    name = name,
                    description = state.draftNotes.trim().ifBlank { "Özel görsel benzerlik profili (${signatures.size} örnek)" },
                    thresholdPercent = threshold,
                    signaturesJson = sigJson,
                    samplePathsJson = pathJson,
                    aiProfileSummary = fullSummary,
                    createdAtMillis = System.currentTimeMillis()
                )
                val newId = withContext(Dispatchers.IO) { dao.insertProfile(entity) }

                _trainerState.value = TrainerUiState(
                    status = ActionStatus.Success(
                        if (aiError == null) {
                            "\"$name\" profili ${signatures.size} örnekle eğitildi (Önerilen eşik: %$threshold)."
                        } else {
                            "\"$name\" profili cihazda kaydedildi (Eşik: %$threshold). $aiError"
                        }
                    )
                )
                _scannerState.update {
                    it.copy(
                        selectedProfileId = newId,
                        thresholdPercent = threshold
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed training profile", e)
                _trainerState.update {
                    it.copy(status = ActionStatus.Error(e.localizedMessage ?: "Profil eğitilirken hata oluştu."))
                }
            }
        }
    }

    fun deleteProfile(profile: TrainedProfileEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            profile.parsedSamplePaths().forEach { path ->
                runCatching { File(path).delete() }
            }
            dao.deleteProfile(profile)
            if (_scannerState.value.selectedProfileId == profile.id) {
                _scannerState.update { it.copy(selectedProfileId = null) }
            }
        }
    }

    // --- Scanner Actions ---

    fun selectScanProfile(profile: TrainedProfileEntity?) {
        _scannerState.update { state ->
            val newThreshold = profile?.thresholdPercent ?: 78
            val updatedItems = recomputeSimilarities(state.items, profile, newThreshold)
            state.copy(
                selectedProfileId = profile?.id,
                thresholdPercent = newThreshold,
                items = updatedItems
            )
        }
    }

    fun updateScanThreshold(newThreshold: Int) {
        val clamped = newThreshold.coerceIn(50, 96)
        _scannerState.update { state ->
            val updated = state.items.map { item ->
                item.copy(isSelectedForDelete = item.similarityPercent >= clamped)
            }
            state.copy(thresholdPercent = clamped, items = updated)
        }
    }

    fun scanPickedMedia(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val activeProfile = profiles.value.firstOrNull { it.id == _scannerState.value.selectedProfileId }
        val threshold = _scannerState.value.thresholdPercent

        viewModelScope.launch {
            _scannerState.update {
                it.copy(status = ActionStatus.Loading("${uris.size} medya öğesi algısal hash (dHash) ile taranıyor..."))
            }
            try {
                val context = getApplication<Application>()
                val rawScanned = withContext(Dispatchers.IO) {
                    uris.mapNotNull { uri ->
                        val meta = PerceptualHashEngine.queryMediaFileMetadata(context, uri)
                        if (meta.isVideo) {
                            val (frames, duration) = PerceptualHashEngine.extractVideoKeyframes(context, uri, 3)
                            val primaryFrame = frames.firstOrNull() ?: return@mapNotNull null
                            val sig = PerceptualHashEngine.computeSignature(primaryFrame)
                            ScannedMediaItem(
                                uri = uri,
                                displayName = meta.displayName,
                                sizeBytes = meta.sizeBytes,
                                mimeType = meta.mimeType,
                                isVideo = true,
                                durationMs = duration,
                                signature = sig,
                                similarityPercent = 0,
                                hammingDistance = 64,
                                isSelectedForDelete = false
                            )
                        } else {
                            val bmp = PerceptualHashEngine.loadScaledBitmap(context, uri, maxDim = 640)
                                ?: return@mapNotNull null
                            val sig = PerceptualHashEngine.computeSignature(bmp)
                            ScannedMediaItem(
                                uri = uri,
                                displayName = meta.displayName,
                                sizeBytes = meta.sizeBytes,
                                mimeType = meta.mimeType,
                                isVideo = false,
                                durationMs = 0L,
                                signature = sig,
                                similarityPercent = 0,
                                hammingDistance = 64,
                                isSelectedForDelete = false
                            )
                        }
                    }
                }

                val scored = recomputeSimilarities(rawScanned, activeProfile, threshold)
                val matchCount = scored.count { it.similarityPercent >= threshold }

                withContext(Dispatchers.IO) {
                    dao.insertScanRecord(
                        ScanRecordEntity(
                            profileName = activeProfile?.name ?: "Otomatik Benzerlik",
                            scannedCount = scored.size,
                            matchedCount = matchCount,
                            deletedCount = 0,
                            estimatedBytesSaved = 0L,
                            timestampMillis = System.currentTimeMillis()
                        )
                    )
                }

                _scannerState.update {
                    it.copy(
                        items = scored,
                        status = ActionStatus.Success(
                            "${scored.size} öğe tarandı. Eşik (%$threshold) üzerinde $matchCount benzer aday bulundu."
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error scanning media", e)
                _scannerState.update {
                    it.copy(status = ActionStatus.Error(e.localizedMessage ?: "Medya taranırken hata oluştu."))
                }
            }
        }
    }

    private fun recomputeSimilarities(
        items: List<ScannedMediaItem>,
        activeProfile: TrainedProfileEntity?,
        threshold: Int
    ): List<ScannedMediaItem> {
        if (items.isEmpty()) return emptyList()
        val refSignatures = activeProfile?.parsedSignatures().orEmpty()

        return if (refSignatures.isNotEmpty()) {
            items.map { item ->
                val breakdown = PerceptualHashEngine.bestMatchAgainstSamples(item.signature, refSignatures)
                item.copy(
                    similarityPercent = breakdown.overallPercent,
                    hammingDistance = breakdown.hammingDistance,
                    isSelectedForDelete = breakdown.overallPercent >= threshold
                )
            }.sortedByDescending { it.similarityPercent }
        } else {
            // Pairwise duplicate cluster mode: compare each item against others, keep largest file unselected
            val scored = items.mapIndexed { idx, item ->
                var bestSim = 0
                var bestHamming = 64
                var bestPartnerIdx = -1
                for (otherIdx in items.indices) {
                    if (idx == otherIdx) continue
                    val b = PerceptualHashEngine.compareSignatures(item.signature, items[otherIdx].signature)
                    if (b.overallPercent > bestSim) {
                        bestSim = b.overallPercent
                        bestHamming = b.hammingDistance
                        bestPartnerIdx = otherIdx
                    }
                }
                val isSmallerCopy = if (bestPartnerIdx >= 0 && bestSim >= threshold) {
                    val partner = items[bestPartnerIdx]
                    item.sizeBytes < partner.sizeBytes || (item.sizeBytes == partner.sizeBytes && idx > bestPartnerIdx)
                } else false

                item.copy(
                    similarityPercent = bestSim,
                    hammingDistance = bestHamming,
                    isSelectedForDelete = isSmallerCopy
                )
            }
            scored.sortedByDescending { it.similarityPercent }
        }
    }

    fun toggleItemDeleteSelection(uri: Uri) {
        _scannerState.update { state ->
            val updated = state.items.map { item ->
                if (item.uri == uri) item.copy(isSelectedForDelete = !item.isSelectedForDelete) else item
            }
            state.copy(items = updated)
        }
    }

    fun selectBestMatchesOnly() {
        val threshold = _scannerState.value.thresholdPercent
        _scannerState.update { state ->
            val updated = state.items.map { item ->
                item.copy(isSelectedForDelete = item.similarityPercent >= threshold)
            }
            state.copy(items = updated)
        }
    }

    fun clearScanResults() {
        _scannerState.update { it.copy(items = emptyList(), status = ActionStatus.Idle) }
    }

    fun verifyItemWithGeminiNeon(uri: Uri) {
        val targetItem = _scannerState.value.items.firstOrNull { it.uri == uri } ?: return
        val activeProfile = profiles.value.firstOrNull { it.id == _scannerState.value.selectedProfileId }

        viewModelScope.launch {
            updateItemState(uri) { it.copy(isAnalyzingAi = true, aiError = null) }
            try {
                val context = getApplication<Application>()
                val refBitmaps = withContext(Dispatchers.IO) {
                    activeProfile?.parsedSamplePaths().orEmpty().take(3).mapNotNull {
                        PerceptualHashEngine.loadLocalBitmap(it)
                    }
                }

                if (targetItem.isVideo) {
                    val (videoBytes, keyframes, duration) = withContext(Dispatchers.IO) {
                        val bytes = PerceptualHashEngine.readUriBytesUnderLimit(context, uri)
                        val (frames, dur) = if (bytes == null) {
                            PerceptualHashEngine.extractVideoKeyframes(context, uri, 3)
                        } else {
                            emptyList<Bitmap>() to targetItem.durationMs
                        }
                        Triple(bytes, frames, dur)
                    }
                    val result = aiService.analyzeVideoContent(
                        videoBytes = videoBytes,
                        mimeType = targetItem.mimeType,
                        keyframes = keyframes,
                        referenceBitmaps = refBitmaps,
                        profileName = activeProfile?.name,
                        durationMs = duration
                    )
                    updateItemState(uri) {
                        it.copy(
                            isAnalyzingAi = false,
                            aiVideoResult = result,
                            similarityPercent = maxOf(it.similarityPercent, result.similarityScore),
                            isSelectedForDelete = if (result.matchesTargetProfile) true else it.isSelectedForDelete
                        )
                    }
                } else {
                    val bmp = withContext(Dispatchers.IO) {
                        PerceptualHashEngine.loadScaledBitmap(context, uri, maxDim = 768)
                    }
                    if (bmp == null) {
                        updateItemState(uri) {
                            it.copy(isAnalyzingAi = false, aiError = "Görsel dosyası açılamadı.")
                        }
                        return@launch
                    }
                    val result = aiService.analyzeAndCompareImage(
                        candidateBitmap = bmp,
                        referenceBitmaps = refBitmaps,
                        profileName = activeProfile?.name,
                        profileSummary = activeProfile?.aiProfileSummary,
                        hashSimilarityPercent = targetItem.similarityPercent
                    )
                    updateItemState(uri) {
                        it.copy(
                            isAnalyzingAi = false,
                            aiImageResult = result,
                            similarityPercent = ((it.similarityPercent + result.aiSimilarityScore) / 2),
                            isSelectedForDelete = result.shouldDeleteSuggestion
                        )
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Gemini 4 Neon analysis timed out", e)
                updateItemState(uri) {
                    it.copy(isAnalyzingAi = false, aiError = "AI analizi zaman aşımına uğradı.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Gemini 4 Neon analysis failed", e)
                updateItemState(uri) {
                    it.copy(isAnalyzingAi = false, aiError = e.cloudAiMessage("AI doğrulaması başarısız."))
                }
            }
        }
    }

    fun verifyTopMatchesWithGeminiNeon() {
        val candidates = _scannerState.value.items
            .filter { it.similarityPercent >= _scannerState.value.thresholdPercent && it.aiImageResult == null && it.aiVideoResult == null }
            .take(5)
        if (candidates.isEmpty()) {
            _scannerState.update {
                it.copy(status = ActionStatus.Error("Doğrulanacak yeni eşleşen aday bulunamadı."))
            }
            return
        }
        candidates.forEach { item ->
            verifyItemWithGeminiNeon(item.uri)
        }
    }

    private fun updateItemState(uri: Uri, transform: (ScannedMediaItem) -> ScannedMediaItem) {
        _scannerState.update { state ->
            state.copy(items = state.items.map { if (it.uri == uri) transform(it) else it })
        }
    }

    fun requestDeleteSelectedMedia() {
        val selected = _scannerState.value.items.filter { it.isSelectedForDelete }
        if (selected.isEmpty()) {
            _scannerState.update {
                it.copy(status = ActionStatus.Error("Silmek için en az bir fotoğraf veya video seçin."))
            }
            return
        }

        val context = getApplication<Application>()
        val uris = selected.map { it.uri }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val pendingIntent = MediaStore.createDeleteRequest(context.contentResolver, uris)
                _scannerState.update {
                    it.copy(
                        pendingDeleteIntentSender = pendingIntent.intentSender,
                        pendingDeleteUris = uris
                    )
                }
                return
            } catch (e: Exception) {
                Log.w(TAG, "MediaStore.createDeleteRequest unavailable for URIs, trying direct delete", e)
            }
        }

        // Fallback for older APIs or non-MediaStore URIs
        viewModelScope.launch {
            var deletedCount = 0
            var freedBytes = 0L
            withContext(Dispatchers.IO) {
                selected.forEach { item ->
                    try {
                        val rows = context.contentResolver.delete(item.uri, null, null)
                        if (rows > 0) {
                            deletedCount++
                            freedBytes += item.sizeBytes
                        }
                    } catch (sec: SecurityException) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && sec is RecoverableSecurityException) {
                            _scannerState.update {
                                it.copy(
                                    pendingDeleteIntentSender = sec.userAction.actionIntent.intentSender,
                                    pendingDeleteUris = listOf(item.uri)
                                )
                            }
                        } else {
                            Log.w(TAG, "SecurityException deleting ${item.uri}", sec)
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed deleting ${item.uri}", e)
                    }
                }
            }
            if (deletedCount > 0) {
                finalizeDeletion(uris.take(deletedCount), freedBytes)
            } else if (_scannerState.value.pendingDeleteIntentSender == null) {
                _scannerState.update {
                    it.copy(
                        status = ActionStatus.Error(
                            "Seçilen Fotoğraf Seçici URI'ları salt-okunur olabilir; cihaz galerisinde doğrudan silme için MediaStore izni gerekir."
                        )
                    )
                }
            }
        }
    }

    fun onSystemDeleteResult(approved: Boolean) {
        val pendingUris = _scannerState.value.pendingDeleteUris
        _scannerState.update {
            it.copy(pendingDeleteIntentSender = null, pendingDeleteUris = emptyList())
        }
        if (approved && pendingUris.isNotEmpty()) {
            val freed = _scannerState.value.items
                .filter { it.uri in pendingUris }
                .sumOf { it.sizeBytes }
            viewModelScope.launch {
                finalizeDeletion(pendingUris, freed)
            }
        } else if (!approved) {
            _scannerState.update {
                it.copy(status = ActionStatus.Idle)
            }
        }
    }

    private suspend fun finalizeDeletion(deletedUris: List<Uri>, freedBytes: Long) {
        val activeProfile = profiles.value.firstOrNull { it.id == _scannerState.value.selectedProfileId }
        withContext(Dispatchers.IO) {
            dao.insertScanRecord(
                ScanRecordEntity(
                    profileName = activeProfile?.name ?: "Otomatik Benzerlik",
                    scannedCount = _scannerState.value.items.size,
                    matchedCount = deletedUris.size,
                    deletedCount = deletedUris.size,
                    estimatedBytesSaved = freedBytes,
                    timestampMillis = System.currentTimeMillis()
                )
            )
        }
        _scannerState.update { state ->
            state.copy(
                items = state.items.filterNot { it.uri in deletedUris },
                status = ActionStatus.Success(
                    "${deletedUris.size} benzer medya silindi (~${PerceptualHashEngine.formatBytes(freedBytes)} alan açıldı)."
                )
            )
        }
    }

    // --- Advisor (Gemini 4 Carbon High Thinking) Actions ---

    fun updateAdvisorQuery(value: String) {
        _advisorQuery.value = value
    }

    fun askArchitectureAdvisor(customQuestion: String? = null) {
        val query = (customQuestion ?: _advisorQuery.value).trim()
        if (query.isBlank()) {
            _advisorState.value = AdvisorUiState.Error("Lütfen bir algoritma veya bulut/telefon tarama sorusu yazın.")
            return
        }
        if (customQuestion != null) {
            _advisorQuery.value = customQuestion
        }

        val profileList = profiles.value
        val contextSummary = buildString {
            appendLine("Kayıtlı eğitilmiş profil sayısı: ${profileList.size}")
            profileList.take(3).forEach { p ->
                appendLine("- Profil: ${p.name} (Eşik: %${p.thresholdPercent}, Örnek sayısı: ${p.parsedSignatures().size})")
            }
            val currentScan = _scannerState.value
            appendLine("Aktif tarama listesi: ${currentScan.items.size} öğe, Eşik: %${currentScan.thresholdPercent}")
        }

        viewModelScope.launch {
            _advisorState.value = AdvisorUiState.Thinking
            try {
                var finalResponse = ""
                aiService.streamHighThinkingAdvice(query, contextSummary).collect { streamed ->
                    finalResponse = streamed
                    _advisorState.value = AdvisorUiState.Streaming(streamed)
                }
                _advisorState.value = if (finalResponse.isNotBlank()) {
                    AdvisorUiState.Success(finalResponse)
                } else {
                    AdvisorUiState.Error("Model boş yanıt döndürdü.")
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Gemini 4 Carbon high-thinking timed out", e)
                _advisorState.value = AdvisorUiState.Error(
                    "Derin düşünme analizi zaman aşımına uğradı. Daha odaklı bir soru ile tekrar deneyin."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Gemini 4 Carbon advisor failed", e)
                _advisorState.value = AdvisorUiState.Error(
                    e.cloudAiMessage("Danışman yanıtı alınamadı.")
                )
            }
        }
    }
}
