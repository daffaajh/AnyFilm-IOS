package com.anyfilm.app.data.download

import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.tracksWithMediaType
import platform.Foundation.NSURL

actual fun downloadedFileHasVideo(path: String): Boolean? {
    val asset = AVURLAsset(NSURL.fileURLWithPath(path), emptyMap<Any?, Any>())
    return asset.tracksWithMediaType(AVMediaTypeVideo).isNotEmpty()
}
