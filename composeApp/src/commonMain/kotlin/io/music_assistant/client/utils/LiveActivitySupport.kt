package io.music_assistant.client.utils

/**
 * Whether the platform can show playback of a remote player on the Lock Screen and in the
 * Dynamic Island (an iOS Live Activity). Android has the media notification instead.
 */
expect val supportsLiveActivity: Boolean
