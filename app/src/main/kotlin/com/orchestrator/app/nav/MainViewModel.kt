package com.orchestrator.app.nav

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.orchestrator.app.data.api.SessionEvents
import com.orchestrator.app.data.repository.TaskRepository
import com.orchestrator.app.data.store.AppPrefs
import com.orchestrator.app.data.sync.SyncManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Shell-level state: account name for the avatar, first sync, global messages. */
@HiltViewModel
class MainViewModel @Inject constructor(
    prefs: AppPrefs,
    syncManager: SyncManager,
    taskRepository: TaskRepository,
    sessionEvents: SessionEvents
) : ViewModel() {

    val accountName: StateFlow<String?> =
        prefs.username.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _messages = Channel<String>(Channel.BUFFERED)
    /** One-off messages for the shell snackbar. */
    val messages: Flow<String> = _messages.receiveAsFlow()

    init {
        viewModelScope.launch { syncManager.syncAll() }
        viewModelScope.launch { taskRepository.writeErrors.collect { _messages.send(it) } }
        viewModelScope.launch {
            sessionEvents.googleReauthRequired.drop(1).filter { it.isNotEmpty() }.collect {
                _messages.send("A Google account needs reconnecting. See Settings.")
            }
        }
    }
}
