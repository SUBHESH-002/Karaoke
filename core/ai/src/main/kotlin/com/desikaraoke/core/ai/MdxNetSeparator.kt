package com.desikaraoke.core.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.desikaraoke.core.media.WavUtils
import com.desikaraoke.core.storage.ModelStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.FloatBuffer
import kotlin.coroutines.coroutineContext
import kotlin.math.min

/**
 * Vocal/instrumental separator supporting:
 * 1. ONNX Runtime Mobile inference using UVR MDX-Net Karaoke 2 (or compatible MDX-Net ONNX models).
 * 2. Automatic offline DSP mid-side + spectral center attenuation fallback if no ONNX model is downloaded yet.
 */
class MdxNetSeparator(
    private val modelStorage: ModelStorage,
    private val preferredModelFilename: String = "UVR_MDXNET_KARA_2.onnx",
    private val nFft: Int = 6144,
    private val hopLength: Int = 1024,
    private val dimF: Int = 2048,
    private val dimT: Int = 256
) : VocalSeparator {

    override suspend fun separate(
        input: File,
        outputDirectory: File,
        onProgress: (Float) -> Unit
    ): SeparationResult = withContext(Dispatchers.Default) {
        outputDirectory.mkdirs()
        val vocalsOut = File(outputDirectory, "vocals.wav")
        val instOut = File(outputDirectory, "instrumental.wav")

        val audio = WavUtils.readWav(input)
        val stereo = WavUtils.resampleInterleaved(
            input = audio.samples,
            inputSampleRate = audio.sampleRate,
            inputChannels = audio.channels,
            targetSampleRate = 44100,
            targetChannels = 2
        )

        val modelFile = modelStorage.modelFile("separation", preferredModelFilename)
        if (modelFile.exists() && modelFile.length() > 1024L) {
            runCatching {
                separateWithOnnxMdxNet(
                    stereoSamples = stereo,
                    modelFile = modelFile,
                    vocalsOut = vocalsOut,
                    instOut = instOut,
                    onProgress = onProgress
                )
            }.onSuccess {
                return@withContext SeparationResult(
                    vocals = vocalsOut,
                    instrumental = instOut,
                    engineUsed = "ONNX MDX-Net (${modelFile.name})"
                )
            }
        }

        separateWithSpectralMidSideDsp(
            stereoSamples = stereo,
            vocalsOut = vocalsOut,
            instOut = instOut,
            onProgress = onProgress
        )

        SeparationResult(
            vocals = vocalsOut,
            instrumental = instOut,
            engineUsed = "Offline Mid-Side Spectral DSP (download MDX-Net for AI stems)"
        )
    }

    private suspend fun separateWithOnnxMdxNet(
        stereoSamples: FloatArray,
        modelFile: File,
        vocalsOut: File,
        instOut: File,
        onProgress: (Float) -> Unit
    ) {
        val totalFrames = stereoSamples.size / 2
        val left = FloatArray(totalFrames) { i -> stereoSamples[i * 2] }
        val right = FloatArray(totalFrames) { i -> stereoSamples[i * 2 + 1] }

        val chunkFrames = hopLength * (dimT - 1) + nFft
        val stepFrames = (chunkFrames * 3) / 4 // 25% overlap-add to avoid chunk seams
        val outVocalsL = FloatArray(totalFrames)
        val outVocalsR = FloatArray(totalFrames)
        val normWeights = FloatArray(totalFrames)

        val window = FftUtils.hannWindow(nFft)
        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(4)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }

        env.createSession(modelFile.absolutePath, opts).use { session ->
            val inputName = session.inputNames.first()
            val tensorSize = 1 * 4 * dimF * dimT
            val tensorData = FloatArray(tensorSize)
            val shape = longArrayOf(1L, 4L, dimF.toLong(), dimT.toLong())

            val specRealL = FloatArray(nFft)
            val specImagL = FloatArray(nFft)
            val specRealR = FloatArray(nFft)
            val specImagR = FloatArray(nFft)

            val allFramesRealL = Array(dimT) { FloatArray(nFft / 2 + 1) }
            val allFramesImagL = Array(dimT) { FloatArray(nFft / 2 + 1) }
            val allFramesRealR = Array(dimT) { FloatArray(nFft / 2 + 1) }
            val allFramesImagR = Array(dimT) { FloatArray(nFft / 2 + 1) }

            var pos = 0
            val totalChunks = ((totalFrames + stepFrames - 1) / stepFrames).coerceAtLeast(1)
            var chunkIdx = 0

            while (pos < totalFrames) {
                coroutineContext.ensureActive()
                tensorData.fill(0f)

                for (t in 0 until dimT) {
                    val frameStart = pos + t * hopLength
                    for (n in 0 until nFft) {
                        val sIdx = frameStart + n
                        val l = if (sIdx < totalFrames) left[sIdx] else 0f
                        val r = if (sIdx < totalFrames) right[sIdx] else 0f
                        val w = window[n]
                        specRealL[n] = l * w
                        specImagL[n] = 0f
                        specRealR[n] = r * w
                        specImagR[n] = 0f
                    }
                    FftUtils.fft(specRealL, specImagL, inverse = false)
                    FftUtils.fft(specRealR, specImagR, inverse = false)

                    for (f in 0 until dimF) {
                        allFramesRealL[t][f] = specRealL[f]
                        allFramesImagL[t][f] = specImagL[f]
                        allFramesRealR[t][f] = specRealR[f]
                        allFramesImagR[t][f] = specImagR[f]

                        val baseOffset = f * dimT + t
                        tensorData[0 * dimF * dimT + baseOffset] = specRealL[f]
                        tensorData[1 * dimF * dimT + baseOffset] = specImagL[f]
                        tensorData[2 * dimF * dimT + baseOffset] = specRealR[f]
                        tensorData[3 * dimF * dimT + baseOffset] = specImagR[f]
                    }
                }

                OnnxTensor.createTensor(env, FloatBuffer.wrap(tensorData), shape).use { inputTensor ->
                    session.run(mapOf(inputName to inputTensor)).use { result ->
                        val outTensor = result[0] as OnnxTensor
                        val outBuf = outTensor.floatBuffer
                        val outArr = FloatArray(outBuf.remaining())
                        outBuf.get(outArr)

                        val chunkLen = min(chunkFrames, totalFrames - pos)
                        val chunkVocL = FloatArray(chunkLen)
                        val chunkVocR = FloatArray(chunkLen)
                        val chunkNorm = FloatArray(chunkLen)

                        val fullRealL = FloatArray(nFft)
                        val fullImagL = FloatArray(nFft)
                        val fullRealR = FloatArray(nFft)
                        val fullImagR = FloatArray(nFft)

                        for (t in 0 until dimT) {
                            fullRealL.fill(0f); fullImagL.fill(0f)
                            fullRealR.fill(0f); fullImagR.fill(0f)
                            for (f in 0 until dimF) {
                                val baseOffset = f * dimT + t
                                val rl = outArr[0 * dimF * dimT + baseOffset]
                                val il = outArr[1 * dimF * dimT + baseOffset]
                                val rr = outArr[2 * dimF * dimT + baseOffset]
                                val ir = outArr[3 * dimF * dimT + baseOffset]
                                fullRealL[f] = rl; fullImagL[f] = il
                                fullRealR[f] = rr; fullImagR[f] = ir
                                if (f > 0) {
                                    fullRealL[nFft - f] = rl; fullImagL[nFft - f] = -il
                                    fullRealR[nFft - f] = rr; fullImagR[nFft - f] = -ir
                                }
                            }
                            FftUtils.fft(fullRealL, fullImagL, inverse = true)
                            FftUtils.fft(fullRealR, fullImagR, inverse = true)

                            val tStart = t * hopLength
                            for (n in 0 until nFft) {
                                val outIdx = tStart + n
                                if (outIdx < chunkLen) {
                                    val w = window[n]
                                    chunkVocL[outIdx] += fullRealL[n] * w
                                    chunkVocR[outIdx] += fullRealR[n] * w
                                    chunkNorm[outIdx] += w * w
                                }
                            }
                        }

                        for (i in 0 until chunkLen) {
                            val norm = chunkNorm[i].coerceAtLeast(1e-6f)
                            outVocalsL[pos + i] += chunkVocL[i] / norm
                            outVocalsR[pos + i] += chunkVocR[i] / norm
                            normWeights[pos + i] += 1f
                        }
                    }
                }

                chunkIdx++
                onProgress((chunkIdx.toFloat() / totalChunks).coerceIn(0f, 0.96f))
                pos += stepFrames
            }
        }

        val vocalsInterleaved = FloatArray(totalFrames * 2)
        val instInterleaved = FloatArray(totalFrames * 2)
        for (i in 0 until totalFrames) {
            val w = normWeights[i].coerceAtLeast(1f)
            val vl = (outVocalsL[i] / w).coerceIn(-1f, 1f)
            val vr = (outVocalsR[i] / w).coerceIn(-1f, 1f)
            vocalsInterleaved[i * 2] = vl
            vocalsInterleaved[i * 2 + 1] = vr
            instInterleaved[i * 2] = (left[i] - vl).coerceIn(-1f, 1f)
            instInterleaved[i * 2 + 1] = (right[i] - vr).coerceIn(-1f, 1f)
        }

        WavUtils.writeWavFloatPcm16(vocalsOut, 44100, 2, vocalsInterleaved)
        WavUtils.writeWavFloatPcm16(instOut, 44100, 2, instInterleaved)
        onProgress(1f)
    }

    /**
     * Fast, zero-dependency spectral center-channel isolation + bass retention fallback.
     * Preserves stereo side energy and sub-180 Hz bass/kick in the instrumental while isolating
     * center-panned vocal frequencies (180 Hz - 6 kHz) into the vocal stem.
     */
    private suspend fun separateWithSpectralMidSideDsp(
        stereoSamples: FloatArray,
        vocalsOut: File,
        instOut: File,
        onProgress: (Float) -> Unit
    ) {
        val totalFrames = stereoSamples.size / 2
        val fftSize = 2048
        val hop = 512
        val window = FftUtils.hannWindow(fftSize)

        val vocalsInterleaved = FloatArray(totalFrames * 2)
        val instInterleaved = FloatArray(totalFrames * 2)
        val norm = FloatArray(totalFrames)

        val realM = FloatArray(fftSize)
        val imagM = FloatArray(fftSize)
        val realS = FloatArray(fftSize)
        val imagS = FloatArray(fftSize)
        val vocReal = FloatArray(fftSize)
        val vocImag = FloatArray(fftSize)
        val instMReal = FloatArray(fftSize)
        val instMImag = FloatArray(fftSize)

        val binHz = 44100.0 / fftSize
        val lowCutBin = (180.0 / binHz).toInt()
        val highCutBin = (6500.0 / binHz).toInt()

        var pos = 0
        while (pos < totalFrames) {
            coroutineContext.ensureActive()
            for (n in 0 until fftSize) {
                val idx = pos + n
                val l = if (idx < totalFrames) stereoSamples[idx * 2] else 0f
                val r = if (idx < totalFrames) stereoSamples[idx * 2 + 1] else 0f
                val w = window[n]
                realM[n] = ((l + r) * 0.5f) * w
                imagM[n] = 0f
                realS[n] = ((l - r) * 0.5f) * w
                imagS[n] = 0f
            }

            FftUtils.fftRadix2(realM, imagM, inverse = false)
            FftUtils.fftRadix2(realS, imagS, inverse = false)

            vocReal.fill(0f); vocImag.fill(0f)
            instMReal.fill(0f); instMImag.fill(0f)

            for (k in 0..fftSize / 2) {
                val magM = FftUtils.magnitude(realM[k], imagM[k])
                val magS = FftUtils.magnitude(realS[k], imagS[k])
                val ratio = if (k in lowCutBin..highCutBin) {
                    (magM / (magM + magS + 1e-6f)).coerceIn(0f, 1f)
                } else 0f
                // Soft Wiener-like center vocal mask
                val vocalMask = (ratio * ratio * 0.92f).coerceIn(0f, 0.92f)
                val instMask = 1f - vocalMask

                val vr = realM[k] * vocalMask
                val vi = imagM[k] * vocalMask
                val ir = realM[k] * instMask
                val ii = imagM[k] * instMask

                vocReal[k] = vr; vocImag[k] = vi
                instMReal[k] = ir; instMImag[k] = ii
                if (k > 0 && k < fftSize / 2) {
                    vocReal[fftSize - k] = vr; vocImag[fftSize - k] = -vi
                    instMReal[fftSize - k] = ir; instMImag[fftSize - k] = -ii
                }
            }

            FftUtils.fftRadix2(vocReal, vocImag, inverse = true)
            FftUtils.fftRadix2(instMReal, instMImag, inverse = true)
            FftUtils.fftRadix2(realS, imagS, inverse = true)

            for (n in 0 until fftSize) {
                val idx = pos + n
                if (idx < totalFrames) {
                    val w = window[n]
                    val v = vocReal[n] * w
                    val mInst = instMReal[n] * w
                    val sInst = realS[n] * w

                    vocalsInterleaved[idx * 2] += v
                    vocalsInterleaved[idx * 2 + 1] += v
                    instInterleaved[idx * 2] += mInst + sInst
                    instInterleaved[idx * 2 + 1] += mInst - sInst
                    norm[idx] += w * w
                }
            }

            pos += hop
            if ((pos / hop) % 40 == 0) {
                onProgress((pos.toFloat() / totalFrames.coerceAtLeast(1)).coerceIn(0f, 0.95f))
            }
        }

        for (i in 0 until totalFrames) {
            val w = norm[i].coerceAtLeast(1e-6f)
            vocalsInterleaved[i * 2] = (vocalsInterleaved[i * 2] / w).coerceIn(-1f, 1f)
            vocalsInterleaved[i * 2 + 1] = (vocalsInterleaved[i * 2 + 1] / w).coerceIn(-1f, 1f)
            instInterleaved[i * 2] = (instInterleaved[i * 2] / w).coerceIn(-1f, 1f)
            instInterleaved[i * 2 + 1] = (instInterleaved[i * 2 + 1] / w).coerceIn(-1f, 1f)
        }

        WavUtils.writeWavFloatPcm16(vocalsOut, 44100, 2, vocalsInterleaved)
        WavUtils.writeWavFloatPcm16(instOut, 44100, 2, instInterleaved)
        onProgress(1f)
    }
}
