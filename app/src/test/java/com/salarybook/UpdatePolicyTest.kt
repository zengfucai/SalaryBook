package com.salarybook

import com.salarybook.update.Sha256Verifier
import com.salarybook.update.UpdateManifest
import com.salarybook.update.UpdatePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UpdatePolicyTest {
    private fun manifest(
        versionCode: Int = 34,
        forceUpdate: Boolean = false,
        minSupportedVersionCode: Int = 0
    ) = UpdateManifest(
        versionCode = versionCode,
        versionName = "3.13",
        changelog = listOf("测试更新"),
        apkUrl = "https://example.com/app.apk",
        sha256 = "0".repeat(64),
        forceUpdate = forceUpdate,
        minSupportedVersionCode = minSupportedVersionCode
    )

    @Test
    fun newerVersionCodeIsAvailable_olderOrSameIsNot() {
        assertTrue(UpdatePolicy.isUpdateAvailable(33, manifest(34)))
        assertFalse(UpdatePolicy.isUpdateAvailable(34, manifest(34)))
        assertFalse(UpdatePolicy.isUpdateAvailable(35, manifest(34)))
    }

    @Test
    fun skippedVersionDoesNotPromptAgainOnStartup() {
        assertFalse(UpdatePolicy.shouldPromptOnStartup(33, manifest(34), 34))
        assertTrue(UpdatePolicy.shouldPromptOnStartup(33, manifest(35), 34))
    }

    @Test
    fun forceUpdateAlwaysPromptsEvenWhenSkipped() {
        val forced = manifest(versionCode = 34, forceUpdate = true)
        assertTrue(UpdatePolicy.shouldPromptOnStartup(33, forced, 34))

        val minSupported = manifest(versionCode = 34, minSupportedVersionCode = 34)
        assertTrue(minSupported.isForceFor(33))
        assertFalse(minSupported.isForceFor(34))
    }

    @Test
    fun sha256VerificationMatchesContentAndRejectsMismatch() {
        val file = File.createTempFile("salarybook_update_", ".apk")
        try {
            file.writeBytes("SalaryBook test apk".toByteArray())
            val actual = Sha256Verifier.digest(file)
            assertEquals(
                "a4f5acc7e3177641be225797b95695d3a80cb68b93eaa5257861b626afebc140",
                actual
            )
            assertTrue(UpdatePolicy.isValidSha256(actual))
            assertTrue(Sha256Verifier.verify(file, actual.uppercase()))
            assertFalse(Sha256Verifier.verify(file, "f".repeat(64)))
            assertFalse(Sha256Verifier.verify(file, "not-a-sha"))
        } finally {
            file.delete()
        }
    }
}