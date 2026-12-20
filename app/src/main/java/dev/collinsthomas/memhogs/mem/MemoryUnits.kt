package dev.collinsthomas.memhogs.mem

@JvmInline
value class Kibibytes(val value: Long) : Comparable<Kibibytes> {
    operator fun plus(other: Kibibytes): Kibibytes = Kibibytes(value + other.value)

    operator fun minus(other: Kibibytes): Kibibytes = Kibibytes(value - other.value)

    override fun compareTo(other: Kibibytes): Int = value.compareTo(other.value)

    fun fractionOf(total: Kibibytes): Double =
        if (total.value > 0L) value.toDouble() / total.value.toDouble() else 0.0

    companion object {
        val ZERO = Kibibytes(0L)
    }
}

@JvmInline
value class Bytes(val value: Long) : Comparable<Bytes> {
    operator fun minus(other: Bytes): Bytes = Bytes(value - other.value)

    fun toKibibytes(): Kibibytes = Kibibytes(value / BYTES_PER_KIB)

    fun fractionOf(total: Bytes): Float =
        if (total.value > 0L) (value.toDouble() / total.value.toDouble()).toFloat() else 0f

    override fun compareTo(other: Bytes): Int = value.compareTo(other.value)

    companion object {
        private const val BYTES_PER_KIB = 1024L
        val ZERO = Bytes(0L)
    }
}
