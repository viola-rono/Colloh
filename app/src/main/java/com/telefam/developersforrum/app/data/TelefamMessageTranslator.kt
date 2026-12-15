package com.telefam.developersforrum.app.data

import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentificationOptions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed class OnDeviceTranslationResult {
    data class Translated(
        val translatedText: String,
        val sourceLanguageTag: String,
        val targetLanguageTag: String
    ) : OnDeviceTranslationResult()

    data class AlreadyTargetLanguage(val targetLanguageTag: String) : OnDeviceTranslationResult()
    data class UnsupportedLanguage(val languageTag: String) : OnDeviceTranslationResult()
    data object ModelUnavailableOffline : OnDeviceTranslationResult()
    data object Failed : OnDeviceTranslationResult()
}

interface MessageTranslator {
    suspend fun translateToDeviceLocale(text: String): OnDeviceTranslationResult
}

class MlKitOnDeviceTranslator(
    @Suppress("UNUSED_PARAMETER") private val context: Context
) : MessageTranslator {

    override suspend fun translateToDeviceLocale(text: String): OnDeviceTranslationResult =
        withContext(Dispatchers.IO) {
            val clean = text.trim()
            if (clean.isBlank()) return@withContext OnDeviceTranslationResult.Failed

            val deviceLocale = Locale.getDefault()
            val targetMlLang = resolveTranslateLanguage(deviceLocale.language)
                ?: TranslateLanguage.ENGLISH

            val identifier = runCatching {
                LanguageIdentification.getClient(
                    LanguageIdentificationOptions.Builder()
                        .setConfidenceThreshold(0.30f)
                        .build()
                )
            }.getOrNull() ?: return@withContext OnDeviceTranslationResult.ModelUnavailableOffline

            val identifiedRaw = try {
                identifier.identifyLanguage(clean).awaitTask()
            } catch (_: Throwable) {
                "und"
            } finally {
                runCatching { identifier.close() }
            }

            if (identifiedRaw == "und") {
                return@withContext OnDeviceTranslationResult.UnsupportedLanguage("und")
            }

            val sourceMlLang = resolveTranslateLanguage(identifiedRaw)
                ?: return@withContext OnDeviceTranslationResult.UnsupportedLanguage(identifiedRaw)

            if (sourceMlLang == targetMlLang) {
                return@withContext OnDeviceTranslationResult.AlreadyTargetLanguage(targetMlLang)
            }

            val options = TranslatorOptions.Builder()
                .setSourceLanguage(sourceMlLang)
                .setTargetLanguage(targetMlLang)
                .build()
            val translator = runCatching { Translation.getClient(options) }.getOrNull()
                ?: return@withContext OnDeviceTranslationResult.ModelUnavailableOffline

            try {
                translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).awaitTask()
                val out = translator.translate(clean).awaitTask()
                if (out.isBlank()) {
                    OnDeviceTranslationResult.Failed
                } else {
                    OnDeviceTranslationResult.Translated(
                        translatedText = out,
                        sourceLanguageTag = sourceMlLang,
                        targetLanguageTag = targetMlLang
                    )
                }
            } catch (_: Throwable) {
                OnDeviceTranslationResult.ModelUnavailableOffline
            } finally {
                runCatching { translator.close() }
            }
        }

    private fun resolveTranslateLanguage(tag: String): String? {
        val base = tag.lowercase(Locale.ROOT).substringBefore('-').substringBefore('_')
        return TranslateLanguage.fromLanguageTag(base)
    }

    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { exc ->
            if (cont.isActive) cont.resumeWithException(exc)
        }
        addOnCanceledListener {
            if (cont.isActive) cont.cancel()
        }
    }
}
