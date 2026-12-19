/*
 * Copyright 2026 RethinkDNS and its authors
 * Licensed under the Apache License, Version 2.0
 */
package com.celzero.bravedns.control

import android.content.Context
import android.util.Base64
import java.security.SecureRandom

/** Owns the app-wide local control endpoint independently of the VPN and ZeroTier lifecycles. */
class RethinkControlManager(
    context: Context,
    private val serverFactory: (String) -> RethinkControlServer
) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val legacyPreferences = appContext.getSharedPreferences(LEGACY_PREFERENCES, Context.MODE_PRIVATE)
    private var server: RethinkControlServer? = null

    @Volatile
    var error: String? = null
        private set

    @Synchronized
    fun start(): Boolean {
        if (server != null) return true
        try {
            serverFactory(authToken()).also {
                it.start()
                server = it
            }
            error = null
            return true
        } catch (exception: Exception) {
            error = exception.message ?: "Unable to start the local Rethink control endpoint"
            return false
        }
    }

    @Synchronized
    fun stop() {
        server?.close()
        server = null
    }

    fun reportStartError(message: String) {
        error = message
    }

    fun authToken(): String = synchronized(this) {
        preferences.getString(KEY_AUTH_TOKEN, null)?.takeIf(String::isNotBlank)?.let { return@synchronized it }
        val token = legacyPreferences.getString(LEGACY_AUTH_TOKEN, null)?.takeIf(String::isNotBlank)
            ?: ByteArray(TOKEN_BYTES).also(SecureRandom()::nextBytes).let {
                Base64.encodeToString(it, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            }
        check(preferences.edit().putString(KEY_AUTH_TOKEN, token).commit()) {
            "Unable to persist the Rethink CLI token"
        }
        token
    }

    companion object {
        private const val PREFERENCES = "rethink_control"
        private const val KEY_AUTH_TOKEN = "auth_token"
        private const val LEGACY_PREFERENCES = "zerotier"
        private const val LEGACY_AUTH_TOKEN = "cli_control_token"
        private const val TOKEN_BYTES = 32
    }
}
