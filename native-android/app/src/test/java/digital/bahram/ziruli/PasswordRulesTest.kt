package digital.bahram.ziruli

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordRulesTest {
    @Test
    fun acceptsEightOrMoreCharactersWithLettersAndDigits() {
        assertTrue(isGConnectPasswordStrong("bahram123"))
        assertTrue(isGConnectPasswordStrong("LongerPass2027"))
    }

    @Test
    fun rejectsShortPasswords() {
        assertFalse(isGConnectPasswordStrong("a123456"))
    }

    @Test
    fun rejectsPasswordsWithoutLettersOrDigits() {
        assertFalse(isGConnectPasswordStrong("12345678"))
        assertFalse(isGConnectPasswordStrong("abcdefgh"))
        assertFalse(isGConnectPasswordStrong("!!!!!!!!"))
    }

    @Test
    fun acceptsUnicodeLettersAndDigits() {
        assertTrue(isGConnectPasswordStrong("بهرام۱۲۳۴۵۶"))
    }
}
