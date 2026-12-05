package com.thsantz.aiupscalestudio.media

/** Keeps free space available after allocating the disk-backed RGBA canvas. */
object OutputStoragePolicy {
    const val DEFAULT_RESERVE_BYTES = 64L * 1024L * 1024L

    fun requiredAvailableBytes(outputBytes: Long, reserveBytes: Long = DEFAULT_RESERVE_BYTES): Long {
        require(outputBytes > 0L) { "Tamanho de saída inválido." }
        require(reserveBytes >= 0L) { "Reserva de armazenamento inválida." }
        return Math.addExact(outputBytes, reserveBytes)
    }

    fun hasCapacity(availableBytes: Long, outputBytes: Long, reserveBytes: Long = DEFAULT_RESERVE_BYTES): Boolean {
        require(availableBytes >= 0L) { "Espaço disponível inválido." }
        return availableBytes >= requiredAvailableBytes(outputBytes, reserveBytes)
    }
}
