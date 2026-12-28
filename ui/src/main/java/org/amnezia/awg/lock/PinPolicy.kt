package org.amnezia.awg.lock

/** Правила для собственного PIN приложения: 4–6 цифр, без очевидных комбинаций. */
object PinPolicy {
    const val MIN_LENGTH = 4
    const val MAX_LENGTH = 6

    enum class Problem { TOO_SHORT, TOO_LONG, NOT_DIGITS, TOO_SIMPLE }

    private val COMMON = setOf(
        "1234", "4321", "0000", "1111", "2222", "3333", "4444", "5555", "6666", "7777", "8888", "9999",
        "1212", "2121", "1122", "6969", "2580", "0852", "1010", "0101",
        "123456", "654321", "123123", "000000", "111111", "121212", "112233", "789456"
    )

    /** Возвращает причину отказа или null, если PIN подходит. */
    fun validate(pin: String): Problem? {
        if (pin.length < MIN_LENGTH) return Problem.TOO_SHORT
        if (pin.length > MAX_LENGTH) return Problem.TOO_LONG
        if (!pin.all { it.isDigit() }) return Problem.NOT_DIGITS
        if (isTooSimple(pin)) return Problem.TOO_SIMPLE
        return null
    }

    fun isTooSimple(pin: String): Boolean {
        if (pin in COMMON) return true
        if (pin.toSet().size == 1) return true
        if (isSequential(pin, 1) || isSequential(pin, -1)) return true
        // Год рождения (19xx / 20xx) тоже считается очевидным PIN.
        if (pin.length == 4) {
            val value = pin.toIntOrNull()
            if (value != null && value in 1900..2099) return true
        }
        // Повтор блока: 1212, 123123 и т.п.
        for (period in 1..pin.length / 2) {
            if (pin.length % period == 0 && pin == pin.substring(0, period).repeat(pin.length / period)) return true
        }
        return false
    }

    private fun isSequential(pin: String, step: Int): Boolean {
        for (index in 1 until pin.length) {
            if (pin[index] - pin[index - 1] != step) return false
        }
        return true
    }
}
