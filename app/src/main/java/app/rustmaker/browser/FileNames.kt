package app.rustmaker.browser

import java.io.File

// Util nama berkas murni (tanpa dependensi Android) agar bisa di-unit-test.

internal fun sanitizeFilename(raw: String?): String {
    var name = (raw ?: "download").trim()
    name = name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_")
    name = name.trim('.', ' ')
    if (name.isBlank()) name = "download"
    if (name.length > 180) name = name.take(180)
    return name
}

internal fun ensureExtension(name: String, mimeType: String?): String {
    if (File(name).extension.isNotBlank()) return name
    return "$name.${extensionForMime(mimeType)}"
}

internal fun extensionForMime(mimeType: String?): String {
    val mime = (mimeType ?: "").substringBefore(';').trim().lowercase()
    return when {
        mime.contains("png") -> "png"
        mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
        mime.contains("gif") -> "gif"
        mime.contains("webp") -> "webp"
        mime.contains("svg") -> "svg"
        mime.contains("pdf") -> "pdf"
        mime.contains("zip") -> "zip"
        mime.contains("html") -> "html"
        mime.contains("text/plain") -> "txt"
        mime.contains("json") -> "json"
        mime.contains("mp4") -> "mp4"
        mime.contains("mpeg") || mime.contains("mp3") -> "mp3"
        else -> "bin"
    }
}
