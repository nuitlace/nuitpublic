package com.example.ai

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.example.R
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout

private const val TAG = "AppCheckInit"
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"

@Synchronized
fun configureAppCheck(context: Context, intent: Intent?, refreshExisting: Boolean = false) {
    val debugToken = if (BuildConfig.DEBUG) {
        intent?.getStringExtra(DEBUG_TOKEN_EXTRA)?.trim()?.takeIf { it.isNotEmpty() }
    } else {
        null
    }
    if (refreshExisting && debugToken == null) return

    try {
        val app = FirebaseApp.initializeApp(context)
            ?: error("LensClean Firebase yapılandırması bulunamadı.")
        val appCheck = FirebaseAppCheck.getInstance(app)
        if (BuildConfig.DEBUG) {
            if (debugToken != null) {
                val prefs = context.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX${app.persistenceKey}",
                    Context.MODE_PRIVATE
                )
                if (prefs.getString(DEBUG_SECRET_KEY, null) == debugToken && refreshExisting) return
                check(prefs.edit().putString(DEBUG_SECRET_KEY, debugToken).commit())
            }
            appCheck.installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
            if (refreshExisting) appCheck.getAppCheckToken(true)
        } else {
            val siteKey = context.getString(R.string.recaptcha_site_key)
            check(siteKey.isNotBlank()) { "App Check reCAPTCHA site key is missing." }
            appCheck.installAppCheckProviderFactory(
                RecaptchaAppCheckProviderFactory.getInstance(siteKey)
            )
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}

internal class AppCheckAccessException(cause: Throwable) : IllegalStateException(cause)

internal suspend fun requireAppCheckToken() {
    withTimeout(10_000L) {
        val appCheck = try {
            FirebaseAppCheck.getInstance()
        } catch (e: IllegalStateException) {
            throw AppCheckAccessException(e)
        }
        suspendCancellableCoroutine<Unit> { continuation ->
            appCheck.getAppCheckToken(false).addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    continuation.resume(Unit)
                } else {
                    continuation.resumeWithException(
                        AppCheckAccessException(task.exception ?: IllegalStateException("App Check token unavailable"))
                    )
                }
            }
        }
    }
}

internal fun Exception.cloudAiMessage(defaultMessage: String): String {
    val appCheckRejected = generateSequence<Throwable>(this) { it.cause }.any {
        it is AppCheckAccessException || it.message?.contains("App Check", ignoreCase = true) == true
    }
    if (appCheckRejected) {
        return if (BuildConfig.DEBUG) {
            "Bulut AI doğrulanamadı. AI Studio’dan kurulum yaptıysanız uygulamayı oradan yeniden başlatın. Android Studio test sürümü için bu cihaza ait App Check hata ayıklama jetonu Firebase’e kayıtlı olmalı."
        } else {
            "Bulut AI doğrulanamadı. Bu sürümün Firebase App Check kaydını ve reCAPTCHA yapılandırmasını kontrol edin."
        }
    }
    return localizedMessage ?: defaultMessage
}
