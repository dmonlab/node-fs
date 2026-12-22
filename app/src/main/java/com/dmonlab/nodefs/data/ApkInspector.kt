package com.dmonlab.nodefs.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.dmonlab.nodefs.data.model.ApkInfo
import java.io.File

/** Reads package metadata from an APK without installing it. */
object ApkInspector {
    fun inspect(context: Context, path: String): ApkInfo? {
        val file = File(path)
        if (!file.isFile) return null
        val packageManager = context.packageManager
        val info = runCatching {
            packageManager.getPackageArchiveInfo(path, PackageManager.GET_PERMISSIONS)
        }.getOrNull() ?: return null
        val app = info.applicationInfo ?: return null
        app.sourceDir = path
        app.publicSourceDir = path
        val label = runCatching { packageManager.getApplicationLabel(app).toString() }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: info.packageName
        @Suppress("DEPRECATION")
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
        return ApkInfo(
            label = label,
            packageName = info.packageName.orEmpty(),
            versionName = info.versionName.orEmpty(),
            versionCode = versionCode,
            minSdk = app.minSdkVersion,
            targetSdk = app.targetSdkVersion,
            permissions = info.requestedPermissions?.toList().orEmpty(),
            sizeBytes = file.length(),
            signatures = runCatching { ApkSignatureInspector.inspect(file) }.getOrDefault(emptyList()),
        )
    }
}
