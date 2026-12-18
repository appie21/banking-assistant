package dev.arpit.bankingassistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import assistant.Route
import assistant.Step
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class ChatMessage(
    val id: Long,
    val fromUser: Boolean,
    val text: String,
    val route: Route? = null,
    val trace: List<Step> = emptyList(),
)

data class UiState(
    val ready: Boolean = false,
    val busy: Boolean = false,
    val messages: List<ChatMessage> = emptyList(),
    val smsResult: SmsResult? = null,
    val summary: String = "Loading synthetic data...",
)

class ChatViewModel : ViewModel() {
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var session: AssistantSession? = null
    private val lock = Mutex()
    private var nextId = 1L

    init {
        viewModelScope.launch {
            val s = withContext(Dispatchers.Default) { AssistantSession() }
            session = s
            _state.update {
                it.copy(
                    ready = true,
                    summary = "${s.transactionCount} transactions: statement history plus " +
                        "${s.startupTransactions} of ${s.startupMessages} SMS alerts parsed " +
                        "(${s.startupDuplicates} already in history).",
                )
            }
        }
    }

    fun ask(question: String) {
        val q = question.trim()
        val s = session
        if (q.isEmpty() || s == null || _state.value.busy) return
        _state.update { it.copy(busy = true, messages = it.messages + ChatMessage(nextId++, true, q)) }
        viewModelScope.launch {
            val reply = lock.withLock { withContext(Dispatchers.Default) { s.ask(q) } }
            _state.update {
                it.copy(busy = false, messages = it.messages + ChatMessage(nextId++, false, reply.text, reply.route, reply.trace))
            }
        }
    }

    fun ingest(sms: String) {
        val text = sms.trim()
        val s = session
        if (text.isEmpty() || s == null || _state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            val r = lock.withLock { withContext(Dispatchers.Default) { s.ingest(text) } }
            _state.update {
                it.copy(
                    busy = false,
                    smsResult = r,
                    summary = if (r.added) "${s.transactionCount} transactions (last SMS added)." else it.summary,
                )
            }
        }
    }
}
