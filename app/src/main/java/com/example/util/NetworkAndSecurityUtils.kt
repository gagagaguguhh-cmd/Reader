package com.example.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom

object NetworkUtils {
    /**
     * Returns true when active network is unmetered (Wi-Fi or Ethernet).
     * Uses ACCESS_NETWORK_STATE (already declared in AndroidManifest.xml).
     */
    fun isUnmeteredWifiConnected(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        val hasWifiOrEthernet = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        return hasWifiOrEthernet && hasInternet
    }

    fun hasAnyInternetConnection(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}

object PatternLockSecurity {
    private const val SALT_BYTES = 16

    fun generateSalt(): String {
        val bytes = ByteArray(SALT_BYTES)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    fun hashPattern(pattern: List<Int>, saltBase64: String): String {
        val payload = "$saltBase64:${pattern.joinToString("-")}".toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256").digest(payload)
        return Base64.encodeToString(digest, Base64.NO_WRAP)
    }

    fun verifyPattern(pattern: List<Int>, saltBase64: String, expectedHashBase64: String): Boolean {
        if (saltBase64.isBlank() || expectedHashBase64.isBlank() || pattern.size < 4) return false
        val actual = runCatching {
            Base64.decode(hashPattern(pattern, saltBase64), Base64.NO_WRAP)
        }.getOrNull() ?: return false
        val expected = runCatching {
            Base64.decode(expectedHashBase64, Base64.NO_WRAP)
        }.getOrNull() ?: return false
        return MessageDigest.isEqual(actual, expected)
    }
}
