package com.anyfilm.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import platform.AVKit.AVRoutePickerView
import platform.UIKit.UIColor

@Composable
actual fun AirPlayButton(modifier: Modifier) {
    UIKitView(
        factory = {
            AVRoutePickerView().apply {
                tintColor = UIColor.whiteColor
                activeTintColor = UIColor.orangeColor
                prioritizesVideoDevices = true
            }
        },
        modifier = modifier,
    )
}
