package com.jpage4500.reddittv.manager

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * app-wide one-shot events from outside the compose tree (desktop menu bar, etc)
 */
object AppEvents {
    // desktop File > Settings
    val openSettings = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    // the app came back to the foreground (Android / iOS; see [AppLifecycle.onForeground])
    val foreground = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    // a reddit link to open in the app (see [openLink]): held until RootScreen takes it, so one that
    // starts the app (an Android intent) waits for the feed — and for sign-in, if that's showing
    val openLink = MutableStateFlow<String?>(null)
}
