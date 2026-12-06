package com.thsantz.aiupscalestudio.ai

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.os.Build
import com.thsantz.aiupscalestudio.core.AccelerationPreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

enum class OnnxExecutionBackend { CPU, XNNPACK, NNAPI }

data class OnnxRuntimePolicy(
    val preferredBackend: OnnxExecutionBackend,
    val intraOpThreads: Int
) {
    companion object {
        fun forDevice(
            preference: AccelerationPreference,
            availableProcessors: Int,
            sdkInt: Int = Build.VERSION.SDK_INT,
            availableMemoryBytes: Long = Long.MAX_VALUE
        ): OnnxRuntimePolicy {
            val memoryThreadLimit = when {
                availableMemoryBytes < 1536L * 1024L * 1024L -> 1
                availableMemoryBytes < 3L * 1024L * 1024L * 1024L -> 2
                else -> 4
            }
            val threads = availableProcessors.coerceIn(1, 4).coerceAtMost(memoryThreadLimit)
            val backend = when (preference) {
                AccelerationPreference.CPU_ONLY -> OnnxExecutionBackend.CPU
                AccelerationPreference.GPU_PREFERRED -> if (sdkInt >= Build.VERSION_CODES.O_MR1) OnnxExecutionBackend.NNAPI else OnnxExecutionBackend.CPU
                AccelerationPreference.AUTOMATIC -> OnnxExecutionBackend.XNNPACK
            }
            return OnnxRuntimePolicy(backend, threads)
        }
    }
}

/**
 * Opens a verified ONNX file from the app-private model directory.
 *
 * XNNPACK is the conservative automatic choice. NNAPI is attempted only when explicitly
 * requested; if provider initialization fails, the model is reopened with CPU execution.
 * A successful NNAPI session does not guarantee every graph node runs on an accelerator.
 */
object OnnxModelRuntime {
    suspend fun open(
        modelFile: File,
        privateModelsDirectory: File,
        expectedSha256: String,
        preference: AccelerationPreference,
        availableProcessors: Int = Runtime.getRuntime().availableProcessors(),
        availableMemoryBytes: Long = Long.MAX_VALUE,
        availableMemoryBytesProvider: (() -> Long)? = null
    ): OnnxModelSession = withContext(Dispatchers.IO) {
        require(expectedSha256.matches(Regex("[a-fA-F0-9]{64}"))) {
            "O SHA-256 esperado deve conter 64 caracteres hexadecimais."
        }
        val root = privateModelsDirectory.canonicalFile.toPath()
        val modelPath = modelFile.canonicalFile.toPath()
        require(modelPath.startsWith(root) && modelPath != root) {
            "O modelo precisa estar dentro do diretório privado de modelos do aplicativo."
        }
        require(modelFile.isFile && modelFile.length() > 0L) {
            "Arquivo de modelo ausente ou vazio."
        }
        val actualHash = sha256(modelFile)
        require(actualHash.equals(expectedSha256, ignoreCase = true)) {
            "A verificação SHA-256 do modelo falhou."
        }

        val policy = OnnxRuntimePolicy.forDevice(
            preference = preference,
            availableProcessors = availableProcessors,
            availableMemoryBytes = availableMemoryBytesProvider?.invoke() ?: availableMemoryBytes
        )
        val environment = OrtEnvironment.getEnvironment()
        try {
            createSession(environment, modelFile, policy)
        } catch (acceleratorFailure: Exception) {
            if (policy.preferredBackend == OnnxExecutionBackend.CPU) throw acceleratorFailure

            // On Qualcomm devices, NNAPI may be exposed but fail to initialize a
            // provider for a particular driver/model. Prefer XNNPACK before the
            // generic CPU provider so the fallback still uses optimized ARM kernels.
            val fallbackBackends = when (policy.preferredBackend) {
                OnnxExecutionBackend.NNAPI -> listOf(
                    OnnxExecutionBackend.XNNPACK,
                    OnnxExecutionBackend.CPU
                )
                OnnxExecutionBackend.XNNPACK -> listOf(OnnxExecutionBackend.CPU)
                OnnxExecutionBackend.CPU -> emptyList()
            }
            var lastFailure: Exception = acceleratorFailure
            for (fallbackBackend in fallbackBackends) {
                try {
                    return@withContext createSession(
                        environment,
                        modelFile,
                        policy.copy(preferredBackend = fallbackBackend)
                    ).also {
                        it.fallbackReason =
                            "${policy.preferredBackend} indisponível (${acceleratorFailure.message ?: "erro desconhecido"}); usando $fallbackBackend"
                    }
                } catch (fallbackFailure: Exception) {
                    fallbackFailure.addSuppressed(lastFailure)
                    lastFailure = fallbackFailure
                }
            }
            throw lastFailure
        }
    }

    private fun createSession(
        environment: OrtEnvironment,
        modelFile: File,
        policy: OnnxRuntimePolicy
    ): OnnxModelSession {
        val options = OrtSession.SessionOptions()
        try {
            options.setIntraOpNumThreads(policy.intraOpThreads)
            options.setInterOpNumThreads(1)
            options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            options.setMemoryPatternOptimization(true)
            when (policy.preferredBackend) {
                OnnxExecutionBackend.CPU -> options.addCPU(true)
                OnnxExecutionBackend.XNNPACK -> {
                    options.addXnnpack(mapOf("intra_op_num_threads" to policy.intraOpThreads.toString()))
                    options.addCPU(true)
                }
                OnnxExecutionBackend.NNAPI -> {
                    options.addNnapi()
                    options.addCPU(true)
                }
            }
            val session = environment.createSession(modelFile.absolutePath, options)
            return OnnxModelSession(
                session = session,
                options = options,
                environment = environment,
                requestedBackend = policy.preferredBackend,
                intraOpThreads = policy.intraOpThreads
            )
        } catch (failure: Throwable) {
            runCatching { options.close() }.onFailure(failure::addSuppressed)
            throw failure
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count > 0) digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/** Owns both objects; ONNX Runtime requires session options to outlive the session. */
class OnnxModelSession internal constructor(
    val session: OrtSession,
    private val options: OrtSession.SessionOptions,
    internal val environment: OrtEnvironment,
    val requestedBackend: OnnxExecutionBackend,
    val intraOpThreads: Int
) : AutoCloseable {
    @Volatile
    var fallbackReason: String? = null
        internal set

    val inputNames: Set<String> get() = session.inputNames
    val outputNames: Set<String> get() = session.outputNames

    override fun close() {
        try {
            session.close()
        } finally {
            options.close()
        }
    }
}
