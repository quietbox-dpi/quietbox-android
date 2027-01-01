package org.quietbox.android.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {
    @Test
    fun comparesVersions() {
        val newer = listOf(
            "v0.4-testing" to "0.3.0-testing",
            "0.10" to "0.9",
            "v0.3" to "0.3.0-testing",
            "v0.3.1-testing" to "0.3.0",
            "1" to "0.9.9",
        )
        for ((a, b) in newer) {
            assertTrue("$a $b", UpdateChecker.isNewer(a, b))
            assertFalse("$b $a", UpdateChecker.isNewer(b, a))
        }
        val notNewer = listOf("v0.3-testing" to "0.3.0-testing", "v0.3" to "0.3.0", "" to "0.3.0", "new" to "0.3.0", "v0.x" to "0.3.0", "v9" to "?")
        for ((a, b) in notNewer) {
            assertFalse("$a $b", UpdateChecker.isNewer(a, b))
        }
    }
}
