package org.openfactor.app

import kotlinx.coroutines.flow.StateFlow

internal data class SyncDevice(val id: String, val device: String, val createdAt: Long)
internal data class SyncConflict(val id: String, val local: Workout?, val remote: Workout?)
internal data class SyncPreview(val localCount: Int, val remoteCount: Int)
internal data class SyncUiState(
    val server: String = "",
    val username: String = "",
    val connected: Boolean = false,
    val preview: SyncPreview? = null,
    val busy: Boolean = false,
    val error: String? = null,
    val lastSync: Long? = null,
    val pending: Int = 0,
    val conflicts: List<SyncConflict> = emptyList(),
    val devices: List<SyncDevice> = emptyList(),
    val sessionId: String = "",
)

internal interface SyncActions {
    val state: StateFlow<SyncUiState>
    fun signIn(server: String, username: String, password: String)
    fun cancelPreview()
    fun confirmMerge()
    fun syncNow()
    fun refreshDevices()
    fun revoke(sessionId: String)
    fun resolve(id: String, keepLocal: Boolean)
    fun disconnect()
}
