package com.itachi.universe

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import java.security.MessageDigest
import java.security.SecureRandom

object DeviceId {

    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private const val PREFS_NAME = "itachi_universe_device_prefs"
    private const val KEY_FALLBACK_ID = "fallback_device_id"
    private const val INVALID_ANDROID_ID = "9774d56d682e549c"

    @Volatile
    private var cachedId: String? = null

    @SuppressLint("HardwareIds")
    fun get(context: Context): String {
        cachedId?.let { return it }

        val appCtx = context.applicationContext
        val androidId = try {
            Settings.Secure.getString(appCtx.contentResolver, Settings.Secure.ANDROID_ID)
        } catch (_: Exception) {
            null
        }?.trim()

        val resolved = if (!androidId.isNullOrEmpty() && !androidId.equals(INVALID_ANDROID_ID, ignoreCase = true)) {
            deriveFromAndroidId(androidId)
        } else {
            getOrCreateFallbackId(appCtx)
        }

        cachedId = resolved
        return resolved
    }

    private fun deriveFromAndroidId(androidId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("itachi-universe|$androidId".toByteArray(Charsets.UTF_8))

        val chars = CharArray(12) { idx ->
            val unsignedByte = digest[idx].toInt() and 0xFF
            ALPHABET[unsignedByte % ALPHABET.length]
        }
        return format12(chars)
    }

    private fun getOrCreateFallbackId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_FALLBACK_ID, null)
        if (!existing.isNullOrBlank()) {
            return existing
        }
        val rng = SecureRandom()
        val chars = CharArray(12) { ALPHABET[rng.nextInt(ALPHABET.length)] }
        val generated = format12(chars)
        prefs.edit().putString(KEY_FALLBACK_ID, generated).apply()
        return generated
    }

    private fun format12(chars: CharArray): String {
        val sb = StringBuilder(14)
        for (i in 0 until 12) {
            if (i == 4 || i == 8) sb.append('-')
            sb.append(chars[i])
        }
        return sb.toString()
    }
}
