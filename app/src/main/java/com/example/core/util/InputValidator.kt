package com.example.core.util

object InputValidator {
    private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    private val PHONE_REGEX = Regex("^[+]?[0-9\\s-]{7,15}$")

    fun requireNonBlank(value: String, fieldName: String): String {
        val trimmed = value.trim()
        require(trimmed.isNotEmpty()) { "$fieldName cannot be empty" }
        return trimmed
    }

    fun validateOptionalEmail(email: String?): String? {
        val trimmed = email?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        require(EMAIL_REGEX.matches(trimmed)) { "Invalid email address format" }
        return trimmed
    }

    fun validatePhone(phone: String, required: Boolean = true): String {
        val trimmed = phone.trim()
        if (trimmed.isEmpty()) {
            if (required) throw IllegalArgumentException("Phone number is required")
            return ""
        }
        require(PHONE_REGEX.matches(trimmed)) { "Enter a valid 7-15 digit phone number" }
        return trimmed
    }

    fun normalizePhoneDigits(phone: String): String =
        phone.filter { it.isDigit() }.takeLast(10)

    fun validatePositivePaise(paise: Long, fieldName: String = "Amount"): Long {
        require(paise > 0L) { "$fieldName must be greater than zero" }
        require(paise <= MoneyUtils.MAX_SAFE_PAISE) { "$fieldName exceeds safe limit" }
        return paise
    }

    fun validateNonNegativePaise(paise: Long, fieldName: String = "Amount"): Long {
        require(paise >= 0L) { "$fieldName cannot be negative" }
        require(paise <= MoneyUtils.MAX_SAFE_PAISE) { "$fieldName exceeds safe limit" }
        return paise
    }

    fun validatePinFormat(pin: String): String {
        val trimmed = pin.trim()
        require(trimmed.length in 4..8 && trimmed.all { it.isDigit() }) {
            "PIN must be 4 to 8 digits"
        }
        return trimmed
    }

    /**
     * Neutralizes potential CSV/XLSX formula injection when importing untrusted spreadsheet cells.
     */
    fun sanitizeSpreadsheetCell(raw: String): String {
        var cleaned = raw.trim()
        while (cleaned.isNotEmpty() && cleaned[0] in charArrayOf('=', '+', '-', '@', '\t', '\r')) {
            cleaned = cleaned.drop(1).trimStart()
        }
        return cleaned
    }
}
