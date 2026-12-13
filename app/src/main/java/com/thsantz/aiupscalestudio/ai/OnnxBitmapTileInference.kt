package com.thsantz.aiupscalestudio.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import com.thsantz.aiupscalestudio.media.TileInference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.roundToInt

enum class ModelChannelOrder { RGB, BGR }

/**
 * Explicit tensor contract for an exported image super-resolution ONNX model.
 * Supports float32 NCHW tensors shaped [1,3,H,W].
 */
data class OnnxImageModelSpec(
    val inputName: String,
    val outputName: String,
    val scaleFactor: Int,
    val channelOrder: ModelChannelOrder = ModelChannelOrder.RGB,
    val inputScale: Float = 1f / 255f,
    val inputBias: Float = 0f,
    val outputScale: Float = 255f,
    val outputBias: Float = 0f
) {
    init {
        require(inputName.isNotBlank() && outputName.isNotBlank())
        require(scaleFactor in setOf(2, 4, 8))
        require(inputScale.isFinite() && inputScale != 0f && inputBias.isFinite())
        require(outputScale.isFinite() && outputBias.isFinite())
    }
}

/** Real ONNX inference adapter for Android Bitmap tiles. */
class OnnxBitmapTileInference(
    private val model: OnnxModelSession,
    private val spec: OnnxImageModelSpec
) : TileInference<Bitmap> {
    private val inferenceLock = Any()
    private var inputPixels = IntArray(0)
    private var inputStorage: ByteBuffer? = null
    private var inputFloats: FloatBuffer? = null
    private var outputRowPixels = IntArray(0)

    init {
        require(spec.inputName in model.inputNames) { "O nome do tensor de entrada não existe no modelo." }
        require(spec.outputName in model.outputNames) { "O nome do tensor de saída não existe no modelo." }
    }

    override suspend fun upscale(tile: Bitmap, scale: Int): Bitmap = withContext(Dispatchers.Default) {
        val coroutineContext = currentCoroutineContext()
        coroutineContext.ensureActive()
        require(!tile.isRecycled) { "O tile de entrada já foi liberado." }
        require(scale in 2..5) { "A escala solicitada deve estar entre 2x e 5x." }

        synchronized(inferenceLock) {
            val inputWidth = tile.width
            val inputHeight = tile.height
            val inputPixelCount = Math.multiplyExact(inputWidth, inputHeight)
            if (inputPixels.size < inputPixelCount) inputPixels = IntArray(inputPixelCount)
            tile.getPixels(inputPixels, 0, inputWidth, 0, 0, inputWidth, inputHeight)

            val tensorBytes = Math.multiplyExact(Math.multiplyExact(inputPixelCount, 3), Float.SIZE_BYTES)
            if (inputStorage == null || inputStorage!!.capacity() < tensorBytes) {
                inputStorage = ByteBuffer.allocateDirect(tensorBytes).order(ByteOrder.nativeOrder())
                inputFloats = inputStorage!!.asFloatBuffer()
            }
            val tensorData = checkNotNull(inputFloats)
            tensorData.clear()
            val planeSize = inputPixelCount
            for (y in 0 until inputHeight) {
                coroutineContext.ensureActive()
                val rowOffset = y * inputWidth
                for (x in 0 until inputWidth) {
                    val index = rowOffset + x
                    val color = inputPixels[index]
                    // Bitmap pixels are ARGB ints; extract channels directly in the hot loop.
                    val red = ((color ushr 16) and 0xFF) * spec.inputScale + spec.inputBias
                    val green = ((color ushr 8) and 0xFF) * spec.inputScale + spec.inputBias
                    val blue = (color and 0xFF) * spec.inputScale + spec.inputBias
                    if (spec.channelOrder == ModelChannelOrder.RGB) {
                        tensorData.put(index, red)
                        tensorData.put(planeSize + index, green)
                        tensorData.put(planeSize * 2 + index, blue)
                    } else {
                        tensorData.put(index, blue)
                        tensorData.put(planeSize + index, green)
                        tensorData.put(planeSize * 2 + index, red)
                    }
                }
            }
            tensorData.position(0)

            tensorData.limit(inputPixelCount * 3)
            val inputTensor = OnnxTensor.createTensor(
                model.environment,
                tensorData,
                longArrayOf(1, 3, inputHeight.toLong(), inputWidth.toLong())
            )
            try {
                coroutineContext.ensureActive()
                model.session.run(mapOf(spec.inputName to inputTensor)).use { result ->
                    // OrtSession.Result.get(String) returns Optional<OnnxValue>, not OnnxValue.
                    // Unwrap it before checking the concrete ONNX value type.
                    val outputValue = result.get(spec.outputName).orElseThrow {
                        IllegalStateException(
                            "A saída '${spec.outputName}' não foi retornada. Saídas disponíveis: ${model.outputNames.joinToString()}."
                        )
                    }
                    val output = outputValue as? OnnxTensor
                        ?: throw IllegalStateException(
                            "A saída '${spec.outputName}' existe, mas é ${outputValue.type}, não um tensor."
                        )
                    val info = output.info as? TensorInfo
                        ?: throw IllegalStateException("O modelo retornou metadados de tensor inválidos.")
                    val shape = info.shape
                    require(shape.size == 4 && shape[0] == 1L && shape[1] == 3L) {
                        "O modelo deve retornar um tensor NCHW [1,3,H,W]."
                    }
                    val expectedWidth = Math.multiplyExact(inputWidth, spec.scaleFactor)
                    val expectedHeight = Math.multiplyExact(inputHeight, spec.scaleFactor)
                    require(shape[2] == expectedHeight.toLong() && shape[3] == expectedWidth.toLong()) {
                        "A dimensão de saída não corresponde à escala declarada no catálogo."
                    }

                    val outputData = output.floatBuffer
                        ?: throw IllegalStateException("A saída do modelo não pode ser convertida para float32.")
                    val outputPlane = Math.multiplyExact(expectedWidth, expectedHeight)
                    val expectedValues = Math.multiplyExact(outputPlane, 3)
                    require(outputData.remaining() >= expectedValues) {
                        "O tensor de saída contém menos valores que o esperado."
                    }
                    val outputBitmap = Bitmap.createBitmap(expectedWidth, expectedHeight, Bitmap.Config.ARGB_8888)
                    try {
                        if (outputRowPixels.size < expectedWidth) outputRowPixels = IntArray(expectedWidth)
                        val rowPixels = outputRowPixels
                        for (y in 0 until expectedHeight) {
                            coroutineContext.ensureActive()
                            val rowOffset = y * expectedWidth
                            for (x in 0 until expectedWidth) {
                                val index = rowOffset + x
                                val first = outputData.get(index)
                                val green = outputData.get(outputPlane + index)
                                val third = outputData.get(outputPlane * 2 + index)
                                val redValue = if (spec.channelOrder == ModelChannelOrder.RGB) first else third
                                val blueValue = if (spec.channelOrder == ModelChannelOrder.RGB) third else first
                                val red = ((redValue * spec.outputScale + spec.outputBias).roundToInt()).coerceIn(0, 255)
                                val greenValue = ((green * spec.outputScale + spec.outputBias).roundToInt()).coerceIn(0, 255)
                                val blue = ((blueValue * spec.outputScale + spec.outputBias).roundToInt()).coerceIn(0, 255)
                                rowPixels[x] = (0xFF shl 24) or (red shl 16) or (greenValue shl 8) or blue
                            }
                            outputBitmap.setPixels(rowPixels, 0, expectedWidth, 0, y, expectedWidth, 1)
                        }
                        if (scale == spec.scaleFactor) {
                            outputBitmap
                        } else {
                            val targetWidth = Math.multiplyExact(inputWidth, scale)
                            val targetHeight = Math.multiplyExact(inputHeight, scale)
                            try {
                                Bitmap.createScaledBitmap(outputBitmap, targetWidth, targetHeight, true)
                            } finally {
                                outputBitmap.recycle()
                            }
                        }
                    } catch (failure: Throwable) {
                        outputBitmap.recycle()
                        throw failure
                    }
                }
            } finally {
                inputTensor.close()
            }
        }
    }
}
