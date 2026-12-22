package org.openfactor.app

/**
 * The number under the bars of a pack. The same product prints as UPC-A (12 digits), EAN-13 with a zero
 * in front, or a 14-digit case number with more zeros, so numbers are compared by [key].
 */
object Barcode {
    /** The digits of a typed or scanned number, or null when the text is something else, such as a food name. */
    fun digits(text: String): String? = text.filterNot { it.isWhitespace() || it == '-' }.takeIf { it.length in 8..14 && it.all { char -> char in '0'..'9' } }

    fun key(digits: String): String = digits.trimStart('0')

    /** The last digit is worked out from the others, so one wrong digit is always noticed. */
    fun isValid(digits: String): Boolean {
        if (digits.length !in 8..14 || key(digits).isEmpty()) return false
        return digits.reversed().mapIndexed { index, char -> (char - '0') * if (index % 2 == 0) 1 else 3 }.sum() % 10 == 0
    }

    /** Numbers starting with 2 are printed by the shop: weighed vegetables get a new one for every weight. */
    fun isShopOwn(digits: String): Boolean = key(digits).let { it.length == 13 && it[0] == '2' }

    /** As printed under the bars of a retail pack: 8 901058 000290. */
    fun spaced(digits: String): String = when (digits.length) {
        13 -> "${digits[0]} ${digits.substring(1, 7)} ${digits.substring(7)}"
        8 -> "${digits.take(4)} ${digits.drop(4)}"
        else -> digits
    }
}
