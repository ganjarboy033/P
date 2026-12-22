package com.nexoracloud.app.util

import android.content.Context
import java.io.File

/**
 * Menyalin berkas ke folder unduhan aktif (Default Download/Nexora Cloud atau SAF Internal/SD Card/USB OTG),
 * sekaligus memeriksa apakah berkas merupakan arsip tersamar (.zip.mp4 / split) tanpa mengekstraknya otomatis.
 */
fun copyToDownloads(
    ctx: Context,
    src: File,
    fileName: String,
    mimeType: String,
    overrideTreeUri: String? = null,
    subDirs: String = "",
    notifyDisguisedArchive: Boolean = true,
): String {
    val safeName = fileName.ifEmpty { src.name }
    val savedUri = DownloadStorageManager.saveToDestination(
        ctx = ctx,
        src = src,
        fileName = safeName,
        mimeType = mimeType,
        subDirs = subDirs,
        overrideTreeUri = overrideTreeUri,
    )
    if (notifyDisguisedArchive) {
        runCatching {
            val magic = com.nexoracloud.app.data.MagicBytesInspector.inspectBytes(
                src.takeIf { it.isFile }?.inputStream()?.use { inp ->
                    val b = ByteArray(64)
                    val n = inp.read(b)
                    if (n > 0) b.copyOf(n) else ByteArray(0)
                } ?: ByteArray(0),
                safeName,
                mimeType,
            )
            if (com.nexoracloud.app.data.MagicBytesInspector.isDisguisedOrWrappedArchive(safeName, magic)) {
                DisguisedArchiveGuard.notifyDisguisedIfApplicableSync(
                    fileName = safeName,
                    savedUri = savedUri,
                    sizeBytes = src.length(),
                    magicLabel = magic.detectedLabel,
                    magicStatus = magic.status,
                )
            }
        }
    }
    return savedUri
}
