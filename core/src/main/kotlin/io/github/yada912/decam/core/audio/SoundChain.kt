package io.github.yada912.decam.core.audio

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Everything the user can set about sound. Zero means off for the cuts. */
@Serializable
data class SoundConfig(
    /** An input's key, or "auto" to let the phone choose. */
    val input: String = "auto",
    /** How much the phone may process the microphone before the app gets it: camera, voice or raw. */
    val source: String = "camera",
    val gainDb: Float = 0f,
    val lowCutHz: Int = 0,
    val highCutHz: Int = 0,
    /** Takes out mains hum at [BehaviorConfig.mainsHz][io.github.yada912.decam.core.config.BehaviorConfig] and its next three multiples. */
    val removeHum: Boolean = false,
    /** Gain in dB for each of [SoundChain.BANDS]. */
    val bands: List<Float> = List(SoundChain.BANDS.size) { 0f },
    val limiter: Boolean = true,
    /** For sound on its own: wav24, wav16 or m4a. */
    val format: String = "wav24",
)

/** One second-order filter for several channels, from the Audio EQ Cookbook by Robert Bristow-Johnson. */
class Biquad private constructor(private val c: DoubleArray, channels: Int) {
    private val z = DoubleArray(channels * 2)

    fun step(channel: Int, x: Double): Double {
        val y = c[0] * x + z[channel * 2]
        z[channel * 2] = c[1] * x - c[3] * y + z[channel * 2 + 1]
        z[channel * 2 + 1] = c[2] * x - c[4] * y
        return y
    }

    companion object {
        private fun of(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double, channels: Int) =
            Biquad(doubleArrayOf(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0), channels)

        fun lowCut(rate: Int, hz: Double, q: Double, channels: Int): Biquad {
            val w = 2 * PI * hz / rate
            val a = sin(w) / (2 * q)
            return of((1 + cos(w)) / 2, -(1 + cos(w)), (1 + cos(w)) / 2, 1 + a, -2 * cos(w), 1 - a, channels)
        }

        fun highCut(rate: Int, hz: Double, q: Double, channels: Int): Biquad {
            val w = 2 * PI * hz / rate
            val a = sin(w) / (2 * q)
            return of((1 - cos(w)) / 2, 1 - cos(w), (1 - cos(w)) / 2, 1 + a, -2 * cos(w), 1 - a, channels)
        }

        fun notch(rate: Int, hz: Double, q: Double, channels: Int): Biquad {
            val w = 2 * PI * hz / rate
            val a = sin(w) / (2 * q)
            return of(1.0, -2 * cos(w), 1.0, 1 + a, -2 * cos(w), 1 - a, channels)
        }

        fun peak(rate: Int, hz: Double, q: Double, db: Double, channels: Int): Biquad {
            val w = 2 * PI * hz / rate
            val g = 10.0.pow(db / 40)
            val a = sin(w) / (2 * q)
            return of(1 + a * g, -2 * cos(w), 1 - a * g, 1 + a / g, -2 * cos(w), 1 - a / g, channels)
        }
    }
}

/**
 * Holds peaks under [ceiling] without distorting them. It hears [LOOKAHEAD] samples ahead and eases
 * the level down before the peak arrives. All channels turn down together, so the stereo image stays.
 */
class Limiter(rate: Int, private val channels: Int, private val ceiling: Double) {
    private val delay = FloatArray(LOOKAHEAD * channels)
    private val allowed = DoubleArray(LOOKAHEAD) { 1.0 }
    private val eased = DoubleArray(LOOKAHEAD) { 1.0 }
    private var sum = LOOKAHEAD.toDouble()
    private var level = 1.0
    private var at = 0
    private val release = 1 - Math.exp(-1.0 / (0.15 * rate))

    /** Turning it off keeps the delay, so that sound and picture stay together either way. */
    fun process(x: FloatArray, count: Int, on: Boolean) {
        for (frame in 0 until count / channels) {
            var peak = 0.0
            for (c in 0 until channels) peak = maxOf(peak, abs(x[frame * channels + c].toDouble()))
            allowed[at] = if (on && peak > ceiling) ceiling / peak else 1.0
            var lowest = 1.0
            for (a in allowed) if (a < lowest) lowest = a
            level = minOf(lowest, level + (1 - level) * release)
            sum += level - eased[at]
            eased[at] = level
            val gain = minOf(1.0, sum / LOOKAHEAD)
            // Write the newest sample, then read the oldest: a delay of LOOKAHEAD - 1.
            for (c in 0 until channels) delay[at * channels + c] = x[frame * channels + c]
            at = (at + 1) % LOOKAHEAD
            for (c in 0 until channels) x[frame * channels + c] = (delay[at * channels + c] * gain).toFloat()
        }
        // Adding and subtracting for hours would let rounding pile up.
        sum = eased.sum()
    }

    companion object {
        /** 3 ms at 48 kHz. */
        const val LOOKAHEAD = 144
    }
}

/** Shapes the sound in the order a mixing desk does: cuts, hum, equaliser, gain, limiter. */
class SoundChain(private val rate: Int, private val channels: Int) {
    private var filters = emptyList<Biquad>()
    private var built: Pair<SoundConfig, Int>? = null
    private var gain = 1.0
    private val limiter = Limiter(rate, channels, 10.0.pow(-1.0 / 20))

    val delayFrames get() = Limiter.LOOKAHEAD - 1

    /** Works in place. Samples are -1..1, and louder ones are allowed on the way in. */
    fun process(x: FloatArray, count: Int, config: SoundConfig, mainsHz: Int) {
        if (built != config to mainsHz) build(config, mainsHz)
        val target = 10.0.pow(config.gainDb / 20.0)
        val step = (target - gain) / (count / channels).coerceAtLeast(1)
        for (i in 0 until count) {
            val c = i % channels
            var v = x[i].toDouble()
            for (f in filters) v = f.step(c, v)
            if (c == 0) gain += step // Glides, because a jump would click.
            x[i] = (v * gain).toFloat()
        }
        gain = target
        limiter.process(x, count, config.limiter)
    }

    private fun build(s: SoundConfig, mainsHz: Int) {
        built = s to mainsHz
        filters = buildList {
            // Two filters in a row with these widths make one smooth cut of 24 dB per octave.
            if (s.lowCutHz > 0) for (q in BUTTERWORTH) add(Biquad.lowCut(rate, s.lowCutHz.toDouble(), q, channels))
            if (s.highCutHz in 1 until rate / 2) for (q in BUTTERWORTH) add(Biquad.highCut(rate, s.highCutHz.toDouble(), q, channels))
            if (s.removeHum) for (n in 1..4) add(Biquad.notch(rate, mainsHz.toDouble() * n, 12.0, channels))
            BANDS.forEachIndexed { i, hz ->
                val db = s.bands.getOrElse(i) { 0f }
                if (db != 0f) add(Biquad.peak(rate, hz.toDouble(), 1.1, db.toDouble(), channels))
            }
        }
    }

    companion object {
        val BANDS = listOf(60, 150, 400, 1000, 2400, 6000, 12000)
        private val BUTTERWORTH = listOf(0.5412, 1.3066)

        /** Starting points. They set the shape of the sound and leave input, level and format alone. */
        val PRESETS: List<Pair<String, SoundConfig>> = listOf(
            "Flat" to SoundConfig(),
            "Voice" to SoundConfig(lowCutHz = 100, bands = listOf(0f, -2f, -2f, 0f, 3f, 2f, 0f)),
            "Music" to SoundConfig(lowCutHz = 30, bands = listOf(2f, 0f, -1f, 0f, 0f, 1f, 2f)),
            "Windy" to SoundConfig(lowCutHz = 180, bands = listOf(-6f, -3f, 0f, 0f, 1f, 0f, 0f)),
            "Nature" to SoundConfig(lowCutHz = 250, bands = listOf(-6f, -4f, 0f, 1f, 3f, 4f, 3f)),
        )

        fun shape(from: SoundConfig, onto: SoundConfig) =
            onto.copy(lowCutHz = from.lowCutHz, highCutHz = from.highCutHz, bands = from.bands)

        fun sameShape(a: SoundConfig, b: SoundConfig) = shape(a, b) == b
    }
}

/** [bands] are dB for a full-scale sine at 0, from 20 Hz to 20 kHz in equal musical steps. [peakHz] is null in silence. */
class SpectrumFrame(val bands: FloatArray, val peakHz: Float?)

/** Splits sound into frequencies about 23 times a second. */
class Spectrum(private val rate: Int) {
    private val ring = FloatArray(SIZE)
    private var at = 0
    private var fresh = 0
    private val re = DoubleArray(SIZE)
    private val im = DoubleArray(SIZE)
    private val window = DoubleArray(SIZE) { 0.5 - 0.5 * cos(2 * PI * it / SIZE) }

    /** Returns a new picture when enough sound has come in, otherwise null. */
    fun add(x: FloatArray, count: Int, channels: Int): SpectrumFrame? {
        for (f in 0 until count / channels) {
            var v = 0f
            for (c in 0 until channels) v += x[f * channels + c]
            ring[at] = v / channels
            at = (at + 1) % SIZE
        }
        fresh += count / channels
        if (fresh < SIZE / 2) return null
        fresh = 0
        for (i in 0 until SIZE) {
            re[i] = ring[(at + i) % SIZE] * window[i]
            im[i] = 0.0
        }
        transform()
        // A sine of height 1 comes out as SIZE / 4 through this window.
        val power = DoubleArray(SIZE / 2) { (re[it] * re[it] + im[it] * im[it]) / (SIZE / 4.0 * (SIZE / 4.0)) }
        val hz = rate.toDouble() / SIZE
        val bands = FloatArray(BAND_COUNT) { b ->
            val from = frequency(b.toDouble()) / hz
            val to = frequency(b + 1.0) / hz
            var best = 0.0
            for (i in from.toInt()..minOf(to.toInt(), power.lastIndex)) best = maxOf(best, power[i])
            db(best)
        }
        var top = 1
        for (i in 2 until power.lastIndex) if (power[i] > power[top]) top = i
        val peak = if (db(power[top]) < -65) null else {
            // The true peak lies between the bins. A parabola through three of them finds it.
            val a = db(power[top - 1])
            val b = db(power[top])
            val c = db(power[top + 1])
            val bend = a - 2 * b + c
            ((top + if (bend == 0f) 0f else (a - c) / (2 * bend)) * hz).toFloat()
        }
        return SpectrumFrame(bands, peak)
    }

    private fun db(power: Double) = (10 * kotlin.math.log10(power + 1e-12)).toFloat().coerceAtLeast(FLOOR_DB)

    private fun transform() {
        var j = 0
        for (i in 1 until SIZE) {
            var bit = SIZE shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                re[i] = re[j].also { re[j] = re[i] }
                im[i] = im[j].also { im[j] = im[i] }
            }
        }
        var length = 2
        while (length <= SIZE) {
            val half = length / 2
            for (k in 0 until half) {
                val wr = cos(-2 * PI * k / length)
                val wi = sin(-2 * PI * k / length)
                var i = k
                while (i < SIZE) {
                    val r = re[i + half] * wr - im[i + half] * wi
                    val m = re[i + half] * wi + im[i + half] * wr
                    re[i + half] = re[i] - r
                    im[i + half] = im[i] - m
                    re[i] += r
                    im[i] += m
                    i += length
                }
            }
            length *= 2
        }
    }

    companion object {
        const val SIZE = 4096
        const val BAND_COUNT = 60
        const val FLOOR_DB = -100f

        fun frequency(band: Double) = 20 * 1000.0.pow(band / BAND_COUNT)

        /** Where a frequency sits on the display, 0..1. */
        fun position(hz: Double) = (kotlin.math.log10(hz / 20) / 3).coerceIn(0.0, 1.0).toFloat()
    }
}

object Pcm {
    fun to16(x: FloatArray, count: Int, out: ShortArray) {
        for (i in 0 until count) out[i] = Math.round(x[i] * 32768.0).coerceIn(-32768, 32767).toInt().toShort()
    }

    /** Little-endian, as WAV wants it. [bits] is 16 or 24. */
    fun pack(x: FloatArray, count: Int, bits: Int): ByteArray {
        val size = bits / 8
        val full = 1L shl (bits - 1)
        val out = ByteArray(count * size)
        for (i in 0 until count) {
            val v = Math.round(x[i].toDouble() * full).coerceIn(-full, full - 1)
            for (b in 0 until size) out[i * size + b] = (v shr (8 * b)).toByte()
        }
        return out
    }

    /** A WAV header for [dataBytes] of sound. The format cannot count past 4 GB. */
    fun wavHeader(rate: Int, channels: Int, bits: Int, dataBytes: Long): ByteArray {
        val b = java.nio.ByteBuffer.allocate(WAV_HEADER).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val frame = channels * bits / 8
        b.put("RIFF".toByteArray()).putInt((dataBytes + WAV_HEADER - 8).toInt()).put("WAVEfmt ".toByteArray()).putInt(16)
        b.putShort(1).putShort(channels.toShort()).putInt(rate).putInt(rate * frame).putShort(frame.toShort()).putShort(bits.toShort())
        b.put("data".toByteArray()).putInt(dataBytes.toInt())
        return b.array()
    }

    const val WAV_HEADER = 44
    const val WAV_MAX_DATA = 4_294_900_000L
}
