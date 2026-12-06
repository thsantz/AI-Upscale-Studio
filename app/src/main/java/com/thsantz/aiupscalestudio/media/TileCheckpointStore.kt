package com.thsantz.aiupscalestudio.media

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Atomic, versioned tile-completion journal.
 *
 * The caller must durably flush the corresponding output region BEFORE calling
 * [markCompleted]. This class deliberately does not claim to resume a pipeline by
 * itself; it stores only the journal needed by a checkpoint-aware sink/worker.
 */
class TileCheckpointStore(
    private val directory: File,
    identity: Identity,
    private val tileCount: Int
) {
    data class Identity(
        val sourceFingerprint: String,
        val modelSha256: String,
        val scale: Int,
        val imageWidth: Int,
        val imageHeight: Int,
        val tileEdge: Int,
        val overlap: Int
    ) {
        init {
            require(sourceFingerprint.isNotBlank())
            require(modelSha256.matches(Regex("[a-fA-F0-9]{64}")))
            require(scale in setOf(2, 4, 8))
            require(imageWidth > 0 && imageHeight > 0)
            require(tileEdge >= 64 && overlap >= 0 && overlap < tileEdge / 2)
        }

        internal fun stableKey(): String = listOf(
            sourceFingerprint,
            modelSha256.lowercase(),
            scale.toString(),
            imageWidth.toString(),
            imageHeight.toString(),
            tileEdge.toString(),
            overlap.toString()
        ).joinToString("|")
    }

    private val identityHash = sha256(identity.stableKey())
    private val checkpointFile = File(directory, "tile-$identityHash.chk")
    private val completed = BooleanArray(tileCount)
    private val checksums = LongArray(tileCount)

    init {
        require(tileCount > 0)
    }

    @Synchronized
    fun load(): Int {
        completed.fill(false)
        checksums.fill(0L)
        if (!checkpointFile.isFile) return 0
        return try {
            DataInputStream(FileInputStream(checkpointFile)).use { input ->
                require(input.readInt() == MAGIC)
                require(input.readInt() == VERSION)
                require(input.readUTF() == identityHash)
                require(input.readInt() == tileCount)
                val byteCount = input.readInt()
                require(byteCount == (tileCount + 7) / 8)
                val bits = ByteArray(byteCount)
                input.readFully(bits)
                for (index in 0 until tileCount) {
                    completed[index] = (bits[index / 8].toInt() and (1 shl (index % 8))) != 0
                    checksums[index] = input.readLong()
                }
                require(input.read() == -1) { "Dados extras no checkpoint." }
                completed.count { it }
            }
        } catch (_: Exception) {
            completed.fill(false)
            checksums.fill(0L)
            0
        }
    }

    /**
     * Call only after the tile pixels have been flushed successfully to the output file.
     * Repeated calls for the same tile are safe and idempotent.
     */
    @Synchronized
    fun markCompleted(tileIndex: Int, checksum: Long): Int {
        require(tileIndex in 0 until tileCount)
        if (completed[tileIndex] && checksums[tileIndex] == checksum) return completed.count { it }
        val previousCompleted = completed[tileIndex]
        val previousChecksum = checksums[tileIndex]
        completed[tileIndex] = true
        checksums[tileIndex] = checksum
        try {
            persistAtomically()
        } catch (failure: Exception) {
            completed[tileIndex] = previousCompleted
            checksums[tileIndex] = previousChecksum
            throw failure
        }
        return completed.count { it }
    }

    @Synchronized
    fun checksum(tileIndex: Int): Long? {
        require(tileIndex in 0 until tileCount)
        return if (completed[tileIndex]) checksums[tileIndex] else null
    }

    @Synchronized
    fun invalidate(tileIndex: Int): Boolean {
        require(tileIndex in 0 until tileCount)
        if (!completed[tileIndex]) return true
        completed[tileIndex] = false
        val previousChecksum = checksums[tileIndex]
        checksums[tileIndex] = 0L
        return try {
            persistAtomically()
            true
        } catch (_: Exception) {
            completed[tileIndex] = true
            checksums[tileIndex] = previousChecksum
            false
        }
    }

    @Synchronized
    fun isCompleted(tileIndex: Int): Boolean {
        require(tileIndex in 0 until tileCount)
        return completed[tileIndex]
    }

    @Synchronized
    fun completedCount(): Int = completed.count { it }

    @Synchronized
    fun completedIndices(): Set<Int> = completed.indices.filterTo(LinkedHashSet()) { completed[it] }

    @Synchronized
    fun clear(): Boolean {
        val deleted = !checkpointFile.exists() || checkpointFile.delete()
        if (deleted) {
            completed.fill(false)
            checksums.fill(0L)
        }
        return deleted
    }

    private fun persistAtomically() {
        if (!directory.exists() && !directory.mkdirs()) {
            throw java.io.IOException("Não foi possível criar a pasta de checkpoints.")
        }
        val bits = ByteArray((tileCount + 7) / 8)
        for (index in 0 until tileCount) {
            if (completed[index]) bits[index / 8] =
                (bits[index / 8].toInt() or (1 shl (index % 8))).toByte()
        }
        val temporary = File.createTempFile("tile-checkpoint-", ".tmp", directory)
        try {
            FileOutputStream(temporary).use { stream ->
                val output = DataOutputStream(stream)
                output.writeInt(MAGIC)
                output.writeInt(VERSION)
                output.writeUTF(identityHash)
                output.writeInt(tileCount)
                output.writeInt(bits.size)
                output.write(bits)
                checksums.forEach(output::writeLong)
                output.flush()
                stream.fd.sync()
            }
            try {
                Files.move(
                    temporary.toPath(),
                    checkpointFile.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (atomicFailure: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(
                    temporary.toPath(),
                    checkpointFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }
        } finally {
            temporary.delete()
        }
    }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    companion object {
        private const val MAGIC = 0x41555043 // AUPC
        private const val VERSION = 2
    }
}
