package io.github.friendlywizard23.offzap.ui.about

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LicenseTextTest {
    @Test
    fun reflowJoinsLinesButKeepsParagraphsAndListItems() {
        assertEquals(
            "MIT License\n\nPermission is hereby granted, free of charge, to any person obtaining a copy",
            LicenseText.reflow("MIT License\r\n\r\nPermission is hereby granted, free of charge, to any\r\nperson obtaining a copy\r\n"),
        )
        assertEquals(
            "Terms:\na) first item continues\nb) second item\n(c) third\n1. Definitions.",
            LicenseText.reflow("Terms:\n  a) first item\n     continues\n  b) second item\n  (c) third\n1. Definitions.\n"),
        )
    }

    // Unit tests run in the module directory.
    @Test
    fun everyShippedLicenseIsPresentAndKeepsItsWords() {
        for (license in LicenseText.entries) {
            val file = File("src/main/assets", license.asset)
            assertTrue("${license.asset} is missing", file.isFile)
            val text = file.readText()
            assertEquals(license.asset, words(text), words(LicenseText.reflow(text)))
        }
    }

    @Test
    fun appShowsTheRepositoryLicense() {
        assertEquals(File("../LICENSE").readText(), File("src/main/assets/licenses/off-zap.txt").readText())
    }

    private fun words(text: String) = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
}
