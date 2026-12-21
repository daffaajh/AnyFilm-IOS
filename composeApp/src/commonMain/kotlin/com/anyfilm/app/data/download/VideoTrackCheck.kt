package com.anyfilm.app.data.download

/**
 * Checks that a downloaded file actually contains a video track.
 * Returns null when the platform cannot inspect the file (desktop).
 */
expect fun downloadedFileHasVideo(path: String): Boolean?
