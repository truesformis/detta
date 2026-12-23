package com.detta.app.util

import java.io.File
import java.security.MessageDigest
import java.util.Locale

/** SHA-256 esadecimale (minuscolo) del contenuto di un file. */
fun File.sha256Hex(): String {
    val md = MessageDigest.getInstance("SHA-256")
    inputStream().use { input ->
        val buffer = ByteArray(256 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            md.update(buffer, 0, n)
        }
    }
    return md.digest().joinToString("") { String.format(Locale.US, "%02x", it) }
}
