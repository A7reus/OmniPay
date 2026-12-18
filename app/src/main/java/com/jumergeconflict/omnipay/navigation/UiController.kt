package com.jumergeconflict.omnipay.navigation

import androidx.compose.runtime.getValue
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow

sealed interface UiEvent {
    data class Navigate(val screen: Screen) : UiEvent
    data object Back : UiEvent
    data object StartListening : UiEvent
    data object StopListening : UiEvent
    data object TextInput : UiEvent
    data object CloseAssistant : UiEvent
    /** Leave for one of the phone's own screens, once OmniPay has finished talking. */
    data class OpenPhone(val page: PhonePage) : UiEvent
    /** Ask for the phone's contacts, saying first where to tap. */
    data object AskContacts : UiEvent
    /** Ask to show notifications, saying first where to tap. */
    data object AskNotifications : UiEvent
    /** Ask for the phone's rough location, to list the nearest agents first. */
    data object AskLocation : UiEvent
    /** Leave for the phone's messages app with [text] ready to send to [phone], once OmniPay has finished talking. */
    data class Invite(val phone: String, val text: String) : UiEvent
    /** Open the mic. [asked] when the volume-up key was held, false when the app does it by itself. */
    data class Speak(val asked: Boolean) : UiEvent
    /** Make a PDF of this statement and offer to save or share it, once OmniPay has finished talking. */
    data class ShareStatement(val statement: com.jumergeconflict.omnipay.data.Statement) : UiEvent
}

/** Screens outside OmniPay that some features need. [key] is the name the assistant uses. */
enum class PhonePage(val key: String) {
    PERMISSIONS("app_permissions"), NOTIFICATIONS("notifications"), VOICE("voice_input"), FINGERPRINT("fingerprint"), CALL_SUPPORT("call_support")
}

/** Bangla and English. Said when someone tries to talk while OmniPay is checking who they are. */
val PROVE_FIRST = "আগে দেখি, আপনিই কি না। মুখ দেখান, বা কিপ্যাডে PIN দিন। PIN মুখে বলবেন না।" to "First I need to see that it's you. Show your face, or enter your PIN on the keypad. Don't say your PIN out loud."

/** The bridge between tools/ViewModels and the Compose UI. Holds no Android types, so tests can use it directly. */
class UiController {
    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 16)
    val events = _events.asSharedFlow()

    val locked = MutableStateFlow(true)
    /** Look for the owner by itself. Off right after someone locks the app or logs out, or it would open again at once. */
    val tryFace = MutableStateFlow(true)
    val currentScreen = MutableStateFlow(Screen.HOME)

    /** Each screen publishes a spoken summary of itself here (see ScreenSummary). */
    val screenSummary = MutableStateFlow("")
    val moreExpanded = MutableStateFlow(false)

    /** The balance on Home is hidden until the owner slides it open, and again after leaving or locking the app. Spoken answers aren't affected. */
    val moneyShown = MutableStateFlow(false)

    /** The keypad for a new PIN is open on the account screen. Only set after the owner has proved who they are. */
    val changingPin = MutableStateFlow(false)

    /** The QR scanner should open the photo picker. */
    val pickQrImage = MutableStateFlow(false)

    /** The last valid OmniPay QR the user scanned. */
    val scannedQr = MutableStateFlow<String?>(null)

    /** An omnipay://pay link another app opened, such as a web shop's "Pay with OmniPay". Paid like a scanned QR, once the app is open. */
    val openedLink = MutableStateFlow<String?>(null)

    /** By the user's own wish, so the app doesn't open again at once because it still sees them. */
    fun lock() { tryFace.value = false; locked.value = true }

    fun send(event: UiEvent) { _events.tryEmit(event) }
    fun navigate(screen: Screen) = send(UiEvent.Navigate(screen))
}
