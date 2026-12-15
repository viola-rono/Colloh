package com.telefam.developersforrum.app.core

import java.util.Locale

object ProfileFormatters {

    val ALLOWED_REPORT_REASONS = listOf(
        "SPAM",
        "HARASSMENT",
        "IMPERSONATION",
        "INAPPROPRIATE_CONTENT",
        "SCAM_OR_FRAUD",
        "OTHER"
    )

    fun formatCompactCount(count: Long): String {
        val safe = count.coerceAtLeast(0L)
        return when {
            safe < 1_000L -> safe.toString()
            safe < 1_000_000L -> formatScaled(safe, 1_000.0, "K")
            safe < 1_000_000_000L -> formatScaled(safe, 1_000_000.0, "M")
            else -> formatScaled(safe, 1_000_000_000.0, "B")
        }
    }

    private fun formatScaled(value: Long, divisor: Double, suffix: String): String {
        val scaled = value / divisor
        val roundedOneDecimal = kotlin.math.round(scaled * 10.0) / 10.0
        return if (roundedOneDecimal >= 100.0 || roundedOneDecimal % 1.0 == 0.0) {
            "${roundedOneDecimal.toLong()}$suffix"
        } else {
            String.format(Locale.US, "%.1f%s", roundedOneDecimal, suffix)
        }
    }

    fun resolveVisibleDisplayName(publicDisplayName: String, customNickname: String?): String {
        val nick = customNickname?.trim().orEmpty()
        return if (nick.isNotEmpty()) nick else publicDisplayName.ifBlank { "Telefam User" }
    }

    fun sanitizeNicknameInput(raw: String): String {
        return raw
            .replace("\r", " ")
            .replace("\n", " ")
            .replace(Regex("[\\p{Cntrl}]"), "")
            .trim()
            .take(40)
    }

    fun sanitizeReportDetailsInput(raw: String): String {
        return raw
            .replace("\r", "")
            .replace(Regex("[\\p{Cntrl}&&[^\n\t]]"), "")
            .take(500)
    }

    fun isValidReportReason(reason: String): Boolean =
        reason.trim().uppercase(Locale.US) in ALLOWED_REPORT_REASONS
}
