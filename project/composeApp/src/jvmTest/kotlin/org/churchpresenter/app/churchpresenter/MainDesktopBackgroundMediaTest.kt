package org.churchpresenter.app.churchpresenter

import org.churchpresenter.settings.ProjectionSettings
import org.churchpresenter.sharedui.models.Presenting
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The decisions the root composable makes about work that outlives the tab it belongs to: keeping a
 * decoder alive off the Media tab, following a section chosen elsewhere, and the guards that stop a
 * stale index or a missing folder reaching a view model.
 */
class MainDesktopBackgroundMediaTest {

    // ── Single master decoder at desktop root ───────────────────────────────

    @Test
    fun `loaded audio is hosted once at the root`() {
        assertTrue(shouldHostBackgroundAudio(isAudioFile = true, isLoaded = true))
    }

    @Test
    fun `unloaded audio hosts nothing`() {
        assertFalse(shouldHostBackgroundAudio(isAudioFile = true, isLoaded = false))
    }

    @Test
    fun `a video is not hosted by the audio player`() {
        assertFalse(shouldHostBackgroundAudio(isAudioFile = false, isLoaded = true))
    }

    @Test
    fun `no media at all hosts nothing`() {
        assertFalse(shouldHostBackgroundAudio(isAudioFile = null, isLoaded = null))
        assertFalse(shouldHostBackgroundVideo(isAudioFile = null, isLoaded = null))
    }

    @Test
    fun `a loaded video is hosted once at the root regardless of active tab`() {
        assertTrue(shouldHostBackgroundVideo(isAudioFile = false, isLoaded = true))
    }

    @Test
    fun `an unloaded video hosts nothing`() {
        assertFalse(shouldHostBackgroundVideo(isAudioFile = false, isLoaded = false))
    }

    @Test
    fun `the two decoders are never both wanted`() {
        // Mutually exclusive by construction — one file cannot be audio and not audio at once.
        listOf(true, false).forEach { audio ->
            assertFalse(
                shouldHostBackgroundAudio(audio, isLoaded = true) && shouldHostBackgroundVideo(audio, isLoaded = true),
                "both decoders wanted for audio=$audio",
            )
        }
    }

    @Test
    fun `single screen go live opens windowed projection when no display target exists`() {
        assertTrue(
            shouldAutoOpenWindowedProjection(
                projection = ProjectionSettings(windowedProjection = false, quickPlayDisplay = null),
                nonPrimaryScreens = 0,
                deckLinkDevices = 0,
            ),
        )
        assertFalse(
            shouldAutoOpenWindowedProjection(
                projection = ProjectionSettings(windowedProjection = true, quickPlayDisplay = null),
                nonPrimaryScreens = 0,
                deckLinkDevices = 0,
            ),
        )
        assertFalse(
            shouldAutoOpenWindowedProjection(
                projection = ProjectionSettings(windowedProjection = false, quickPlayDisplay = 0),
                nonPrimaryScreens = 0,
                deckLinkDevices = 0,
            ),
        )
        assertFalse(
            shouldAutoOpenWindowedProjection(
                projection = ProjectionSettings(windowedProjection = false, quickPlayDisplay = null),
                nonPrimaryScreens = 1,
                deckLinkDevices = 0,
            ),
        )
        assertFalse(
            shouldAutoOpenWindowedProjection(
                projection = ProjectionSettings(windowedProjection = false, quickPlayDisplay = null),
                nonPrimaryScreens = 0,
                deckLinkDevices = 1,
            ),
        )
    }

    @Test
    fun `any loaded media that starts playing is automatically projected`() {
        assertTrue(shouldAutoProjectPlayingMedia(isLoaded = true, isPlaying = true))
        assertFalse(shouldAutoProjectPlayingMedia(isLoaded = true, isPlaying = false))
        assertFalse(shouldAutoProjectPlayingMedia(isLoaded = false, isPlaying = true))
        assertFalse(shouldAutoProjectPlayingMedia(isLoaded = null, isPlaying = null))
    }

    @Test
    fun `opening an idle output window presents an already playing video`() {
        assertTrue(
            shouldPresentPlayingMediaOnOutputOpen(
                showPresenterWindow = true,
                anythingLive = false,
                isLoaded = true,
                isAudioFile = false,
                isPlaying = true,
            ),
        )
        assertFalse(
            shouldPresentPlayingMediaOnOutputOpen(
                showPresenterWindow = false,
                anythingLive = false,
                isLoaded = true,
                isAudioFile = false,
                isPlaying = true,
            ),
        )
        assertFalse(
            shouldPresentPlayingMediaOnOutputOpen(
                showPresenterWindow = true,
                anythingLive = true,
                isLoaded = true,
                isAudioFile = false,
                isPlaying = true,
            ),
        )
        assertFalse(
            shouldPresentPlayingMediaOnOutputOpen(
                showPresenterWindow = true,
                anythingLive = false,
                isLoaded = true,
                isAudioFile = true,
                isPlaying = true,
            ),
        )
        assertFalse(
            shouldPresentPlayingMediaOnOutputOpen(
                showPresenterWindow = true,
                anythingLive = false,
                isLoaded = true,
                isAudioFile = false,
                isPlaying = false,
            ),
        )
    }

    // ── Following a section chosen somewhere else ───────────────────────────────

    @Test
    fun `a different section arriving while songs are live is followed`() {
        assertTrue(shouldFollowRemoteSection(Presenting.LYRICS, selectedSectionIndex = 0, incomingSectionIndex = 2))
    }

    @Test
    fun `the section already selected is not followed again`() {
        // Otherwise every emission writes the selection back over itself.
        assertFalse(shouldFollowRemoteSection(Presenting.LYRICS, selectedSectionIndex = 2, incomingSectionIndex = 2))
    }

    @Test
    fun `a section is not followed when songs are not what is live`() {
        assertFalse(shouldFollowRemoteSection(Presenting.BIBLE, selectedSectionIndex = 0, incomingSectionIndex = 2))
        assertFalse(shouldFollowRemoteSection(Presenting.NONE, selectedSectionIndex = 0, incomingSectionIndex = 2))
    }

    // ── Guards ──────────────────────────────────────────────────────────────────

    @Test
    fun `either bible signal invalidates the cache`() {
        assertTrue(shouldInvalidateBibleCache(bibleUpdatedSignal = 1, secondaryBibleUpdatedSignal = 0))
        assertTrue(shouldInvalidateBibleCache(bibleUpdatedSignal = 0, secondaryBibleUpdatedSignal = 1))
        assertTrue(shouldInvalidateBibleCache(bibleUpdatedSignal = 3, secondaryBibleUpdatedSignal = 2))
    }

    @Test
    fun `no signal leaves the cached bible alone`() {
        assertFalse(shouldInvalidateBibleCache(bibleUpdatedSignal = 0, secondaryBibleUpdatedSignal = 0))
    }

    @Test
    fun `a slide index is only valid inside the deck`() {
        assertTrue(isValidSlideIndex(index = 0, slideCount = 3))
        assertTrue(isValidSlideIndex(index = 2, slideCount = 3))
        assertFalse(isValidSlideIndex(index = 3, slideCount = 3))
        assertFalse(isValidSlideIndex(index = -1, slideCount = 3))
    }

    @Test
    fun `no deck means no valid index`() {
        assertFalse(isValidSlideIndex(index = 0, slideCount = 0))
    }

    @Test
    fun `a picture folder is loadable only when it is a folder that exists`() {
        val dir = Files.createTempDirectory("cp-main-desktop-pictures").toFile()
        try {
            assertTrue(isLoadablePictureFolder(dir))

            val file = java.io.File(dir, "not-a-folder.png").apply { writeText("x") }
            assertFalse(isLoadablePictureFolder(file), "a file is not a folder to load")
            assertFalse(isLoadablePictureFolder(java.io.File(dir, "missing")), "a folder that is gone")
        } finally {
            dir.deleteRecursively()
        }
    }
}
