package io.hecate.auth.password

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.hecate.auth.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PasswordGeneratorTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun generate(
        length: Int = 24,
        upper: Boolean = true,
        lower: Boolean = true,
        digits: Boolean = true,
        consider: String = "",
        ignore: String = "",
        startWithLetter: Boolean = false
    ) = String(PasswordGenerator(context.resources).generatePassword(
        length, upper, lower, digits, false, false, false, false, false, false,
        consider, ignore, true, false, startWithLetter
    ))

    @Test
    fun theLinuxProfileKeepsItsRules() {
        repeat(500) {
            val password = generate(consider = "_-.+=", startWithLetter = true)
            assertTrue(password, password.matches(Regex("[A-Za-z][A-Za-z0-9_.+=-]{23}")))
            assertTrue(password.any { it.isUpperCase() } && password.any { it.isLowerCase() })
            assertTrue(password.any { it.isDigit() } && password.any { it in "_-.+=" })
        }
    }

    @Test
    fun everyBuiltInProfileGivesWhatItPromises() {
        val expected = mapOf(
            "Linux" to Regex("[A-Za-z][A-Za-z0-9_.+=-]{23}"),
            "Windows" to Regex("[A-Za-z][A-Za-z0-9_.+#-]{19}"),
            "Keyboard agnostic" to Regex("[b-pr-vxyB-PR-VXY]{24}")
        )
        val profiles = PasswordProfiles(context).builtIn()
        assertEquals(expected.keys, profiles.map { it.name }.toSet())
        profiles.forEach { profile ->
            fun has(option: Int) = context.getString(option) in profile.options
            repeat(200) {
                val password = String(PasswordGenerator(context.resources).generatePassword(
                    profile.length,
                    has(R.string.value_password_uppercase),
                    has(R.string.value_password_lowercase),
                    has(R.string.value_password_digits),
                    false, false, false, false, false, false,
                    profile.considerChars,
                    profile.ignoreChars,
                    has(R.string.value_password_atLeastOne),
                    has(R.string.value_password_excludeAmbiguous),
                    has(R.string.value_password_startWithLetter)
                ))
                assertTrue(password, password.matches(expected.getValue(profile.name)))
            }
        }
    }

    @Test
    fun aBuiltInProfileCanBeChangedAndRestored() {
        val profiles = PasswordProfiles(context)
        val linux = profiles.builtIn().first { it.name == "Linux" }
        profiles.save(linux.copy(name = "linux", length = 32))
        assertEquals(32, profiles.builtIn().first { it.name == "Linux" }.length)
        assertEquals(listOf("Linux"), profiles.changed())
        assertEquals(emptyList<PasswordProfile>(), profiles.added())
        profiles.delete("Linux")
        assertEquals(linux, profiles.builtIn().first { it.name == "Linux" })
    }

    @Test
    fun rulesKeptByAnEntryAreReadWithinBounds() {
        val rules = PasswordProfiles(context).builtIn().first()
        assertEquals(rules, PasswordProfile.fromJson(rules.toJson()))
        assertEquals(128, PasswordProfile.fromJson(rules.copy(length = 1_000_000).toJson())?.length)
        assertEquals(null, PasswordProfile.fromJson("not rules"))
        assertEquals(null, PasswordProfile.fromJson("{}"))
    }

    @Test
    fun aGroupWhollyIgnoredIsLeftOut() {
        repeat(100) {
            val password = generate(ignore = "0123456789")
            assertEquals(24, password.length)
            assertTrue(password, password.none { it.isDigit() })
        }
    }

    @Test
    fun rulesNothingCanMeetAreRefused() {
        assertThrows(IllegalArgumentException::class.java) {
            generate(upper = false, lower = false, startWithLetter = true)
        }
        assertThrows(IllegalArgumentException::class.java) {
            generate(upper = false, lower = false, ignore = "0123456789")
        }
    }
}
