package com.wasiprotect.camerawasi.data.local

import android.content.Context
import android.provider.Settings
import com.aventrix.jnanoid.jnanoid.NanoIdUtils
import com.wasiprotect.camerawasi.core.BackendConstants
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Random

class DeviceIdentityDataSource(context: Context) {

    private val prefs = context.getSharedPreferences(BackendConstants.PREFS_NAME, Context.MODE_PRIVATE)
    private val contentResolver = context.contentResolver

    fun getDeviceId(): String {
        prefs.getString(BackendConstants.PREF_DEVICE_ID, null)?.let { return it }

        val androidId = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
        val generated = if (!androidId.isNullOrBlank() && androidId != "9774d56d682e549c") {
            deterministicNanoIdFromAndroidId(androidId)
        } else {
            newNanoId()
        }

        prefs.edit().putString(BackendConstants.PREF_DEVICE_ID, generated).apply()
        return generated
    }

    fun newNanoId(): String {
        return NanoIdUtils.randomNanoId()
    }

    private fun deterministicNanoIdFromAndroidId(androidId: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(androidId.toByteArray(Charsets.UTF_8))
        val seed = ByteBuffer.wrap(digest.copyOfRange(0, 8)).long
        val random = Random(seed)
        return NanoIdUtils.randomNanoId(random, NANO_ALPHABET, NANO_ID_SIZE)
    }

    companion object {
        private const val NANO_ID_SIZE = 21
        private val NANO_ALPHABET = "_-0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ".toCharArray()
    }
}
