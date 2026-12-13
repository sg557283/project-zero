package com.zero.assistant.data

import android.content.Context
import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import java.text.Normalizer
import java.util.Locale

class WhatsAppActionHandler(context: Context) {
    private val appContext = context.applicationContext

    data class WhatsAppTarget(val recipientName: String, val phoneNumber: String)

    fun resolveTarget(recipientName: String): WhatsAppTarget? {
        check(
            appContext.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED,
        ) { "Contacts permission is required to find WhatsApp recipients." }
        val input = recipientName.trim()
        val normalizedInput = normalizeName(input)
        if (normalizedInput.isBlank()) return null

        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
        )
        val candidates = mutableListOf<WhatsAppTarget>()
        appContext.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            null,
            null,
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} COLLATE NOCASE",
        )?.use { cursor ->
            val nameIndex = cursor.getColumnIndexOrThrow(projection[0])
            val numberIndex = cursor.getColumnIndexOrThrow(projection[1])
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameIndex).orEmpty()
                val number = normalizeIndianNumber(cursor.getString(numberIndex).orEmpty())
                if (name.isNotBlank() && number.isNotBlank()) candidates += WhatsAppTarget(name, number)
            }
        }

        return candidates.maxByOrNull { target -> nameMatchScore(normalizedInput, normalizeName(target.recipientName)) }
            ?.takeIf { nameMatchScore(normalizedInput, normalizeName(it.recipientName)) >= 55 }
    }

    fun launchChat(target: WhatsAppTarget, messageBody: String): Result<String> = runCatching {
        val cleanedMessage = messageBody.trim().takeIf(String::isNotBlank)
            ?: throw IllegalArgumentException("WhatsApp message is empty.")
        val packageName = when {
            appContext.packageManager.getLaunchIntentForPackage("com.whatsapp") != null -> "com.whatsapp"
            appContext.packageManager.getLaunchIntentForPackage("com.whatsapp.w4b") != null -> "com.whatsapp.w4b"
            else -> throw IllegalArgumentException("WhatsApp is not installed on this device.")
        }
        val uri = Uri.parse("https://api.whatsapp.com/send?phone=${target.phoneNumber}&text=${Uri.encode(cleanedMessage)}")
        val intent = Intent(Intent.ACTION_VIEW, uri)
            .setPackage(packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        appContext.startActivity(intent)
        "WhatsApp chat opened for ${target.recipientName}. Review the pre-filled message before sending."
    }

    fun normalizeIndianNumber(rawNumber: String): String = normalizeIndianNumberPure(rawNumber)

    companion object {
        fun normalizeIndianNumberPure(rawNumber: String): String {
        val digits = rawNumber.filter(Char::isDigit)
        val normalized = when {
            digits.startsWith("91") && digits.length == 12 -> digits
            digits.length == 10 -> "91$digits"
            digits.length == 11 && digits.startsWith("0") -> "91${digits.drop(1)}"
            digits.length in 12..15 -> digits
            else -> return ""
        }
            return normalized
        }
    }

    private fun normalizeName(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()

    private fun nameMatchScore(requested: String, candidate: String): Int {
        if (requested == candidate) return 100
        if (candidate.startsWith(requested) || requested.startsWith(candidate)) return 85
        if (candidate.contains(requested) || requested.contains(candidate)) return 75
        val requestedWords = requested.split(' ')
        val candidateWords = candidate.split(' ')
        val matches = requestedWords.count { wanted -> candidateWords.any { actual -> actual.startsWith(wanted) } }
        return if (matches == requestedWords.size) 60 else matches * 10
    }
}
