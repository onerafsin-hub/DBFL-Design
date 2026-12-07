package com.example

import com.example.core.crypto.ProjectCryptoManager
import com.example.core.i18n.EnglishStrings
import com.example.core.i18n.TurkishStrings
import com.example.core.model.AppSettings
import com.example.core.model.BuiltInBrushes
import com.example.core.model.DefaultPresets
import com.example.core.model.PressurePoint
import com.example.core.model.ToolType
import javax.crypto.AEADBadTagException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CoreStudioUnitTest {

    @Test
    fun cryptoRoundTrip_encryptsAndDecryptsSuccessfully() {
        val salt = ProjectCryptoManager.generateSalt()
        val key = ProjectCryptoManager.deriveKey("GucluParola!2026".toCharArray(), salt)
        val payload = "DBDFL-DESIGN-MANIFEST-TEST".toByteArray(Charsets.UTF_8)

        val encrypted = ProjectCryptoManager.encryptBytes(payload, key)
        val decrypted = ProjectCryptoManager.decryptBytes(encrypted, key)

        assertArrayEquals(payload, decrypted)
    }

    @Test
    fun cryptoWrongKey_throwsAeadBadTagException() {
        val salt = ProjectCryptoManager.generateSalt()
        val correctKey = ProjectCryptoManager.deriveKey("DogruSifre".toCharArray(), salt)
        val wrongKey = ProjectCryptoManager.deriveKey("YanlisSifre".toCharArray(), salt)
        val encrypted = ProjectCryptoManager.encryptBytes("secret-layer".toByteArray(), correctKey)

        try {
            ProjectCryptoManager.decryptBytes(encrypted, wrongKey)
            fail("Expected AEADBadTagException when decrypting with wrong key")
        } catch (_: AEADBadTagException) {
            // Expected authentication tag failure
        }
    }

    @Test
    fun pressureCurve_evaluatesAndClampsProperly() {
        val linear = AppSettings(
            pressureCurve = listOf(PressurePoint(0f, 0f), PressurePoint(1f, 1f)),
            pressureGain = 1.0f
        )
        assertEquals(0f, linear.evaluatePressure(-0.5f), 0.001f)
        assertEquals(0.5f, linear.evaluatePressure(0.5f), 0.001f)
        assertEquals(1f, linear.evaluatePressure(1.5f), 0.001f)
    }

    @Test
    fun builtInBrushesAndPresets_arePopulated() {
        assertEquals(11, BuiltInBrushes.defaults.size)
        assertTrue(DefaultPresets.all.any { it.widthPx == 2304 && it.heightPx == 1440 })
        assertTrue(ToolType.entries.size >= 14)
    }

    @Test
    fun localization_containsMatchingAppNames() {
        assertEquals("DBDFL Design", TurkishStrings.appName)
        assertEquals("DBDFL Design", EnglishStrings.appName)
    }
}
