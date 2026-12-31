package dev.octave.tv.library

import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.Path
import okio.Path.Companion.toOkioPath
import okio.Source
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

// A picture larger than this is not drawn, and stops downloading as soon as that is known. The server sends a picture
// as stored, up to 10 MiB; five are fetched at once (OkHttp's per-host limit), so this keeps their encoded bytes to
// 20 MiB while decoding waits in a low-memory TV's 280 MB budget.
// shortcut: a picture between 4 and 10 MiB shows the placeholder; raise this once a TV is measured holding more.
internal const val LARGEST_PICTURE_BYTES = 4L * 1024 * 1024

private const val OK = 200

// Each kept picture carries the sum of the bytes the server sent, so that a damaged one shows.
private const val SUM_HEADER = "Octave-Kept-Sum"

/**
 * This client keeping the pictures it downloads in [cache], which must be one of [pictureCache]'s: only a whole
 * picture is kept, and one that no longer matches what the server sent is downloaded again.
 */
internal fun OkHttpClient.Builder.keepingPictures(cache: Cache): OkHttpClient.Builder = cache(cache)
    .addInterceptor(KeptOrDownloaded(cache))
    .addNetworkInterceptor(keepWholePictures)

/** OkHttp's disk cache in [folder], of at most [limit] bytes. Reads no disk until it is first used. */
internal fun pictureCache(folder: File, limit: Long): Cache =
    Cache(DroppingDamagedRecords, folder.toOkioPath(), limit)

// What is not marked as not to be kept is kept by the server's own headers: a refusal, a redirect, a picture too large
// or of unsaid length never is.
private val keepWholePictures = Interceptor { chain ->
    val answer = chain.proceed(chain.request())
    val length = answer.body.contentLength()
    if (answer.code != OK || length !in 0..LARGEST_PICTURE_BYTES) {
        return@Interceptor answer.newBuilder().header("Cache-Control", "no-store").build()
    }
    // Read whole here, so that a cut-off download fails before the cache has any of it.
    val source = answer.body.source().apply { require(length) }
    // A cookie something in front of the server sets is never written to disk.
    answer.newBuilder().removeHeader("Set-Cookie").header(SUM_HEADER, source.buffer.sha256().hex()).build()
}

private class KeptOrDownloaded(private val cache: Cache) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        // As stored: a picture is compressed already, and its sum is of the bytes sent.
        val request = chain.request().newBuilder().header("Accept-Encoding", "identity").build()
        val answer = try {
            chain.proceed(request)
        } catch (_: RuntimeException) {
            // OkHttp throws this, not an IOException, for some damage to what it kept.
            cache.evictAll()
            chain.proceed(request)
        }
        if (answer.networkResponse != null || answer.isAsSent()) return answer
        answer.close()
        return chain.proceed(request.newBuilder().cacheControl(CacheControl.FORCE_NETWORK).build())
    }
}

// Read where the picture is taken from afterwards, so no second copy of it is held. A file that fails to read is
// damaged too.
private fun Response.isAsSent(): Boolean = try {
    val source = body.source()
    source.request(LARGEST_PICTURE_BYTES + 1)
    source.buffer.sha256().hex() == header(SUM_HEADER)
} catch (_: IOException) {
    false
}

// OkHttp writes the first line of a kept picture's record, its address, to the log when it cannot read it as one. A
// record so damaged is dropped before OkHttp sees it.
private object DroppingDamagedRecords : ForwardingFileSystem(FileSystem.SYSTEM) {
    override fun source(file: Path): Source {
        if (file.name.endsWith(".0") && delegate.read(file) { readUtf8Line() }?.toHttpUrlOrNull() == null) {
            throw FileNotFoundException("A kept record is damaged")
        }
        return super.source(file)
    }
}
