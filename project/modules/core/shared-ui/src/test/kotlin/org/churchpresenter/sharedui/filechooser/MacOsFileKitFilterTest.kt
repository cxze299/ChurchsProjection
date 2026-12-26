package org.churchpresenter.sharedui.filechooser

import io.github.vinceglb.filekit.dialogs.FileKitType
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import javax.swing.filechooser.FileNameExtensionFilter
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Verifies that [FileKitFileChooser] omits native extension filtering on macOS so FileKit 0.17.0
 * does not invoke its broken `NSArray arrayWithObjects:` / `setAllowedFileTypes:` path and grey
 * out valid media or presentation files on Apple Silicon, while keeping Windows filters intact.
 */
class MacOsFileKitFilterTest {

    private lateinit var dir: File

    @BeforeTest
    fun setUp() {
        dir = Files.createTempDirectory("cp-macos-filekit-test").toFile()
    }

    @AfterTest
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun mediaFilter() = FileNameExtensionFilter(
        "Media Files",
        "mp4",
        "mov",
        "avi",
        "mkv",
        "mp3",
        "wav",
    )

    @Test
    fun `macOS and Darwin OS names are detected regardless of case`() {
        assertTrue(isMacOs("Mac OS X"))
        assertTrue(isMacOs("macOS"))
        assertTrue(isMacOs("Darwin"))
        assertFalse(isMacOs("Windows 11"))
        assertFalse(isMacOs("Linux"))
        assertFalse(isMacOs(""))
    }

    @Test
    fun `macOS open picker omits extension filters so valid media files are not greyed out`() {
        val type = listOf(mediaFilter()).toFileKitType("Mac OS X")

        assertNull((type as FileKitType.File).extensions)
    }

    @Test
    fun `Windows open picker keeps the combined extension filter`() {
        val type = listOf(mediaFilter()).toFileKitType("Windows 11")

        assertEquals(setOf("mp4", "mov", "avi", "mkv", "mp3", "wav"), (type as FileKitType.File).extensions)
    }

    @Test
    fun `macOS openWith passes unrestricted FileKitType to native picker`() = runBlocking {
        var seenType: FileKitType? = null

        val picked = FileKitFileChooser.openWith(
            path = dir.toPath(),
            filters = listOf(mediaFilter()),
            selectDirectory = false,
            multiple = false,
            osName = "Mac OS X",
        ) { _, type, _ ->
            seenType = type
            listOf(File(dir, "warmup.mp4"))
        }

        assertNull((seenType as FileKitType.File).extensions)
        assertEquals(listOf(File(dir, "warmup.mp4").toPath()), picked)
    }

    @Test
    fun `Windows openWith keeps extension filters for native picker`() = runBlocking {
        var seenType: FileKitType? = null

        FileKitFileChooser.openWith(
            path = dir.toPath(),
            filters = listOf(mediaFilter()),
            selectDirectory = false,
            multiple = false,
            osName = "Windows 11",
        ) { _, type, _ ->
            seenType = type
            null
        }

        assertEquals(setOf("mp4", "mov", "avi", "mkv", "mp3", "wav"), (seenType as FileKitType.File).extensions)
    }

    @Test
    fun `macOS saveWith omits allowedExtensions while preserving base name and default extension`() = runBlocking {
        var seenName: String? = null
        var seenExtension: String? = null
        var seenAllowed: Set<String>? = emptySet()

        FileKitFileChooser.saveWith(
            location = dir.toPath(),
            suggestedName = "schedule.cps",
            filters = listOf(FileNameExtensionFilter("Schedule", "cps"), FileNameExtensionFilter("PDF", "pdf")),
            osName = "Mac OS X",
        ) { baseName, extension, allowed, _ ->
            seenName = baseName
            seenExtension = extension
            seenAllowed = allowed
            null
        }

        assertEquals("schedule", seenName)
        assertEquals("cps", seenExtension)
        assertNull(seenAllowed)
    }

    @Test
    fun `Windows saveWith keeps allowedExtensions intact`() = runBlocking {
        var seenAllowed: Set<String>? = null

        FileKitFileChooser.saveWith(
            location = dir.toPath(),
            suggestedName = "schedule.cps",
            filters = listOf(FileNameExtensionFilter("Schedule", "cps"), FileNameExtensionFilter("PDF", "pdf")),
            osName = "Windows 11",
        ) { _, _, allowed, _ ->
            seenAllowed = allowed
            null
        }

        assertEquals(setOf("cps", "pdf"), seenAllowed)
    }
}
