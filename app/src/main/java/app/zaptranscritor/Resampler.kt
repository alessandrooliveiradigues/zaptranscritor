package app.zaptranscritor

/** Reamostragem linear em streaming (mono) para 16 kHz. */
class Resampler(srcRate: Int, dstRate: Int = 16000) {
    private val step = srcRate.toDouble() / dstRate
    private var pos = 1.0       // índice 0 = amostra anterior (prev); 1 = primeira amostra do bloco
    private var prev = 0f

    fun process(input: ShortArray, emit: (Short) -> Unit) {
        val len = input.size
        if (len == 0) return
        fun get(k: Int): Float = if (k == 0) prev else input[k - 1].toFloat()
        while (pos.toInt() + 1 <= len) {
            val i = pos.toInt()
            val f = (pos - i).toFloat()
            val v = get(i) * (1f - f) + get(i + 1) * f
            emit(v.toInt().coerceIn(-32768, 32767).toShort())
            pos += step
        }
        pos -= len
        prev = input[len - 1].toFloat()
    }
}
