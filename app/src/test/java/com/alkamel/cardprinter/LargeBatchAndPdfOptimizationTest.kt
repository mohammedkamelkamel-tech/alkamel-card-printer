package com.alkamel.cardprinter

import com.alkamel.cardprinter.data.printing.CardBitmapRenderer
import com.alkamel.cardprinter.data.util.CardGenerationConfig
import com.alkamel.cardprinter.data.util.CardGeneratorEngine
import com.alkamel.cardprinter.data.util.GenerationCharset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LargeBatchAndPdfOptimizationTest {

    @Test
    fun testGenerate3600UniqueCardsWithoutCollidingExistingUsernames() {
        val existing = setOf("1000000001", "1000000002", "1000000003")
        val config = CardGenerationConfig(
            accountName = "admin",
            charset = GenerationCharset.NUMBERS_ONLY,
            usernameOnly = true,
            packageName = "100-Plus",
            price = 100.0,
            count = 3600,
            usernameLength = 10
        )

        val generated = CardGeneratorEngine.generateCards(config, existing)

        assertEquals(3600, generated.size)
        val uniqueUsernames = generated.map { it.username }.toSet()
        assertEquals("All 3,600 generated usernames must be unique", 3600, uniqueUsernames.size)
        assertTrue("Generated usernames must not collide with existing ones", existing.none { it in uniqueUsernames })
    }

    @Test
    fun testGenerateCardsClampsRequestsAboveMaxBatchSize() {
        val config = CardGenerationConfig(
            accountName = "admin",
            charset = GenerationCharset.ALPHANUMERIC,
            usernameOnly = false,
            packageName = "200-Plus",
            price = 200.0,
            count = 5000,
            usernameLength = 8,
            passwordLength = 4
        )

        val generated = CardGeneratorEngine.generateCards(config, emptySet())

        assertEquals(CardGeneratorEngine.MAX_BATCH_SIZE, generated.size)
        assertTrue("All generated cards should have 4-char passwords when usernameOnly=false", generated.all { it.password.length == 4 })
    }

    @Test
    fun testCalculateInSampleSizeDownsamplesLargeBackgroundsSafely() {
        // 4K / camera photo (4000x2000) -> power-of-two sample size 4 (1000x500, 16x RAM reduction)
        assertEquals(4, CardBitmapRenderer.calculateInSampleSize(4000, 2000, 960, 960))
        // Full HD (1920x1080) -> sample size 2 (960x540)
        assertEquals(2, CardBitmapRenderer.calculateInSampleSize(1920, 1080, 960, 960))
        // Already compact image (800x400) -> sample size 1 (no unnecessary downsampling)
        assertEquals(1, CardBitmapRenderer.calculateInSampleSize(800, 400, 960, 960))
        // Invalid dimensions -> safe fallback 1
        assertEquals(1, CardBitmapRenderer.calculateInSampleSize(0, 0, 960, 960))
    }
}
