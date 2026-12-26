package org.churchpresenter.app.churchpresenter

import org.churchpresenter.settings.AppSettings
import org.churchpresenter.settings.ProjectionSettings
import java.io.File

/*
 * The main screen's decisions about what runs off screen: the hidden media players, the stage monitor
 * lock, the remembered STT address and lower-third presets. Pure.
 */

internal fun sttUrlToPersist(settings: AppSettings, sttConnected: Boolean): String? {
    if (!sttConnected) return null
    val url = settings.sttSettings.serverUrl
    return if (settings.sttSettings.lastConnectedUrl != url) url else null
}

internal fun withSttLastConnectedUrl(settings: AppSettings, url: String): AppSettings =
    settings.copy(sttSettings = settings.sttSettings.copy(lastConnectedUrl = url))

internal fun findLottiePresetFile(files: List<File>?, presetLabel: String, presetId: String): File? =
    files?.find { it.nameWithoutExtension == presetLabel || it.nameWithoutExtension == presetId }

/**
 * Whether the single master audio player should be hosted at the desktop root.
 *
 * Audio and video players are hosted once at the root rather than split between `MainDesktop` and
 * `MediaTab`: splitting them across an `AnimatedContent` tab crossfade and async `PlayerReleaseThread`
 * teardown allowed two VLC instances to play simultaneously with overlapping audio on tab switches.
 * Mutually exclusive with [shouldHostBackgroundVideo] by construction.
 */
internal fun shouldHostBackgroundAudio(isAudioFile: Boolean?, isLoaded: Boolean?): Boolean =
    isAudioFile == true && isLoaded == true

/**
 * Whether the single master video decoder should be hosted at the desktop root.
 * Loaded rather than playing: it decodes the first frame while paused and feeds every output
 * (`MediaTab`, standalone/screen outputs, live preview, stage monitor) via `SharedVideoOutput`.
 */
internal fun shouldHostBackgroundVideo(isAudioFile: Boolean?, isLoaded: Boolean?): Boolean =
    isAudioFile == false && isLoaded == true

/**
 * Whether going live on a single-screen machine with no external output or display target chosen
 * should open the standalone projection window so video playback is actually visible on screen.
 */
internal fun shouldAutoOpenWindowedProjection(
    projection: ProjectionSettings,
    nonPrimaryScreens: Int,
    deckLinkDevices: Int,
): Boolean {
    val hasOutputTarget = projection.windowedProjection || projection.quickPlayDisplay != null
    val hasExternalOutput = nonPrimaryScreens > 0 || deckLinkDevices > 0
    return !hasOutputTarget && !hasExternalOutput
}

/**
 * Whether starting media playback should automatically put the loaded media on the projection
 * screen, covering every playback trigger (Media tab, live preview controls, companion remote,
 * or schedule/cue playback).
 */
internal fun shouldAutoProjectPlayingMedia(
    isLoaded: Boolean?,
    isPlaying: Boolean?,
): Boolean = isLoaded == true && isPlaying == true

/**
 * Whether opening the projection window while nothing is live should put an already-playing
 * video on screen, so starting playback before opening the standalone window still shows video.
 */
internal fun shouldPresentPlayingMediaOnOutputOpen(
    showPresenterWindow: Boolean,
    anythingLive: Boolean,
    isLoaded: Boolean?,
    isAudioFile: Boolean?,
    isPlaying: Boolean?,
): Boolean {
    if (!showPresenterWindow || anythingLive) return false
    return isLoaded == true && isAudioFile == false && isPlaying == true
}
