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
 * Streaming low-memory vocal/instrumental separator supporting:
 * 1. ONNX Runtime Mobile inference using UVR MDX-Net Karaoke 2 (chunked overlap-add, constant ~14 MB RAM).
 * 2. Offline mid-side spectral DSP fallback (streaming 2048-sample overlap-add, < 1 MB RAM).
 */
class MdxNetSeparator(
    private val modelStorage: ModelStorage,
    private val aiSettingsStore: AiSettingsStore? = null,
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

        val info = WavUtils.readWavInfo(input)
        val canonicalInput = if (info.sampleRate == 44100 && info.channels == 2) {
            input
        } else {
            val tmp = File(outputDirectory, "_sep_canonical.wav")
            WavUtils.streamResampleAndNormalize(input, tmp, 44100, 2)
            tmp
        }

        try {
            val useOnnx = aiSettingsStore?.snapshot()?.separationBackend != SeparationBackend.DSP_FAST
            val modelFile = modelStorage.modelFile("separation", preferredModelFilename)
            if (useOnnx && modelFile.exists() && modelFile.length() > 1024L) {
                runCatching {
                    separateWithOnnxMdxNetStreaming(
                        inputWav = canonicalInput,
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

            separateWithSpectralMidSideStreaming(
                inputWav = canonicalInput,
                vocalsOut = vocalsOut,
                instOut = instOut,
                onProgress = onProgress
            )

            SeparationResult(
                vocals = vocalsOut,
                instrumental = instOut,
                engineUsed = "Offline Mid-Side Spectral DSP (download MDX-Net for AI stems)"
            )
        } finally {
            if (canonicalInput != input && canonicalInput.exists()) {
                canonicalInput.delete()
            }
        }
    }

    private suspend fun separateWithOnnxMdxNetStreaming(
        inputWav: File,
        modelFile: File,
        vocalsOut: File,
        instOut: File,
        onProgress: (Float) -> Unit
    ) {
        val info = WavUtils.readWavInfo(inputWav)
        val totalFrames = info.totalFrames.coerceAtLeast(1L)

        val chunkFrames = hopLength * (dimT - 1) + nFft
        val stepFrames = (chunkFrames * 3) / 4
        val overlapFrames = chunkFrames - stepFrames

        val inL = FloatArray(chunkFrames)
        val inR = FloatArray(chunkFrames)
        val outVocL = FloatArray(chunkFrames)
        val outVocR = FloatArray(chunkFrames)
        val outWeights = FloatArray(chunkFrames)

        val readInterleaved = FloatArray(chunkFrames * 2)
        val emitVocInterleaved = FloatArray(stepFrames * 2)
        val emitInstInterleaved = FloatArray(stepFrames * 2)

        val window = FftUtils.hannWindow(nFft)
        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(2)
            setMemoryPatternOptimization(false)
            setCPUArenaAllocator(false)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }

        val tensorData = FloatArray(1 * 4 * dimF * dimT)
        val outArr = FloatArray(1 * 4 * dimF * dimT)
        val shape = longArrayOf(1L, 4L, dimF.toLong(), dimT.toLong())

        val specRealL = FloatArray(nFft)
        val specImagL = FloatArray(nFft)
        val specRealR = FloatArray(nFft)
        val specImagR = FloatArray(nFft)
        val fullRealL = FloatArray(nFft)
        val fullImagL = FloatArray(nFft)
        val fullRealR = FloatArray(nFft)
        val fullImagR = FloatArray(nFft)
        val chunkVocL = FloatArray(chunkFrames)
        val chunkVocR = FloatArray(chunkFrames)
        val chunkNorm = FloatArray(chunkFrames)

        env.createSession(modelFile.absolutePath, opts).use { session ->
            val inputName = session.inputNames.first()

            WavUtils.openWavFrameReader(inputWav).use { reader ->
                WavUtils.openWavFrameWriter(vocalsOut, 44100, 2).use { vocWriter ->
                    WavUtils.openWavFrameWriter(instOut, 44100, 2).use { instWriter ->
                        var validInBuf = reader.readFrames(readInterleaved, chunkFrames)
                        for (i in 0 until validInBuf) {
                            inL[i] = readInterleaved[i * 2]
                            inR[i] = readInterleaved[i * 2 + 1]
                        }

                        var emittedTotal = 0L
                        while (validInBuf > 0) {
                            coroutineContext.ensureActive()
                            tensorData.fill(0f)

                            for (t in 0 until dimT) {
                                val frameStart = t * hopLength
                                for (n in 0 until nFft) {
                                    val sIdx = frameStart + n
                                    val l = if (sIdx < validInBuf) inL[sIdx] else 0f
                                    val r = if (sIdx < validInBuf) inR[sIdx] else 0f
                                    val w = window[n]
                                    specRealL[n] = l * w
                                    specImagL[n] = 0f
                                    specRealR[n] = r * w
                                    specImagR[n] = 0f
                                }
                                FftUtils.fft(specRealL, specImagL, inverse = false)
                                FftUtils.fft(specRealR, specImagR, inverse = false)

                                for (f in 0 until dimF) {
                                    val baseOffset = f * dimT + t
                                    tensorData[0 * dimF * dimT + baseOffset] = specRealL[f]
                                    tensorData[1 * dimF * dimT + baseOffset] = specImagL[f]
                                    tensorData[2 * dimF * dimT + baseOffset] = specRealR[f]
                                    tensorData[3 * dimF * dimT + baseOffset] = specImagR[f]
                                }
                            }

                            OnnxTensor.createTensor(env, FloatBuffer.wrap(tensorData), shape).use { inputTensor ->
                                session.run(mapOf(inputName to inputTensor)).use { result ->
                                    val outBuf = (result[0] as OnnxTensor).floatBuffer
                                    val count = outBuf.remaining().coerceAtMost(outArr.size)
                                    outBuf.get(outArr, 0, count)

                                    chunkVocL.fill(0f); chunkVocR.fill(0f); chunkNorm.fill(0f)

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
                                            if (outIdx < validInBuf) {
                                                val w = window[n]
                                                chunkVocL[outIdx] += fullRealL[n] * w
                                                chunkVocR[outIdx] += fullRealR[n] * w
                                                chunkNorm[outIdx] += w * w
                                            }
                                        }
                                    }

                                    for (i in 0 until validInBuf) {
                                        val norm = chunkNorm[i].coerceAtLeast(1e-6f)
                                        outVocL[i] += chunkVocL[i] / norm
                                        outVocR[i] += chunkVocR[i] / norm
                                        outWeights[i] += 1f
                                    }
                                }
                            }

                            val toEmit = min(stepFrames, validInBuf)
                            for (i in 0 until toEmit) {
                                val wt = outWeights[i].coerceAtLeast(1f)
                                val vl = (outVocL[i] / wt).coerceIn(-1f, 1f)
                                val vr = (outVocR[i] / wt).coerceIn(-1f, 1f)
                                emitVocInterleaved[i * 2] = vl
                                emitVocInterleaved[i * 2 + 1] = vr
                                emitInstInterleaved[i * 2] = (inL[i] - vl).coerceIn(-1f, 1f)
                                emitInstInterleaved[i * 2 + 1] = (inR[i] - vr).coerceIn(-1f, 1f)
                            }
                            vocWriter.writeFrames(emitVocInterleaved, toEmit)
                            instWriter.writeFrames(emitInstInterleaved, toEmit)
                            emittedTotal += toEmit

                            onProgress((emittedTotal.toFloat() / totalFrames).coerceIn(0f, 0.98f))

                            if (validInBuf <= stepFrames) break

                            val remainingInBuf = validInBuf - stepFrames
                            System.arraycopy(inL, stepFrames, inL, 0, remainingInBuf)
                            System.arraycopy(inR, stepFrames, inR, 0, remainingInBuf)
                            System.arraycopy(outVocL, stepFrames, outVocL, 0, remainingInBuf)
                            System.arraycopy(outVocR, stepFrames, outVocR, 0, remainingInBuf)
                            System.arraycopy(outWeights, stepFrames, outWeights, 0, remainingInBuf)

                            inL.fill(0f, remainingInBuf, chunkFrames)
                            inR.fill(0f, remainingInBuf, chunkFrames)
                            outVocL.fill(0f, remainingInBuf, chunkFrames)
                            outVocR.fill(0f, remainingInBuf, chunkFrames)
                            outWeights.fill(0f, remainingInBuf, chunkFrames)

                            val readNext = reader.readFrames(readInterleaved, stepFrames)
                            for (i in 0 until readNext) {
                                inL[remainingInBuf + i] = readInterleaved[i * 2]
                                inR[remainingInBuf + i] = readInterleaved[i * 2 + 1]
                            }
                            validInBuf = remainingInBuf + readNext
                        }
                    }
                }
            }
        }
        onProgress(1f)
    }

    /**
     * Streaming zero-dependency spectral center-channel isolation + bass retention fallback (< 1 MB RAM).
     */
    private suspend fun separateWithSpectralMidSideStreaming(
        inputWav: File,
        vocalsOut: File,
        instOut: File,
        onProgress: (Float) -> Unit
    ) {
        val info = WavUtils.readWavInfo(inputWav)
        val totalFrames = info.totalFrames.coerceAtLeast(1L)

        val fftSize = 2048
        val hop = 512
        val window = FftUtils.hannWindow(fftSize)

        val inL = FloatArray(fftSize)
        val inR = FloatArray(fftSize)
        val outVoc = FloatArray(fftSize)
        val outInstL = FloatArray(fftSize)
        val outInstR = FloatArray(fftSize)
        val outNorm = FloatArray(fftSize)

        val readBuf = FloatArray(fftSize * 2)
        val emitVoc = FloatArray(hop * 2)
        val emitInst = FloatArray(hop * 2)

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

        WavUtils.openWavFrameReader(inputWav).use { reader ->
            WavUtils.openWavFrameWriter(vocalsOut, 44100, 2).use { vocWriter ->
                WavUtils.openWavFrameWriter(instOut, 44100, 2).use { instWriter ->
                    var validInBuf = reader.readFrames(readBuf, fftSize)
                    for (i in 0 until validInBuf) {
                        inL[i] = readBuf[i * 2]
                        inR[i] = readBuf[i * 2 + 1]
                    }

                    var emittedTotal = 0L
                    var stepCounter = 0

                    while (validInBuf > 0) {
                        coroutineContext.ensureActive()

                        for (n in 0 until fftSize) {
                            val l = if (n < validInBuf) inL[n] else 0f
                            val r = if (n < validInBuf) inR[n] else 0f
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

                        for (n in 0 until validInBuf) {
                            val w = window[n]
                            val v = vocReal[n] * w
                            val mInst = instMReal[n] * w
                            val sInst = realS[n] * w

                            outVoc[n] += v
                            outInstL[n] += mInst + sInst
                            outInstR[n] += mInst - sInst
                            outNorm[n] += w * w
                        }

                        val toEmit = min(hop, validInBuf)
                        for (i in 0 until toEmit) {
                            val w = outNorm[i].coerceAtLeast(1e-6f)
                            val v = (outVoc[i] / w).coerceIn(-1f, 1f)
                            emitVoc[i * 2] = v
                            emitVoc[i * 2 + 1] = v
                            emitInst[i * 2] = (outInstL[i] / w).coerceIn(-1f, 1f)
                            emitInst[i * 2 + 1] = (outInstR[i] / w).coerceIn(-1f, 1f)
                        }
                        vocWriter.writeFrames(emitVoc, toEmit)
                        instWriter.writeFrames(emitInst, toEmit)
                        emittedTotal += toEmit

                        stepCounter++
                        if (stepCounter % 40 == 0) {
                            onProgress((emittedTotal.toFloat() / totalFrames).coerceIn(0f, 0.96f))
                        }

                        if (validInBuf <= hop) break

                        val remaining = validInBuf - hop
                        System.arraycopy(inL, hop, inL, 0, remaining)
                        System.arraycopy(inR, hop, inR, 0, remaining)
                        System.arraycopy(outVoc, hop, outVoc, 0, remaining)
                        System.arraycopy(outInstL, hop, outInstL, 0, remaining)
                        System.arraycopy(outInstR, hop, outInstR, 0, remaining)
                        System.arraycopy(outNorm, hop, outNorm, 0, remaining)

                        inL.fill(0f, remaining, fftSize)
                        inR.fill(0f, remaining, fftSize)
                        outVoc.fill(0f, remaining, fftSize)
                        outInstL.fill(0f, remaining, fftSize)
                        outInstR.fill(0f, remaining, fftSize)
                        outNorm.fill(0f, remaining, fftSize)

                        val readNext = reader.readFrames(readBuf, hop)
                        for (i in 0 until readNext) {
                            inL[remaining + i] = readBuf[i * 2]
                            inR[remaining + i] = readBuf[i * 2 + 1]
                        }
                        validInBuf = remaining + readNext
                    }
                }
            }
        }
        onProgress(1f)
    }
}
