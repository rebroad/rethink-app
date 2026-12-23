/*
 * Copyright 2026 RethinkDNS and its authors
 * Licensed under the Apache License, Version 2.0
 */
package com.celzero.bravedns.control

import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log

/** Bridges USB ADB provisioning into Termux without requiring a debuggable Termux package. */
class TermuxCliRelayService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            if (intent?.action != ACTION_INSTALL) {
                throw IllegalArgumentException("Unsupported relay action")
            }
            val port = intent.getIntExtra(EXTRA_PORT, 0)
            val cliHash = intent.getStringExtra(EXTRA_CLI_HASH).orEmpty()
            val rethinkctlHash = intent.getStringExtra(EXTRA_RETHINKCTL_HASH).orEmpty()
            val token = intent.getStringExtra(EXTRA_TOKEN).orEmpty()
            val tag = intent.getStringExtra(EXTRA_TAG).orEmpty()
            require(port in 1..65535) { "Invalid local transfer port" }
            require(cliHash.matches(HASH_PATTERN) && rethinkctlHash.matches(HASH_PATTERN)) {
                "Invalid CLI checksum"
            }
            require(token.isNotBlank() && token.none { it.isWhitespace() }) {
                "Invalid control token"
            }
            require(tag.matches(TAG_PATTERN)) { "Invalid log tag" }

            val script = """set +e
fail() { /system/bin/log -t $tag "CLI_INSTALL_RC=@1"; exit "@1"; }
curl -fsS http://127.0.0.1:$port/zerotier-cli -o "@PREFIX/tmp/zerotier-cli" || fail 20
curl -fsS http://127.0.0.1:$port/rethinkctl -o "@PREFIX/tmp/rethinkctl" || fail 21
printf '%s  %s\n' '$cliHash' "@PREFIX/tmp/zerotier-cli" | sha256sum -c - >/dev/null || fail 22
printf '%s  %s\n' '$rethinkctlHash' "@PREFIX/tmp/rethinkctl" | sha256sum -c - >/dev/null || fail 23
install -Dm755 "@PREFIX/tmp/zerotier-cli" "@PREFIX/bin/zerotier-cli" || fail 24
install -Dm755 "@PREFIX/tmp/rethinkctl" "@PREFIX/bin/rethinkctl" || fail 25
rm -f "@PREFIX/tmp/zerotier-cli" "@PREFIX/tmp/rethinkctl"
"@PREFIX/bin/zerotier-cli" -h >/dev/null 2>&1 || fail 26
"@PREFIX/bin/rethinkctl" --help >/dev/null 2>&1 || fail 27
/system/bin/log -t $tag CLI_FILES_OK
"@PREFIX/bin/rethinkctl" token
token_rc=@?
if [ "@token_rc" -ne 0 ]; then /system/bin/log -t $tag "TOKEN_RC=@token_rc"; exit 28; fi
attempt=0
while [ "@attempt" -lt 30 ]; do
  out=$("@PREFIX/bin/rethinkctl" version 2>&1)
  rc=@?
  [ "@rc" -eq 0 ] && break
  attempt=@((attempt + 1))
  sleep 1
done
/system/bin/log -t $tag "API_RC=@rc @out"
set -o pipefail
out=$("@PREFIX/bin/zerotier-cli" -v 2>&1 | tr '\n' ' ')
rc=@?
/system/bin/log -t $tag "ZT_VERSION_RC=@rc @out"
"@PREFIX/bin/zerotier-cli" listnetworks >/dev/null 2>&1
rc=@?
/system/bin/log -t $tag "ZT_API_RC=@rc""".replace('@', '$')

            val termuxIntent = Intent(ACTION_RUN_COMMAND).apply {
                component = ComponentName(TERMUX_PACKAGE, RUN_COMMAND_SERVICE)
                putExtra(EXTRA_RUN_COMMAND_PATH, TERMUX_BASH)
                putStringArrayListExtra(EXTRA_RUN_COMMAND_ARGUMENTS, arrayListOf("-c", script))
                putExtra(EXTRA_RUN_COMMAND_STDIN, "$token\n")
                putExtra(EXTRA_RUN_COMMAND_BACKGROUND, true)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(termuxIntent)
            } else {
                startService(termuxIntent)
            }
        } catch (exception: Exception) {
            val logTag = intent?.getStringExtra(EXTRA_TAG)
                ?.takeIf { it.matches(TAG_PATTERN) } ?: TAG
            Log.e(logTag, "RELAY_ERROR=${exception.message}")
        } finally {
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    companion object {
        const val ACTION_INSTALL = "com.celzero.bravedns.action.INSTALL_TERMUX_CLIS"
        const val EXTRA_PORT = "port"
        const val EXTRA_CLI_HASH = "cli_hash"
        const val EXTRA_RETHINKCTL_HASH = "rethinkctl_hash"
        const val EXTRA_TOKEN = "token"
        const val EXTRA_TAG = "tag"
        private const val TAG = "TermuxCliRelay"
        private const val TERMUX_PACKAGE = "com.termux"
        private const val RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService"
        private const val TERMUX_BASH = "/data/data/com.termux/files/usr/bin/bash"
        private const val ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"
        private const val EXTRA_RUN_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH"
        private const val EXTRA_RUN_COMMAND_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
        private const val EXTRA_RUN_COMMAND_STDIN = "com.termux.RUN_COMMAND_STDIN"
        private const val EXTRA_RUN_COMMAND_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
        private val HASH_PATTERN = Regex("[0-9a-f]{64}")
        private val TAG_PATTERN = Regex("RthkCli[0-9a-f]{8}")
    }
}
