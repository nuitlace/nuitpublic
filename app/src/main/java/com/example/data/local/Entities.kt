package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.engine.VisualSignature
import org.json.JSONArray

@Entity(tableName = "trained_profiles")
data class TrainedProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String,
    val thresholdPercent: Int,
    val signaturesJson: String,
    val samplePathsJson: String,
    val aiProfileSummary: String,
    val createdAtMillis: Long
) {
    fun parsedSignatures(): List<VisualSignature> {
        return try {
            val arr = JSONArray(signaturesJson)
            List(arr.length()) { idx -> VisualSignature.fromJson(arr.getJSONObject(idx)) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun parsedSamplePaths(): List<String> {
        return try {
            val arr = JSONArray(samplePathsJson)
            List(arr.length()) { idx -> arr.getString(idx) }
        } catch (_: Exception) {
            emptyList()
        }
    }
}

@Entity(tableName = "scan_records")
data class ScanRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val profileName: String,
    val scannedCount: Int,
    val matchedCount: Int,
    val deletedCount: Int,
    val estimatedBytesSaved: Long,
    val timestampMillis: Long
)
