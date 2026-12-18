package com.jumergeconflict.omnipay.data.repo

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Who is using this phone. The name and number are in the account table; of the NID only the last four digits are kept.
 * [face] and [fingerprint] say which ways of logging in are set up. The server does the checking.
 * [sim] is the SIM shown to have the account's number, see SimProof. Without it in the phone, OmniPay doesn't open.
 */
data class Session(val registered: Boolean = false, val loggedIn: Boolean = false, val nidLast4: String = "", val nidScanned: Boolean = false, val face: Boolean = false, val fingerprint: Boolean = false, val sim: Int? = null) {
    /** The demo account of debug builds, opened without an NID. */
    val isDemo get() = registered && nidLast4.isEmpty()
}

class SessionRepo(private val store: DataStore<Preferences>, scope: CoroutineScope) {
    private val _session = MutableStateFlow<Session?>(null)
    /** Null until it has been read from disk. */
    val session: StateFlow<Session?> = _session.asStateFlow()
    val current get() = _session.value ?: Session()

    init { scope.launch { store.data.collect { _session.value = read(it) } } }

    suspend fun save(s: Session) {
        store.edit {
            it[REGISTERED] = s.registered; it[LOGGED_IN] = s.loggedIn; it[NID] = s.nidLast4; it[SCANNED] = s.nidScanned; it[FACE] = s.face; it[FINGER] = s.fingerprint
            if (s.sim == null) it.remove(SIM) else it[SIM] = s.sim
        }
        _session.value = s
    }

    /** Straight from disk, for a push that started the app. */
    suspend fun load() = read(store.data.first())

    suspend fun logOut() = save(current.copy(loggedIn = false))

    private fun read(p: Preferences) = Session(p[REGISTERED] ?: false, p[LOGGED_IN] ?: false, p[NID].orEmpty(), p[SCANNED] ?: false, p[FACE] ?: false, p[FINGER] ?: false, p[SIM])

    private companion object {
        val REGISTERED = booleanPreferencesKey("has_account") // "registered" was an account that only existed on this phone, before 0.3.0
        val LOGGED_IN = booleanPreferencesKey("logged_in")
        val NID = stringPreferencesKey("nid_last4")
        val SCANNED = booleanPreferencesKey("nid_scanned")
        val FACE = booleanPreferencesKey("face_on")
        val FINGER = booleanPreferencesKey("fingerprint_on")
        val SIM = intPreferencesKey("sim")
    }
}
