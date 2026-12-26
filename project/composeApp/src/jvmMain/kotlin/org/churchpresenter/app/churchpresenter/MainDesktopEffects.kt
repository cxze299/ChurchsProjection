package org.churchpresenter.app.churchpresenter

import org.churchpresenter.sharedui.models.Tabs
import androidx.compose.runtime.withFrameNanos
import org.churchpresenter.bibletab.goLiveWithReference
import org.churchpresenter.songs.ScheduleSongAction
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.churchpresenter.canvas.DeckLinkManager
import org.churchpresenter.media.composables.SoftwareVideoPlayer
import org.churchpresenter.media.composables.VideoPlayer
import org.churchpresenter.media.composables.isVlcAvailable
import org.churchpresenter.sharedui.models.Presenting
import org.churchpresenter.diagnostics.CrashReporter
import java.awt.GraphicsEnvironment

/**
 * The effects that come first on the main screen: the tab clamp, the STT address it remembers, and
 * the hidden players that keep media running while the Media tab is not showing.
 */
@Composable
internal fun MainDesktopScope.LeadingEffects() {
    // Persist the clamped value back into state after composition.
    LaunchedEffect(effectiveTabIndex) {
        if (state.selectedTabIndex != effectiveTabIndex) state.selectedTabIndex = effectiveTabIndex
    }

    // Remember the URL of the first successful STT connection so the Bible-tab connect
    // button stays visible across restarts (and hides again if the URL later changes).
    val sttConnected = sttManager?.connected?.value == true
    LaunchedEffect(sttConnected) {
        val urlToPersist = sttUrlToPersist(appSettings, sttConnected)
        if (urlToPersist != null) {
            onSettingsChange { s -> withSttLastConnectedUrl(s, urlToPersist) }
        }
    }

    val audioDeviceId = appSettings.projectionSettings.audioOutputDeviceId
    // Single master VLCJ player for audio: lives at the root regardless of currentTab so switching
    // tabs never tears down or overlaps two VLC instances.
    if (mediaViewModel != null &&
        shouldHostBackgroundAudio(mediaViewModel.isAudioFile, mediaViewModel.isLoaded)
    ) {
        VideoPlayer(
            viewModel = mediaViewModel,
            modifier = Modifier.size(0.dp),
            audioDeviceId = audioDeviceId,
        )
    }
    // Single master video decoder for video files across the whole desktop session.
    // MediaTab and every output window read decoded frames from SharedVideoOutput without creating
    // a second decoder, preventing duplicate audio and blanking/restarting on tab switches.
    if (mediaViewModel != null &&
        shouldHostBackgroundVideo(mediaViewModel.isAudioFile, mediaViewModel.isLoaded)
    ) {
        SoftwareVideoPlayer(
            viewModel = mediaViewModel,
            modifier = Modifier.size(0.dp),
            audioEnabled = true,
            audioDeviceId = audioDeviceId,
        )
    }
}

/**
 * The effects that come last: the schedule and media hooks, the remote commands, and the focus and
 * diagnostics work that follows a tab change or a closed dialog.
 */
@Composable
internal fun MainDesktopScope.TrailingEffects() {
    LaunchedEffect(scheduleViewModel) {
        scheduleViewModel.onItemPresented = live.onRowWentLive
        scheduleViewModel.onRowActions = live.onRowActions
    }

    MediaAutoProjectionEffects()

    RemoteCommandEffects(
        appSettings = appSettings,
        picturesViewModel = picturesViewModel,
        presentationViewModel = presentationViewModel,
        bibleViewModel = bibleViewModel,
        presenterManager = presenterManager,
        resolveImageFile = flows.resolveImageFile,
        onSettingsChange = onSettingsChange,
        onSongItemSelected = { selection ->
            val action = if (selection.goLive) ScheduleSongAction.GO_LIVE else ScheduleSongAction.OPEN
            state.select(selection.item, action, songSource = selection.source)
        },
        onPictureItemSelected = { state.select(it) },
        onPresentationItemSelected = { state.select(it) },
        onMediaItemSelected = { state.select(it) },
        onSelectTab = this::selectTab,
        pushCurrentSlideIfLive = this::pushCurrentSlideIfLive,
        remotePresentationPlayPauseFlow = flows.remotePresentationPlayPauseFlow,
        remotePresentationLoopToggleFlow = flows.remotePresentationLoopToggleFlow,
        remotePresentationGotoFlow = flows.remotePresentationGotoFlow,
        selectPictureImageFlow = flows.selectPictureImageFlow,
        nextPictureFlow = flows.nextPictureFlow,
        previousPictureFlow = flows.previousPictureFlow,
        nextSlideFlow = flows.nextSlideFlow,
        previousSlideFlow = flows.previousSlideFlow,
        selectSlideFlow = flows.selectSlideFlow,
        selectBibleVerseFlow = flows.selectBibleVerseFlow,
        remoteSelectSongFlow = flows.remoteSelectSongFlow,
        remoteSelectPictureFlow = flows.remoteSelectPictureFlow,
        remoteSelectPresentationFlow = flows.remoteSelectPresentationFlow,
        remoteSelectMediaFlow = flows.remoteSelectMediaFlow,
        uploadPresentationFlow = flows.uploadPresentationFlow,
        statisticsManager = statisticsManager,
    )

    LaunchedEffect(flows.selectTabFlow) {
        flows.selectTabFlow?.collect { tab -> selectTab(tab) }
    }

    // The helper's "show John 3:16": the Bible tab's own way in, so the verse is found in any language
    // and shown with every Bible setting, as if typed in its search box and sent live.
    // Only the Bible tab puts a verse up from it unless Bible is already live, so it is opened first and
    // given its frames to come on screen before the reference reaches it.
    LaunchedEffect(flows.showReferenceFlow) {
        flows.showReferenceFlow?.collect { reference ->
            selectTab(Tabs.BIBLE)
            repeat(BIBLE_TAB_FRAMES) { withFrameNanos { } }
            bibleViewModel.goLiveWithReference(reference)
        }
    }

    LaunchedEffect(state.selectedTabIndex) {
        publish.onTabChange(state.selectedTabIndex)
        visibleTabs.getOrNull(effectiveTabIndex)?.let(publish.onCurrentTabChange)
        visibleTabs.getOrNull(effectiveTabIndex)?.name?.let { tabName ->
            CrashReporter.setTag("active_tab", tabName)
            CrashReporter.breadcrumb("Tab: $tabName", category = "navigation")
        }
        // Re-request focus so F-key shortcuts keep working after the new tab's children steal focus
        mainFocusRequester.requestFocus()
    }
    // Restore focus whenever a dialog closes (DialogWindow steals OS focus; without this, arrow
    // keys and other shortcuts stop working until the user clicks back on the main window).
    LaunchedEffect(dialogDismissSignal) {
        if (dialogDismissSignal > 0) mainFocusRequester.requestFocus()
    }

    // One-time startup snapshot of the configuration as searchable Sentry tags, so errors can
    // be filtered by setup (screen/output count, integrations, VLC availability). Off the main
    // thread because the VLC probe can block.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val screenCount = try {
                GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.size
            } catch (_: Exception) { 0 }
            CrashReporter.setConfigTags(mapOf(
                "vlc.available" to isVlcAvailable.toString(),
                "screen.count" to screenCount.toString(),
                "output.count" to appSettings.projectionSettings.screenAssignments.size.toString(),
                "atem.enabled" to appSettings.atemSettings.host.isNotBlank().toString(),
                "obs.enabled" to appSettings.obsSettings.enabled.toString(),
                "server.enabled" to appSettings.serverSettings.enabled.toString()
            ))
        }
    }
}

@Composable
private fun MainDesktopScope.MediaAutoProjectionEffects() {
    // A clip a cue started belongs on the live output: being handed the row cleared it, and
    // nothing else will push it back. See MediaViewModel.onCuePlaybackStarted.
    LaunchedEffect(mediaViewModel, presenterManager) {
        mediaViewModel?.onCuePlaybackStarted = { url, type ->
            ensureProjectionOutputTarget()
            presenterManager.setCurrentMedia(url, type)
            presenterManager.setPresentingMode(Presenting.MEDIA)
            presenterManager.setShowPresenterWindow(true)
        }
    }

    // Any media that starts playing (from MediaTab, LivePreviewPanel, companion remote, etc.)
    // is automatically sent to the projection screen, opening the standalone window if needed.
    LaunchedEffect(mediaViewModel?.isPlaying, mediaViewModel?.mediaUrl) {
        val vm = mediaViewModel ?: return@LaunchedEffect
        if (shouldAutoProjectPlayingMedia(vm.isLoaded, vm.isPlaying)) {
            ensureProjectionOutputTarget()
            presenterManager.setCurrentMedia(vm.mediaUrl, vm.mediaType)
            presenterManager.setPresentingMode(Presenting.MEDIA)
            presenterManager.setShowPresenterWindow(true)
        }
    }

    // If a video is already playing when the operator opens the standalone/projection window on an
    // idle output, immediately show it on screen instead of opening a blank black window.
    LaunchedEffect(presenterManager.showPresenterWindow.value) {
        val vm = mediaViewModel ?: return@LaunchedEffect
        val presentOnOpen = shouldPresentPlayingMediaOnOutputOpen(
            showPresenterWindow = presenterManager.showPresenterWindow.value,
            anythingLive = presenterManager.mediaOutput.anythingLive,
            isLoaded = vm.isLoaded,
            isAudioFile = vm.isAudioFile,
            isPlaying = vm.isPlaying,
        )
        if (presentOnOpen) {
            presenterManager.setCurrentMedia(vm.mediaUrl, vm.mediaType)
            presenterManager.setPresentingMode(Presenting.MEDIA)
        }
    }
}

/** Ensures an output target exists on single-screen setups by enabling windowed projection. */
internal fun MainDesktopScope.ensureProjectionOutputTarget() {
    val nonPrimaryScreens = if (GraphicsEnvironment.isHeadless()) 0 else {
        val env = GraphicsEnvironment.getLocalGraphicsEnvironment()
        nonPrimaryIndices(env.screenDevices.toList(), env.defaultScreenDevice).size
    }
    val deckLinkDevices = DeckLinkManager.knownDevices.value?.size ?: 0
    if (shouldAutoOpenWindowedProjection(appSettings.projectionSettings, nonPrimaryScreens, deckLinkDevices)) {
        onSettingsChange {
            it.copy(projectionSettings = it.projectionSettings.copy(windowedProjection = true))
        }
    }
}

/** Frames given to the Bible tab to come on screen before the helper's reference reaches it. */
private const val BIBLE_TAB_FRAMES = 2
