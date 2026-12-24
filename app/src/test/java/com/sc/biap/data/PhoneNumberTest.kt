package com.sc.biap.data

import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneNumberTest {
    @Test fun splitsAHintedNumber() {
        assertEquals("+91" to "9876543210", splitPhone("+919876543210", "+91"))
        assertEquals("+971" to "501234567", splitPhone("+971501234567", "+971"))
        assertEquals("+44" to "7700900123", splitPhone("+447700900123", "+91"))
        assertEquals("+91" to "9876543210", splitPhone("9876543210", "+91"))
    }
}
