package com.droiddeck.launcher.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.droiddeck.launcher.BuildConfig
import com.droiddeck.launcher.R
import com.droiddeck.launcher.core.Downloader
import com.droiddeck.launcher.core.FileUtils
import com.droiddeck.launcher.core.Hashes
import java.io.File
import java.io.IOException
import java.security.MessageDigest

object SelfInstaller {
    private const val TAG = "SelfInstaller"
    const val ACTION_STATUS = "com.droiddeck.launcher.update.INSTALL_STATUS"

    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun permissionIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))

    fun download(context: Context, apk: AppUpdates.Apk, progress: (Int) -> Unit): File =
        download(context, apk, progress, ::validateDownloaded)

    internal fun download(
        context: Context,
        apk: AppUpdates.Apk,
        progress: (Int) -> Unit,
        validate: (Context, File, AppUpdates.Apk) -> Unit,
    ): File {
        val dir = File(context.cacheDir, "updates")
        val keep = setOfNotNull(
            apk.name,
            "${apk.name}.resume.properties",
            apk.deltaName,
            apk.deltaName?.let { "$it.resume.properties" },
        )
        dir.listFiles()?.forEach { if (it.name !in keep) FileUtils.delete(it) }
        dir.mkdirs()
        val target = File(dir, apk.name)

        if (cachedDownloadValid(context, target, apk, validate)) {
            progress(100)
            return target
        }

        // Prefer incremental delta patch against the installed APK, with automatic full-APK fallback.
        val deltaUrl = apk.deltaUrl
        val baseApk = runCatching { context.applicationInfo?.sourceDir?.let(::File) }.getOrNull()
        if (apk.hasDelta && deltaUrl != null && baseApk != null && baseApk.isFile) {
            val patchFile = File(dir, apk.deltaName ?: "${apk.name}.dddp")
            try {
                val ok = Downloader.downloadFile(
                    deltaUrl,
                    patchFile,
                    true,
                    apk.deltaSha256?.takeIf { it.isNotEmpty() },
                ) { f -> progress(if (f < 0f) -1 else (f * 85f).toInt().coerceIn(0, 85)) }
                if (!ok) throw IOException("Delta patch download failed")
                if (apk.deltaSize > 0L && patchFile.length() != apk.deltaSize) {
                    throw IOException("Delta patch size mismatch")
                }
                if (!apk.deltaSha256.isNullOrEmpty() && !apk.deltaSha256.equals(Hashes.sha256(patchFile), ignoreCase = true)) {
                    throw IOException("Delta patch checksum mismatch")
                }
                AppDeltaPatcher.apply(baseApk, patchFile, target) { p ->
                    progress((85 + (p * 15f).toInt()).coerceIn(85, 100))
                }
                verifyTarget(context, target, apk, validate)
                FileUtils.delete(patchFile)
                progress(100)
                return target
            } catch (e: Exception) {
                Log.w(TAG, "Incremental update failed, falling back to full APK: ${e.message}", e)
                FileUtils.delete(patchFile)
                FileUtils.delete(target)
                progress(0)
            }
        }

        val ok = Downloader.downloadFile(
            apk.url,
            target,
            true,
            apk.sha256.takeIf { it.isNotEmpty() },
        ) { f -> progress(if (f < 0) -1 else (f * 100).toInt()) }
        if (!ok) throw IOException(context.getString(R.string.selfinst_download_failed))
        try {
            verifyTarget(context, target, apk, validate)
        } catch (e: Exception) {
            FileUtils.delete(target)
            throw e
        }
        return target
    }

    private fun verifyTarget(
        context: Context,
        target: File,
        apk: AppUpdates.Apk,
        validate: (Context, File, AppUpdates.Apk) -> Unit,
    ) {
        if (apk.size > 0 && target.length() != apk.size) {
            throw IOException(context.getString(R.string.selfinst_size_mismatch))
        }
        if (apk.sha256.isNotEmpty() && !apk.sha256.equals(Hashes.sha256(target), ignoreCase = true)) {
            throw IOException(context.getString(R.string.selfinst_checksum_mismatch))
        }
        validate(context, target, apk)
    }

    private fun cachedDownloadValid(
        context: Context,
        target: File,
        apk: AppUpdates.Apk,
        validate: (Context, File, AppUpdates.Apk) -> Unit,
    ): Boolean {
        if (!target.isFile || apk.sha256.isBlank()) return false
        if (apk.size > 0 && target.length() != apk.size) return false
        val actual = runCatching { Hashes.sha256(target) }
            .onFailure { FileUtils.delete(target) }
            .getOrNull() ?: return false
        if (!apk.sha256.equals(actual, ignoreCase = true)) return false
        return runCatching { validate(context, target, apk) }
            .onFailure { FileUtils.delete(target) }
            .isSuccess
    }

    private fun validateDownloaded(context: Context, file: File, apk: AppUpdates.Apk) {
        if (apk.packageName != context.packageName) {
            throw IOException(context.getString(R.string.selfinst_wrong_package, apk.packageName, context.packageName))
        }
        if (!apk.signerSha256.equals(BuildConfig.RELEASE_SIGNER, ignoreCase = true)) {
            throw IOException(context.getString(R.string.selfinst_metadata_signer))
        }
        @Suppress("DEPRECATION")
        val flags = if (Build.VERSION.SDK_INT >= 28) {
            PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val info = context.packageManager.getPackageArchiveInfo(file.absolutePath, flags)
            ?: throw IOException(context.getString(R.string.selfinst_unreadable))
        if (info.packageName != context.packageName) {
            throw IOException(context.getString(R.string.selfinst_apk_wrong_package, info.packageName, context.packageName))
        }
        @Suppress("DEPRECATION")
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        if (apk.versionCode > 0 && code != apk.versionCode.toLong()) {
            throw IOException(context.getString(R.string.selfinst_version_mismatch, code, apk.versionCode))
        }
        if (code < BuildConfig.VERSION_CODE.toLong()) {
            throw IOException(context.getString(R.string.selfinst_downgrade, code, BuildConfig.VERSION_CODE))
        }

        val digests = archiveSignerDigests(info)
        if (digests.isEmpty()) throw IOException(context.getString(R.string.selfinst_no_signing))
        if (digests.none { it.equals(BuildConfig.RELEASE_SIGNER, ignoreCase = true) }) {
            throw IOException(context.getString(R.string.selfinst_wrong_signer))
        }
    }

    @Suppress("DEPRECATION")
    fun archiveSignerDigests(info: android.content.pm.PackageInfo): List<String> {
        val certs = if (Build.VERSION.SDK_INT >= 28 && info.signingInfo != null) {
            val s = info.signingInfo!!
            if (s.hasMultipleSigners()) s.apkContentsSigners else s.signingCertificateHistory
        } else {
            info.signatures
        } ?: return emptyList()
        return certs.map {
            MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).joinToString("") { b -> "%02x".format(b) }
        }
    }

    fun install(
        context: Context,
        apk: File,
        appPackageName: String = context.packageName,
        action: String = ACTION_STATUS,
        onSession: (Int) -> Unit,
    ) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(appPackageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            try {
                apk.inputStream().use { input ->
                    session.openWrite("base.apk", 0, apk.length()).use { out ->
                        input.copyTo(out)
                        session.fsync(out)
                    }
                }
            } catch (e: Exception) {
                runCatching { session.abandon() }
                throw e
            }
            val status = Intent(action).setPackage(context.packageName)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            onSession(id)
            session.commit(PendingIntent.getBroadcast(context, id, status, flags).intentSender)
        }
    }

    fun safeConfirmIntent(context: Context, confirm: Intent): Intent? {
        val target = confirm.resolveActivity(context.packageManager) ?: return null
        val info = runCatching { context.packageManager.getApplicationInfo(target.packageName, 0) }.getOrNull() ?: return null
        if (info.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0) return null
        return Intent(confirm).setComponent(target).apply {
            flags = flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION).inv()
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun describeFailure(context: Context, status: Int, message: String?): String = when {
        message?.contains("VERSION_DOWNGRADE") == true -> context.getString(R.string.upd_fail_downgrade)
        status == PackageInstaller.STATUS_FAILURE_CONFLICT || message?.contains("UPDATE_INCOMPATIBLE") == true ->
            context.getString(R.string.upd_fail_signature)
        status == PackageInstaller.STATUS_FAILURE_STORAGE -> context.getString(R.string.upd_fail_storage)
        status == PackageInstaller.STATUS_FAILURE_ABORTED -> context.getString(R.string.upd_fail_aborted)
        else -> message?.let { context.getString(R.string.upd_fail_with_message, it) } ?: context.getString(R.string.upd_fail_generic)
    }
}
