package com.anyfilm.app

import com.anyfilm.app.data.RealtimeHub
import com.anyfilm.app.data.backend.SharedBackendClient

/**
 * Foreground/background hooks called from the iOS host (`scenePhase` and
 * `applicationWillTerminate`). A device that is not being used must show
 * offline in the admin dashboard right away, so leaving the foreground sends
 * the realtime `away` frame and stops the presence heartbeat/reconnect loop;
 * coming back reconnects and resumes the 10-second heartbeat.
 */
fun onAppBackgrounded() {
    if (SharedBackendClient.isLoggedIn) RealtimeHub.goOffline()
}

fun onAppForegrounded() {
    if (SharedBackendClient.isLoggedIn) RealtimeHub.start()
}
