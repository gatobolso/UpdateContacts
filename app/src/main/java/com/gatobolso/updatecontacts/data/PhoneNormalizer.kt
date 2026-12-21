package com.gatobolso.updatecontacts.data

object PhoneNormalizer {

    fun normalizeDigits(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return if (digits.startsWith("00") && digits.length > 4) {
            digits.removePrefix("00")
        } else {
            digits
        }
    }

    fun suffixKey(normalizedDigits: String, suffixLength: Int = 9): String? {
        return if (normalizedDigits.length >= suffixLength) {
            normalizedDigits.takeLast(suffixLength)
        } else if (normalizedDigits.length >= 7) {
            normalizedDigits
        } else {
            null
        }
    }

    /**
     * Extracts a plausible phone number from a WhatsApp avatar/profile filename.
     * Skips group JIDs and status/broadcast entries.
     */
    fun extractPhoneFromWhatsAppFilename(filename: String): String? {
        val lower = filename.lowercase()
        if (lower.contains("@g.us") ||
            lower.contains("broadcast") ||
            lower.contains("newsletter") ||
            lower.contains("@lid")
        ) {
            return null
        }

        val beforeAt = filename.substringBefore('@')
        // Strip common trailing timestamp/extension patterns like "34612345678-1712345678.jpg"
        val base = beforeAt
            .substringBefore('.')
            .substringBefore('-')
            .substringBefore('_')

        val digits = normalizeDigits(base)
        return if (digits.length in 7..15) digits else null
    }

    fun extractJidBase(filename: String): String {
        return filename.substringBefore('@').substringBefore('.')
    }
}
