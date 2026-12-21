package com.jumergeconflict.omnipay.ui.screens.assistant

import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.agent.AgentReply
import com.jumergeconflict.omnipay.agent.AssistantCard
import com.jumergeconflict.omnipay.agent.PendingAction
import com.jumergeconflict.omnipay.data.AppError
import com.jumergeconflict.omnipay.navigation.UiEvent
import com.jumergeconflict.omnipay.voice.SpeechState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface ChatItem {
    val id: Long

    data class User(override val id: Long, val text: String) : ChatItem
    data class Bot(override val id: Long, val text: String) : ChatItem
    data class Card(override val id: Long, val card: AssistantCard) : ChatItem
}

data class AssistantState(
    val open: Boolean = false,
    val textMode: Boolean = false,
    val thinking: Boolean = false,
    val items: List<ChatItem> = emptyList(),
    /** The last recognition error, so the UI can offer a way out (open settings, type, speak English). */
    val voiceError: AppError? = null,
)

class AssistantViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(AssistantState())
    val state = _state.asStateFlow()
    val speech = c.speechInput.state
    val speaking = c.speechOutput.speaking
    val pending = c.pending.current
    val settings = c.settings.settings

    private var nextId = 0L
    private var listenAfterReply = false
    private var stayQuiet = false
    private val lang get() = c.settings.current.language

    init {
        viewModelScope.launch {
            speech.collect {
                if (c.ui.locked.value) return@collect // the sign-up and login screens are listening, not the assistant
                when (it) {
                    is SpeechState.Result -> submit(it.text)
                    is SpeechState.Error -> onVoiceError(it.error)
                    else -> Unit
                }
            }
        }
        viewModelScope.launch {
            c.ui.events.collect { event ->
                when (event) {
                    // Get out of the way so the user sees the screen they asked for. The reply is still spoken.
                    is UiEvent.Navigate, UiEvent.Back -> _state.update { it.copy(open = false) }
                    UiEvent.StartListening -> listenAfterReply = true
                    UiEvent.StopListening -> stayQuiet = true
                    UiEvent.TextInput -> _state.update { it.copy(open = true, textMode = true) }
                    UiEvent.CloseAssistant -> { stayQuiet = true; _state.update { it.copy(open = false) } }
                    is UiEvent.OpenPhone, is UiEvent.Invite, is UiEvent.ShareStatement -> stayQuiet = true // OmniPayRoot leaves the app once the answer has been spoken
                    is UiEvent.Speak, UiEvent.AskContacts, UiEvent.AskNotifications, UiEvent.AskLocation -> Unit // OmniPayRoot handles these, once the mic may be used
                }
            }
        }
        viewModelScope.launch { c.ui.locked.drop(1).filter { it }.collect { endSession() } }
    }

    /** The mic button, wherever it is. Needs RECORD_AUDIO to be granted already. */
    fun onMic() {
        when {
            state.value.thinking -> _state.update { it.copy(open = true) }
            speech.value is SpeechState.Listening -> c.speechInput.stop()
            else -> listen()
        }
    }

    private fun listen() {
        c.speechOutput.stop() // stop talking the moment the user wants to speak
        _state.update { it.copy(open = true, textMode = false, voiceError = null) }
        c.speechInput.start(c.settings.current.voiceLanguage)
    }

    fun openWithKeyboard() {
        c.speechInput.stop()
        _state.update { it.copy(open = true, textMode = true, voiceError = null) }
    }

    fun setTextMode(on: Boolean) {
        c.speechInput.stop()
        _state.update { it.copy(textMode = on, voiceError = null) }
    }

    fun close() {
        c.speechInput.stop()
        c.speechOutput.stop()
        _state.update { it.copy(open = false) }
    }

    fun submit(text: String) {
        if (text.isBlank() || state.value.thinking) return
        add { ChatItem.User(it, text.trim()) }
        run { c.orchestrator.handle(text.trim(), ::addCard) }
    }

    fun resolve(action: PendingAction, yes: Boolean) {
        if (state.value.thinking) return
        c.speechInput.stop()
        c.speechOutput.stop()
        run { c.orchestrator.resolve(action, yes, ::addCard) }
    }

    /** A connected AI app is waiting: put its request to the user here, so the buttons, "yes" or "okay" answer it. */
    fun agentWaiting(id: String, canListen: Boolean): Boolean {
        if (state.value.thinking || c.verifier.request.value != null || c.pending.current.value != null) return false
        c.speechInput.stop()
        _state.update { it.copy(open = true, textMode = !canListen || !c.settings.current.speaks, voiceError = null) }
        run { c.orchestrator.present(::addCard) { c.tools.nextAgentRequest(id) } }
        return true
    }

    fun speakEnglish() {
        viewModelScope.launch {
            c.settings.update { it.copy(voiceLanguage = com.jumergeconflict.omnipay.util.Lang.EN) }
            listen()
        }
    }

    private fun run(block: suspend () -> AgentReply) {
        listenAfterReply = false
        stayQuiet = false
        _state.update { it.copy(thinking = true, voiceError = null) }
        viewModelScope.launch {
            val reply = try { block() } finally { _state.update { it.copy(thinking = false) } }
            // After logging out, locking or deleting the account, the chat is already cleared for whoever comes next. Only that answer is
            // spoken: anything else that arrives once the app is locked (a balance, say) is for the owner's ears, who may no longer be there.
            if (c.ui.locked.value) return@launch if (reply.locks) c.say(reply.text) else Unit
            if (reply.text.isNotBlank()) add { ChatItem.Bot(it, reply.text) }
            val again = c.settings.current.accessibilityMode && !stayQuiet && !state.value.textMode && (listenAfterReply || reply.expectsReply)
            c.say(reply.text) { if (again) listenAgain() }
        }
    }

    /** Hands-free follow-up: after a question, the mic opens by itself. */
    private fun listenAgain() {
        viewModelScope.launch {
            delay(250)
            if (state.value.open && !state.value.textMode && !state.value.thinking) listen()
        }
    }

    private fun onVoiceError(error: AppError) {
        _state.update { it.copy(voiceError = error) }
        c.say(error.text(lang))
    }

    private fun endSession() {
        c.speechInput.stop()
        c.speechOutput.stop() // whatever it was saying is no longer for whoever holds the phone
        c.orchestrator.reset()
        _state.value = AssistantState(thinking = state.value.thinking)
    }

    private fun addCard(card: AssistantCard) = add { ChatItem.Card(it, card) }
    private fun add(item: (Long) -> ChatItem) = _state.update { it.copy(items = it.items + item(nextId++)) }

    override fun onCleared() = c.speechInput.destroy()
}
