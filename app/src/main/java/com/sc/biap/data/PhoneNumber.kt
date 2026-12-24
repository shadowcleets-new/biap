package com.sc.biap.data

/**
 * A number offered by the phone, as the two sign-in boxes hold it. [dialCode] is what the box
 * shows now; a number from another country is split before its last ten digits.
 */
fun splitPhone(number: String, dialCode: String): Pair<String, String> {
    val digits = number.filter { it.isDigit() }
    if (!number.trimStart().startsWith("+")) return dialCode to digits
    val code = dialCode.filter { it.isDigit() }
    return if (code.isNotEmpty() && digits.startsWith(code)) {
        "+$code" to digits.removePrefix(code)
    } else {
        "+" + digits.dropLast(10) to digits.takeLast(10)
    }
}
