package com.example.core.security

import android.os.Build
import java.io.File

data class DeviceSecurityStatus(
    val isPotentiallyCompromised: Boolean,
    val reasons: List<String>
)

object RootDetector {
    private val SU_PATHS = listOf(
        "/system/app/Superuser.apk",
        "/sbin/su",
        "/system/bin/su",
        "/system/xbin/su",
        "/data/local/xbin/su",
        "/data/local/bin/su",
        "/system/sd/xbin/su",
        "/system/bin/failsafe/su",
        "/data/local/su",
        "/su/bin/su"
    )

    fun evaluate(): DeviceSecurityStatus {
        val reasons = mutableListOf<String>()
        val tags = Build.TAGS
        if (tags != null && tags.contains("test-keys")) {
            reasons.add("Device firmware uses test-keys")
        }
        val suFound = SU_PATHS.any { path ->
            try {
                File(path).exists()
            } catch (_: SecurityException) {
                false
            }
        }
        if (suFound) {
            reasons.add("Privileged su binary detected")
        }
        return DeviceSecurityStatus(
            isPotentiallyCompromised = reasons.isNotEmpty(),
            reasons = reasons
        )
    }
}
