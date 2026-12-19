package app.rustmaker.browser

// Util URL murni (tanpa dependensi Android) agar bisa di-unit-test.

internal fun isHttpUrl(url: String): Boolean {
    return url.startsWith("http://") || url.startsWith("https://")
}

internal fun isPrivateOrLocalHost(firstSegment: String): Boolean {
    return firstSegment == "localhost" ||
        firstSegment.startsWith("localhost:") ||
        firstSegment.startsWith("[::1]") ||
        firstSegment.startsWith("127.") ||
        firstSegment.startsWith("192.168.") ||
        firstSegment.startsWith("10.") ||
        Regex("^172\\.(1[6-9]|2[0-9]|3[0-1])\\.").containsMatchIn(firstSegment)
}

internal fun fullUrlFromHostless(url: String): String {
    if (isHttpUrl(url) || url.startsWith("about:") || url.startsWith("data:")) return url
    val first = url.split('/')[0]
    return if (isPrivateOrLocalHost(first)) "http://$url" else "https://$url"
}
