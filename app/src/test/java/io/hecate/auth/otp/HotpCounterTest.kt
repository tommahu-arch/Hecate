package io.hecate.auth.otp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HotpCounterTest {

    private fun next(vararg fields: Pair<String, String>) =
        OtpEntryFields.nextCounterField { name -> fields.toMap()[name]?.toCharArray() }

    @Test
    fun theCounterOfAUriGoesUpAndTheRestStays() {
        assertEquals(
            "otp" to "otpauth://hotp/a%3Ab?secret=JBSWY3DPEHPK3PXP&counter=42&digits=6",
            next("otp" to "otpauth://hotp/a%3Ab?secret=JBSWY3DPEHPK3PXP&counter=41&digits=6")
        )
        assertEquals(
            "otp" to "otpauth://hotp/a?secret=JBSWY3DPEHPK3PXP&counter=2",
            next("otp" to "otpauth://hotp/a?secret=JBSWY3DPEHPK3PXP")
        )
    }

    @Test
    fun theKeePassFieldsKeepTheirForm() {
        assertEquals("HmacOtp-Counter" to "8",
            next("HmacOtp-Secret-Base32" to "JBSWY3DPEHPK3PXP", "HmacOtp-Counter" to "7"))
    }

    @Test
    fun timeBasedCodesHaveNoCounter() {
        assertNull(next("otp" to "otpauth://totp/a?secret=JBSWY3DPEHPK3PXP"))
        assertNull(next())
    }
}
