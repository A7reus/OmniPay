package com.jumergeconflict.omnipay.data.repo

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Who is using this phone. The name and number are in the account table; of the NID only the last four digits are kept. */
data class Session(val registered: Boolean = false, val loggedIn: Boolean = false, val nidLast4: String = "", val nidScanned: Boolean = false) {
    /** The built-in demo user, opened without an NID. */
    val isDemo get() = nidLast4.isEmpty()
}

class SessionRepo(private val store: DataStore<Preferences>, scope: CoroutineScope) {
    private val _session = MutableStateFlow<Session?>(null)
    /** Null until it has been read from disk. */
    val session: StateFlow<Session?> = _session.asStateFlow()
    val current get() = _session.value ?: Session()

    init { scope.launch { store.data.collect { _session.value = read(it) } } }

    suspend fun save(s: Session) {
        store.edit { it[REGISTERED] = s.registered; it[LOGGED_IN] = s.loggedIn; it[NID] = s.nidLast4; it[SCANNED] = s.nidScanned }
        _session.value = s
    }

    suspend fun logOut() = save(current.copy(loggedIn = false))

    private fun read(p: Preferences) = Session(p[REGISTERED] ?: false, p[LOGGED_IN] ?: false, p[NID].orEmpty(), p[SCANNED] ?: false)

    private companion object {
        val REGISTERED = booleanPreferencesKey("registered")
        val LOGGED_IN = booleanPreferencesKey("logged_in")
        val NID = stringPreferencesKey("nid_last4")
        val SCANNED = booleanPreferencesKey("nid_scanned")
    }
}
