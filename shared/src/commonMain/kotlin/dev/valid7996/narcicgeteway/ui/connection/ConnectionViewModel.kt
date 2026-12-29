package dev.valid7996.narcicgeteway.ui.connection

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.valid7996.narcicgeteway.core.ConnectStage
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class ConnectionUiState(
    val state: ConnectionState = ConnectionState.Idle,
    val elapsedSeconds: Int = 0,
    val downloadBps: Long = 0,
    val uploadBps: Long = 0,
    val totalDownload: Long = 0,
    val totalUpload: Long = 0,
    val activeConfigName: String? = null,
    val error: String? = null,
    val sessionId: Int = 0,
    // Real connection progress: engine, current stage text, and percent of
    // completed stages (never time-based). Null percent = no plan to show.
    val engineLabel: String? = null,
    val stage: ConnectStage? = null,
    val stageLabel: String? = null,
    val stageStep: Int = 0,
    val stageTotal: Int = 0,
    val connectPercent: Int? = null,
    val connectingSinceMillis: Long = 0L,
)

class ConnectionViewModel : ViewModel() {
    val ui: StateFlow<ConnectionUiState> = VpnManager.status
        .map { s ->
            ConnectionUiState(
                state = s.state,
                elapsedSeconds = s.durationSeconds,
                downloadBps = s.downloadBps,
                uploadBps = s.uploadBps,
                totalDownload = s.totalDownload,
                totalUpload = s.totalUpload,
                activeConfigName = s.serverName,
                error = s.error,
                sessionId = s.sessionId,
                engineLabel = s.engineLabel,
                stage = s.stage,
                stageLabel = s.stageLabel,
                stageStep = s.stageStep,
                stageTotal = s.stageTotal,
                connectPercent = s.connectPercent,
                connectingSinceMillis = s.connectingSinceMillis,
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ConnectionUiState())
}
