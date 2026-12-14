package com.desikaraoke.core.ai

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Exact real-to-complex FFT/IFFT supporting power-of-2 sizes AND 3 * 2^k sizes (e.g., nFft = 6144 for MDX-Net).
 */
object FftUtils {

    fun hannWindow(size: Int): FloatArray {
        val window = FloatArray(size)
        val factor = (2.0 * PI) / size
        for (n in 0 until size) {
            window[n] = (0.5 * (1.0 - cos(factor * n))).toFloat()
        }
        return window
    }

    /**
     * In-place radix-2 Cooley-Tukey complex FFT for power-of-2 length N.
     */
    fun fftRadix2(real: FloatArray, imag: FloatArray, inverse: Boolean = false) {
        val n = real.size
        require(n == imag.size && (n and (n - 1)) == 0) { "Length must be a power of 2: $n" }

        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
        }

        val sign = if (inverse) 1.0 else -1.0
        var len = 2
        while (len <= n) {
            val half = len shr 1
            val angleStep = sign * 2.0 * PI / len
            val wStepR = cos(angleStep)
            val wStepI = sin(angleStep)

            var start = 0
            while (start < n) {
                var wR = 1.0
                var wI = 0.0
                for (k in 0 until half) {
                    val i0 = start + k
                    val i1 = i0 + half
                    val tR = (wR * real[i1] - wI * imag[i1]).toFloat()
                    val tI = (wR * imag[i1] + wI * real[i1]).toFloat()
                    real[i1] = real[i0] - tR
                    imag[i1] = imag[i0] - tI
                    real[i0] += tR
                    imag[i0] += tI

                    val nextWR = wR * wStepR - wI * wStepI
                    wI = wR * wStepI + wI * wStepR
                    wR = nextWR
                }
                start += len
            }
            len = len shl 1
        }

        if (inverse) {
            val invN = 1f / n
            for (i in 0 until n) {
                real[i] *= invN
                imag[i] *= invN
            }
        }
    }

    /**
     * Complex FFT supporting N = 2^k or N = 3 * 2^k (e.g. 6144 = 3 * 2048).
     */
    fun fft(real: FloatArray, imag: FloatArray, inverse: Boolean = false) {
        val n = real.size
        require(n == imag.size)
        if ((n and (n - 1)) == 0) {
            fftRadix2(real, imag, inverse)
            return
        }
        require(n % 3 == 0 && ((n / 3) and ((n / 3) - 1)) == 0) {
            "FFT size must be 2^k or 3*2^k, got $n"
        }

        val m = n / 3
        val r0 = FloatArray(m); val i0 = FloatArray(m)
        val r1 = FloatArray(m); val i1 = FloatArray(m)
        val r2 = FloatArray(m); val i2 = FloatArray(m)
        for (k in 0 until m) {
            r0[k] = real[3 * k]; i0[k] = imag[3 * k]
            r1[k] = real[3 * k + 1]; i1[k] = imag[3 * k + 1]
            r2[k] = real[3 * k + 2]; i2[k] = imag[3 * k + 2]
        }

        fftRadix2(r0, i0, inverse)
        fftRadix2(r1, i1, inverse)
        fftRadix2(r2, i2, inverse)

        val sign = if (inverse) 1.0 else -1.0
        val w3R = cos(sign * 2.0 * PI / 3.0)
        val w3I = sin(sign * 2.0 * PI / 3.0)
        val w3SqR = cos(sign * 4.0 * PI / 3.0)
        val w3SqI = sin(sign * 4.0 * PI / 3.0)

        for (k in 0 until m) {
            val ang1 = sign * 2.0 * PI * k / n
            val t1R = cos(ang1); val t1I = sin(ang1)
            val ang2 = sign * 4.0 * PI * k / n
            val t2R = cos(ang2); val t2I = sin(ang2)

            val x1R = t1R * r1[k] - t1I * i1[k]
            val x1I = t1R * i1[k] + t1I * r1[k]
            val x2R = t2R * r2[k] - t2I * i2[k]
            val x2I = t2R * i2[k] + t2I * r2[k]

            val x0R = r0[k].toDouble()
            val x0I = i0[k].toDouble()

            real[k] = (x0R + x1R + x2R).toFloat()
            imag[k] = (x0I + x1I + x2I).toFloat()

            real[k + m] = (x0R + (w3R * x1R - w3I * x1I) + (w3SqR * x2R - w3SqI * x2I)).toFloat()
            imag[k + m] = (x0I + (w3R * x1I + w3I * x1R) + (w3SqR * x2I + w3SqI * x2R)).toFloat()

            real[k + 2 * m] = (x0R + (w3SqR * x1R - w3SqI * x1I) + (w3R * x2R - w3I * x2I)).toFloat()
            imag[k + 2 * m] = (x0I + (w3SqR * x1I + w3SqI * x1R) + (w3R * x2I + w3I * x2R)).toFloat()
        }

        if (inverse) {
            // fftRadix2 already divided by m; divide remaining factor of 3
            val scale = 1f / 3f
            for (k in 0 until n) {
                real[k] *= scale
                imag[k] *= scale
            }
        }
    }

    fun magnitude(real: Float, imag: Float): Float = sqrt(real * real + imag * imag)
}
