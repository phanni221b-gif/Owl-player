package `is`.xyz.mpv

/**
 * Player screen for videos opened by other apps (ACTION_VIEW / SEND).
 *
 * Unlike the in-app [MPVActivity] (singleTask, Owl's own task above the folder list), this one uses
 * the standard launch mode, so it opens inside the calling app's task with nothing of Owl under it.
 * Back finishes it and the user lands back in the app that opened the video.
 */
class ExternalPlayerActivity : MPVActivity()
