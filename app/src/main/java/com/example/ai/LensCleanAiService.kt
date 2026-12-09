package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "LensCleanAiService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class TrainedProfileAiInsight(
    val summary: String,
    val visualMarkers: List<String>,
    val suggestedThresholdPercent: Int
)

data class ImageAnalysisResult(
    val detectedSubject: String,
    val isSimilarMatch: Boolean,
    val aiSimilarityScore: Int,
    val qualityVerdict: String,
    val shouldDeleteSuggestion: Boolean,
    val explanation: String
)

data class VideoAnalysisResult(
    val summary: String,
    val keyMoments: List<String>,
    val visualQuality: String,
    val matchesTargetProfile: Boolean,
    val similarityScore: Int,
    val cleanupAdvice: String
)

class LensCleanAiService {

    // Schemas
    private val profileTrainingSchema = Schema.obj(
        properties = mapOf(
            "summary" to Schema.string(
                description = "Concise Turkish summary of the shared visual characteristics of these sample images"
            ),
            "visualMarkers" to Schema.array(
                items = Schema.string(),
                description = "3 to 5 key visual markers (composition, colors, objects, UI elements, blur)"
            ),
            "suggestedThresholdPercent" to Schema.integer(
                description = "Recommended dHash similarity threshold between 60 and 92"
            )
        )
    )

    private val imageComparisonSchema = Schema.obj(
        properties = mapOf(
            "detectedSubject" to Schema.string(description = "Short Turkish description of what is in the photo"),
            "isSimilarMatch" to Schema.boolean(description = "True if candidate visually matches reference samples or target criteria"),
            "aiSimilarityScore" to Schema.integer(description = "Semantic visual similarity score from 0 to 100"),
            "qualityVerdict" to Schema.string(description = "Short Turkish quality assessment: Net, Bulanık, Karanlık, Ekran Görüntüsü, vb."),
            "shouldDeleteSuggestion" to Schema.boolean(description = "True if candidate appears redundant, duplicate, or matches deletion profile"),
            "explanation" to Schema.string(description = "Brief Turkish explanation of why it matches or differs")
        )
    )

    private val videoAnalysisSchema = Schema.obj(
        properties = mapOf(
            "summary" to Schema.string(description = "Concise Turkish summary of the video content and key information"),
            "keyMoments" to Schema.array(
                items = Schema.string(),
                description = "3 to 5 key scenes or visual moments observed in the video"
            ),
            "visualQuality" to Schema.string(description = "Turkish assessment of sharpness, camera stability, and lighting"),
            "matchesTargetProfile" to Schema.boolean(description = "True if the video visually matches the provided target profile"),
            "similarityScore" to Schema.integer(description = "0 to 100 similarity score against target profile or general redundancy"),
            "cleanupAdvice" to Schema.string(description = "Clear Turkish recommendation on whether to keep or delete the video")
        )
    )

    // Gemini 4 Hydrogen for Image & Video Understanding with ThinkingLevel.LOW
    private val neonProfileModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = profileTrainingSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }

    private val fallbackProfileModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = profileTrainingSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            }
        )
    }

    private val neonImageModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = imageComparisonSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }

    private val fallbackImageModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = imageComparisonSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            }
        )
    }

    private val neonVideoModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = videoAnalysisSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }

    private val fallbackVideoModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = videoAnalysisSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            }
        )
    }

    // Primary and fallback models for Architecture & Algorithm Advisor
    private val carbonHighThinkingModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }

    private val fallbackAdvisorModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            }
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        primaryTimeoutMs: Long = PRIMARY_TIMEOUT_MS,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(primaryTimeoutMs) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${primaryTimeoutMs}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    /**
     * Trains a few-shot visual profile using 1..5 user-provided reference bitmaps via gemini-4-neon.
     */
    suspend fun trainProfileFromSamples(
        profileName: String,
        userNotes: String,
        sampleBitmaps: List<Bitmap>,
        avgSelfSimilarityPercent: Int
    ): TrainedProfileAiInsight {
        requireAppCheckToken()
        val prompt = content {
            text(
                """
                Sen bir bilgisayarlı görü ve medya temizleme uzmanısın.
                Kullanıcı "$profileName" adlı özel bir görsel tespit profili eğitmek için ${sampleBitmaps.size} adet örnek görsel yükledi.
                Kullanıcının notu: "${userNotes.ifBlank { "Belirtilmedi" }}"
                Örneklerin kendi aralarındaki ortalama algısal hash (dHash) benzerliği: %$avgSelfSimilarityPercent.

                Bu örnek görsellerdeki ortak görsel DNA'yı (nesne, kadraj, renk paleti, ekran görüntüsü/belge yapısı veya arka plan) analiz et ve Türkçe yanıt ver.
                Ayrıca bu grubu yakalamak için ideal algısal benzerlik eşiği (60-92 arası) öner.
                """.trimIndent()
            )
            sampleBitmaps.take(5).forEach { bmp ->
                image(bmp)
            }
        }

        val jsonString = runWithFallback(neonProfileModel, fallbackProfileModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        val json = JSONObject(jsonString)
        val markersArr = json.optJSONArray("visualMarkers")
        val markers = if (markersArr != null) {
            List(markersArr.length()) { idx -> markersArr.optString(idx) }.filter { it.isNotBlank() }
        } else {
            emptyList()
        }
        return TrainedProfileAiInsight(
            summary = json.optString("summary", "Örnek görseller analiz edildi."),
            visualMarkers = markers,
            suggestedThresholdPercent = json.optInt("suggestedThresholdPercent", 76).coerceIn(60, 92)
        )
    }

    /**
     * Analyzes a candidate photo against optional few-shot reference images via gemini-4-neon.
     */
    suspend fun analyzeAndCompareImage(
        candidateBitmap: Bitmap,
        referenceBitmaps: List<Bitmap>,
        profileName: String?,
        profileSummary: String?,
        hashSimilarityPercent: Int
    ): ImageAnalysisResult {
        requireAppCheckToken()
        val prompt = content {
            if (referenceBitmaps.isNotEmpty()) {
                text(
                    """
                    Görev: Aşağıdaki ÖRNEK GÖRSELLER ile ADAY FOTOĞRAFI karşılaştır.
                    Profil adı: "${profileName ?: "Özel Benzerlik"}"
                    Öğrenilen görsel profil özeti: "${profileSummary ?: "Benzer görselleri tespit et"}"
                    Algısal dHash benzerlik skoru: %$hashSimilarityPercent.

                    İlk ${referenceBitmaps.size} görsel REFERANS ÖRNEKLERDİR. Son görsel ise ADAY FOTOĞRAFTIR.
                    Aday fotoğrafın bu örneklere veya profil amacına anlamsal olarak benzeyip benzemediğini, görüntü kalitesini ve silme önerisini Türkçe olarak JSON döndür.
                    """.trimIndent()
                )
                referenceBitmaps.take(3).forEach { refBmp -> image(refBmp) }
                text("ADAY FOTOĞRAF:")
                image(candidateBitmap)
            } else {
                text(
                    """
                    Görev: Aşağıdaki fotoğrafı içerik, netlik, kopya/seri çekim veya gereksiz ekran görüntüsü olup olmadığı açısından analiz et.
                    Algısal dHash referans skoru: %$hashSimilarityPercent.
                    Türkçe olarak JSON döndür.
                    """.trimIndent()
                )
                image(candidateBitmap)
            }
        }

        val jsonString = runWithFallback(neonImageModel, fallbackImageModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        val json = JSONObject(jsonString)
        return ImageAnalysisResult(
            detectedSubject = json.optString("detectedSubject", "Fotoğraf"),
            isSimilarMatch = json.optBoolean("isSimilarMatch", hashSimilarityPercent >= 75),
            aiSimilarityScore = json.optInt("aiSimilarityScore", hashSimilarityPercent).coerceIn(0, 100),
            qualityVerdict = json.optString("qualityVerdict", "Normal"),
            shouldDeleteSuggestion = json.optBoolean("shouldDeleteSuggestion", false),
            explanation = json.optString("explanation", "")
        )
    }

    /**
     * Analyzes video content for key information & similarity using gemini-4-neon.
     * Sends raw video bytes when under 14MB, or extracted keyframes when larger.
     */
    suspend fun analyzeVideoContent(
        videoBytes: ByteArray?,
        mimeType: String,
        keyframes: List<Bitmap>,
        referenceBitmaps: List<Bitmap>,
        profileName: String?,
        durationMs: Long
    ): VideoAnalysisResult {
        requireAppCheckToken()
        val durationSec = (durationMs / 1000L).coerceAtLeast(0L)
        val prompt = content {
            text(
                """
                Sen bir video içerik ve benzer medya analiz uzmanısın.
                Bu videoyu (${durationSec} saniye) analiz ederek ana içeriği, öne çıkan anları, görüntü kalitesini ve gereksiz/tekrar video olup olmadığını çıkar.
                ${if (!profileName.isNullOrBlank()) "Hedef profil: \"$profileName\". Aşağıdaki referans görsellerle benzerlik taşıyıp taşımadığını da değerlendir." else ""}
                Yanıtı mutlaka Türkçe JSON olarak ver.
                """.trimIndent()
            )
            if (referenceBitmaps.isNotEmpty()) {
                text("Referans örnek görseller:")
                referenceBitmaps.take(2).forEach { image(it) }
            }
            if (videoBytes != null) {
                text("Analiz edilecek video:")
                inlineData(videoBytes, mimeType)
            } else {
                text("Video boyutu büyük olduğu için çıkarılan anahtar kareler (başlangıç, orta, bitiş):")
                keyframes.forEach { image(it) }
            }
        }

        val jsonString = runWithFallback(
            primary = neonVideoModel,
            fallback = fallbackVideoModel,
            primaryTimeoutMs = 30_000L
        ) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        val json = JSONObject(jsonString)
        val momentsArr = json.optJSONArray("keyMoments")
        val moments = if (momentsArr != null) {
            List(momentsArr.length()) { idx -> momentsArr.optString(idx) }.filter { it.isNotBlank() }
        } else {
            emptyList()
        }
        return VideoAnalysisResult(
            summary = json.optString("summary", "Video analiz edildi."),
            keyMoments = moments,
            visualQuality = json.optString("visualQuality", "Standart"),
            matchesTargetProfile = json.optBoolean("matchesTargetProfile", false),
            similarityScore = json.optInt("similarityScore", 0).coerceIn(0, 100),
            cleanupAdvice = json.optString("cleanupAdvice", "")
        )
    }

    /**
     * Complex Architecture & Algorithm Advisor using gemini-4-hydrogen with gemini-3.5-flash-lite failover.
     */
    fun streamHighThinkingAdvice(
        userQuery: String,
        activeProfileContext: String
    ): Flow<String> = flow {
        requireAppCheckToken()
        val prompt = """
            Sen kıdemli bir Bilgisayarlı Görü (Computer Vision), Android ve Bulut Mimarı danışmanısın.
            Kullanıcı telefonunda ve bulutta (Google Drive / Google Cloud Storage / S3) yüklü benzer fotoğrafları/videoları birkaç örnek görselle eğiterek nasıl taratıp silebileceğini soruyor.

            Kullanıcının uygulamadaki mevcut profil/sistem bağlamı:
            $activeProfileContext

            Kullanıcının sorusu:
            "$userQuery"

            Lütfen Türkçe, pratik, uygulanabilir ve teknik olarak net bir yanıt ver:
            - Mümkünse adım adım algoritma mantığını (dHash/pHash ön eleme + Gemini/CLIP semantik doğrulama + güvenli silme) açıkla.
            - Bulut ve telefon tarafında nasıl otomatik çalıştırılacağını (örn. WorkManager, Photo Picker / MediaStore, Cloud Functions / Cloud Run) somutlaştır.
            - Sadece 2-5 örnek görselle ("few-shot") nasıl yüksek doğruluk alınacağını ve yanlış silmeleri önleme stratejilerini belirt.
        """.trimIndent()

        val accumulated = StringBuilder()
        var primarySucceeded = false
        try {
            withTimeout(PRIMARY_TIMEOUT_MS) {
                carbonHighThinkingModel.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        accumulated.append(delta)
                        emit(accumulated.toString())
                    }
                }
            }
            primarySucceeded = accumulated.isNotBlank()
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary advisor model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary advisor model hit transient error; falling back", e)
        }

        if (!primarySucceeded) {
            accumulated.clear()
            withTimeout(FALLBACK_TIMEOUT_MS) {
                fallbackAdvisorModel.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        accumulated.append(delta)
                        emit(accumulated.toString())
                    }
                }
            }
        }

        if (accumulated.isBlank()) {
            throw IllegalStateException("Model boş yanıt döndürdü.")
        }
    }
}
