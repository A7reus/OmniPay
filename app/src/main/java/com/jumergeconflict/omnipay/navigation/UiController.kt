package com.jumergeconflict.omnipay.navigation

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow

sealed interface UiEvent {
    data class Navigate(val screen: Screen) : UiEvent
    data object Back : UiEvent
    data object StartListening : UiEvent
    data object StopListening : UiEvent
    data object TextInput : UiEvent
}

/** The bridge between tools/ViewModels and the Compose UI. Holds no Android types, so tests can use it directly. */
class UiController {
    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 16)
    val events = _events.asSharedFlow()

    val locked = MutableStateFlow(true)
    /** Look for the owner's face before showing the lock screen. True once per launch, not after the user locks the app themselves. */
    val tryFace = MutableStateFlow(true)
    val currentScreen = MutableStateFlow(Screen.HOME)

    /** Each screen publishes a spoken summary of itself here (see ScreenSummary). */
    val screenSummary = MutableStateFlow("")
    val moreExpanded = MutableStateFlow(false)

    /** The last valid OmniPay QR the user scanned. */
    val scannedQr = MutableStateFlow<String?>(null)

    fun send(event: UiEvent) { _events.tryEmit(event) }
    fun navigate(screen: Screen) = send(UiEvent.Navigate(screen))
}
