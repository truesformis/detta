package com.detta.app.util

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.graphics.Color
import android.os.Build
import android.provider.Settings
import android.util.TypedValue
import android.view.View
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.detta.app.service.DictationAccessibilityService
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
fun Context.dpF(value: Float): Float = value * resources.displayMetrics.density

fun View.setVisible(visible: Boolean) {
    visibility = if (visible) View.VISIBLE else View.GONE
}

/** Colore di un attributo del tema corrente (per esempio `R.attr.dettaAccent`). */
fun Context.themeColor(attr: Int): Int {
    val tv = TypedValue()
    return if (theme.resolveAttribute(attr, tv, true)) {
        if (tv.resourceId != 0) ContextCompat.getColor(this, tv.resourceId) else tv.data
    } else {
        Color.BLACK
    }
}

fun Context.toast(message: String) {
    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}

fun Context.copyToClipboard(label: String, text: String) {
    try {
        val cm = getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    } catch (_: Exception) {
    }
}

/** Controlli e scorciatoie per i permessi di sistema. */
object Permissions {
    fun hasMic(c: Context): Boolean =
        ContextCompat.checkSelfPermission(c, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun hasOverlay(c: Context): Boolean = Settings.canDrawOverlays(c)

    fun hasNotifications(c: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun isAccessibilityEnabled(c: Context): Boolean {
        val cr = c.contentResolver
        val enabled = try {
            Settings.Secure.getInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED)
        } catch (_: Exception) {
            0
        }
        if (enabled != 1) return false
        val list = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val component = ComponentName(c, DictationAccessibilityService::class.java)
        val flat = component.flattenToString()
        val short = component.flattenToShortString()
        return list.split(':').any { it.equals(flat, true) || it.equals(short, true) }
    }

    fun openOverlaySettings(c: Context) {
        try {
            c.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${c.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: Exception) {
        }
    }

    fun openAccessibilitySettings(c: Context) {
        try {
            c.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }

    fun openNotificationSettings(c: Context) {
        try {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            c.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    fun openAppDetails(c: Context) {
        try {
            c.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: Exception) {
        }
    }
}

fun formatClock(totalSeconds: Long): String {
    val s = totalSeconds.coerceAtLeast(0)
    return String.format(Locale.ITALY, "%d:%02d", s / 60, s % 60)
}

fun formatDuration(ms: Long): String =
    if (ms < 60_000) String.format(Locale.ITALY, "%.1f s", ms / 1000.0) else formatClock(ms / 1000)

fun formatTimestamp(ts: Long): String {
    val zone = ZoneId.systemDefault()
    val dt = Instant.ofEpochMilli(ts).atZone(zone)
    val date = dt.toLocalDate()
    val today = LocalDate.now(zone)
    val time = dt.format(DateTimeFormatter.ofPattern("HH:mm", Locale.ITALIAN))
    return when (date) {
        today -> "Oggi, $time"
        today.minusDays(1) -> "Ieri, $time"
        else -> dt.format(DateTimeFormatter.ofPattern("d MMM", Locale.ITALIAN)) + ", $time"
    }
}

fun formatMB(bytes: Long): Long = Math.round(bytes / 1_000_000.0)
