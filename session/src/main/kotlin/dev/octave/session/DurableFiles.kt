package dev.octave.session

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Replaces [file] in one step, by way of [unfinished] in the same directory. The new name is on disk only
 * after the directory is synced. Every failure throws.
 */
internal fun replaceFile(file: File, unfinished: File, bytes: ByteArray) {
    FileOutputStream(unfinished).use { stream ->
        stream.write(bytes)
        stream.fd.sync()
    }
    if (!unfinished.readBytes().contentEquals(bytes)) throw IOException("A file was not written whole")
    if (!unfinished.renameTo(file)) throw IOException("A file could not be put in place")
}

/** Throws if [file] is still there afterwards. */
internal fun removeFile(file: File) {
    if (!file.delete() && file.exists()) throw IOException("A file could not be removed")
}

/** Puts a rename or removal inside [directory] on disk, which syncing the file itself does not. */
internal fun syncDirectory(directory: File) {
    try {
        val descriptor = Os.open(directory.path, OsConstants.O_RDONLY, 0)
        try {
            Os.fsync(descriptor)
        } finally {
            Os.close(descriptor)
        }
    } catch (error: ErrnoException) {
        throw IOException("A directory could not be synced", error)
    }
}
