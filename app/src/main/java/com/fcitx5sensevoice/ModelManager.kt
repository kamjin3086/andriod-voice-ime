package com.fcitx5sensevoice

import android.content.Context
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest

internal data class ModelBundle(val directory: String, val hashes: Map<String, String>) {
    fun verify(directory: File): Boolean = hashes.all { (name, sha256) ->
        ModelChecksum.matches(directory.resolve(name), sha256)
    }
}

internal class ModelManager(private val context: Context) {
    fun installFromAssets(bundle: ModelBundle): File {
        val installed = context.filesDir.resolve(bundle.directory)
        if (bundle.verify(installed)) return installed

        val staging = context.filesDir.resolve("${bundle.directory}.installing")
        staging.deleteRecursively()
        check(staging.mkdirs()) { "Cannot create model staging directory" }
        try {
            for (name in bundle.hashes.keys) {
                copyAsset("${bundle.directory}/$name", staging.resolve(name))
            }
            check(bundle.verify(staging)) { "Bundled model SHA-256 verification failed" }
            staging.listFiles().orEmpty().forEach { check(it.setReadOnly()) { "Cannot protect model file" } }
            check(installed.deleteRecursively()) { "Cannot replace invalid model" }
            check(staging.renameTo(installed)) { "Cannot install bundled model" }
            return installed
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun copyAsset(assetPath: String, destination: File) {
        val input = try {
            context.assets.open(assetPath)
        } catch (error: FileNotFoundException) {
            throw FileNotFoundException("Bundled model asset is missing: $assetPath").apply { initCause(error) }
        }
        input.use { source -> destination.outputStream().buffered().use(source::copyTo) }
    }
}

internal object ModelChecksum {
    fun matches(file: File, expectedSha256: String): Boolean = sha256(file) == expectedSha256

    private fun sha256(file: File): String? {
        if (!file.isFile) return null
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(CHECKSUM_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    private const val CHECKSUM_BUFFER_SIZE = 1024 * 1024
}
