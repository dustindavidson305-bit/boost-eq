package com.delukz.boosteq

import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * Guards against the classic crash: code calls findViewById for an ID that
 * isn't in the layout. Every ID MainActivity looks up must exist in
 * activity_main.xml.
 */
class LayoutIdsTest {

    @Test
    fun everyViewIdUsedInCodeExistsInLayout() {
        val layout = findLayoutFile()
        val text = layout.readText()
        val idsInLayout = Regex("""android:id="@\+id/([A-Za-z0-9_]+)"""")
            .findAll(text).map { it.groupValues[1] }.toSet()

        // Keep this list in sync with the findViewById calls in MainActivity.
        val idsUsedInCode = listOf(
            "switchEq", "txtNowPlaying", "btnOpenFiles", "btnOpenFolder",
            "listPlaylist", "btnPrev", "btnPlayPause", "btnNext",
            "seekProgress", "txtPosition", "txtDuration",
            "seekPreamp", "txtPreampValue", "txtClipWarning",
            "presetRow", "btnSavePreset", "bandsContainer",
            "switchSystem", "txtSystemStatus"
        )
        for (id in idsUsedInCode) {
            assertTrue("ID '$id' is used in MainActivity but missing from activity_main.xml", id in idsInLayout)
        }
    }

    private fun findLayoutFile(): File {
        val candidates = listOf(
            File("src/main/res/layout/activity_main.xml"),
            File("app/src/main/res/layout/activity_main.xml")
        )
        return candidates.firstOrNull { it.exists() }
            ?: fail("activity_main.xml not found from ${File(".").absolutePath}")
    }
}
