package com.alkamel.cardprinter

import com.alkamel.cardprinter.data.local.entity.CardTemplateEntity
import com.alkamel.cardprinter.data.printing.CardLayoutMetrics
import com.alkamel.cardprinter.ui.components.clampPanOffset
import com.alkamel.cardprinter.ui.designer.resolveTemplateIdForSave
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class CardDesignerTemplateAndZoomTest {

    @Test
    fun resolveTemplateIdForSave_sameTemplateSamePackage_updatesExistingRow() {
        val existing200 = CardTemplateEntity(
            id = 10L,
            name = "قالب 200 ريال",
            packageName = "180",
            backgroundImagePath = "/files/bg_200.png"
        )
        val edited = existing200.copy(usernameX = 0.42f, fontSizeSp = 14f)

        val targetId = resolveTemplateIdForSave(
            candidate = edited,
            existingTemplates = listOf(existing200),
            forceSaveAsNew = false
        )
        assertEquals(10L, targetId)
    }

    @Test
    fun resolveTemplateIdForSave_changingSpecificPackage_insertsNewRowWithoutOverwritingPrevious() {
        val existing200 = CardTemplateEntity(
            id = 10L,
            name = "قالب 200 ريال",
            packageName = "180",
            backgroundImagePath = "/files/bg_200.png"
        )
        val switchedTo500 = existing200.copy(
            name = "قالب 500 ريال",
            packageName = "500"
        )

        val targetId = resolveTemplateIdForSave(
            candidate = switchedTo500,
            existingTemplates = listOf(existing200),
            forceSaveAsNew = false
        )
        assertEquals(0L, targetId)
    }

    @Test
    fun resolveTemplateIdForSave_switchingFromAllToSpecificWithNewName_preservesDefaultTemplate() {
        val generalDefault = CardTemplateEntity(
            id = 1L,
            name = "قالب الكامل القياسي",
            packageName = "الكل",
            isDefault = true
        )
        val newPackageTemplate = generalDefault.copy(
            name = "قالب 200 ريال",
            packageName = "180"
        )

        val targetId = resolveTemplateIdForSave(
            candidate = newPackageTemplate,
            existingTemplates = listOf(generalDefault),
            forceSaveAsNew = false
        )
        assertEquals(0L, targetId)
    }

    @Test
    fun resolveTemplateIdForSave_renamedWithNewBackground_insertsNewRow() {
        val existing = CardTemplateEntity(
            id = 15L,
            name = "قالب أ",
            packageName = "الكل",
            backgroundImagePath = "/files/bg_a.png"
        )
        val renamedNewBg = existing.copy(
            name = "قالب ب",
            backgroundImagePath = "/files/bg_b.png"
        )

        val targetId = resolveTemplateIdForSave(
            candidate = renamedNewBg,
            existingTemplates = listOf(existing),
            forceSaveAsNew = false
        )
        assertEquals(0L, targetId)
    }

    @Test
    fun resolveTemplateIdForSave_forceSaveAsNew_alwaysInsertsNewRow() {
        val existing = CardTemplateEntity(
            id = 20L,
            name = "قالب 200 ريال",
            packageName = "180"
        )
        val targetId = resolveTemplateIdForSave(
            candidate = existing,
            existingTemplates = listOf(existing),
            forceSaveAsNew = true
        )
        assertEquals(0L, targetId)
    }

    @Test
    fun selectBestTemplateForPackage_keepsEachPackageIndependentlyMatched() {
        val tplGeneral = CardTemplateEntity(
            id = 1L,
            name = "قالب الكامل القياسي",
            packageName = "الكل",
            isDefault = true,
            updatedAt = 1000L
        )
        val tpl180 = CardTemplateEntity(
            id = 2L,
            name = "قالب 200 ريال",
            packageName = "180",
            backgroundImagePath = "/files/bg_200.png",
            updatedAt = 2000L
        )
        val tpl500 = CardTemplateEntity(
            id = 3L,
            name = "قالب 500 ريال",
            packageName = "500",
            backgroundImagePath = "/files/bg_500.png",
            updatedAt = 3000L
        )
        val all = listOf(tplGeneral, tpl180, tpl500)

        val picked180 = CardLayoutMetrics.selectBestTemplateForPackage(all, "180")
        val picked500 = CardLayoutMetrics.selectBestTemplateForPackage(all, "500")
        val pickedOther = CardLayoutMetrics.selectBestTemplateForPackage(all, "1000")

        assertNotNull(picked180)
        assertNotNull(picked500)
        assertNotNull(pickedOther)
        assertEquals(2L, picked180?.id)
        assertEquals(3L, picked500?.id)
        assertEquals(1L, pickedOther?.id)
    }

    @Test
    fun clampPanOffset_atBaseScale_alwaysReturnsZero() {
        val (x, y) = clampPanOffset(
            offsetX = 450f,
            offsetY = -320f,
            scale = 1f,
            viewportW = 1000f,
            viewportH = 1400f
        )
        assertEquals(0f, x, 0.0001f)
        assertEquals(0f, y, 0.0001f)
    }

    @Test
    fun clampPanOffset_whenZoomed_clampsStrictlyWithinBounds() {
        // viewport 1000x1400 at 3x zoom -> maxX = 1000, maxY = 1400
        val (x, y) = clampPanOffset(
            offsetX = 2500f,
            offsetY = -3000f,
            scale = 3f,
            viewportW = 1000f,
            viewportH = 1400f
        )
        assertEquals(1000f, x, 0.001f)
        assertEquals(-1400f, y, 0.001f)
    }

    @Test
    fun clampPanOffset_withNonFiniteValues_returnsSafeZero() {
        val (x1, y1) = clampPanOffset(Float.NaN, Float.POSITIVE_INFINITY, 2.5f, 800f, 1200f)
        val (x2, y2) = clampPanOffset(100f, 100f, Float.NaN, 800f, 1200f)
        assertEquals(0f, x1, 0.0001f)
        assertEquals(0f, y1, 0.0001f)
        assertEquals(0f, x2, 0.0001f)
        assertEquals(0f, y2, 0.0001f)
    }
}
