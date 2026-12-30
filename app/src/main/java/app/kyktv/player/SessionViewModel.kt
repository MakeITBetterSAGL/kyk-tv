package app.kyktv.player

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.HttpException

sealed interface Session {
    data class Login(val message: String? = null, val busy: Boolean = false) : Session
    data class RestoreFailed(val message: String) : Session
    data class Ready(
        val account: Account, val catalog: Catalog, val credentialsSaved: Boolean,
        val startupRefreshing: Boolean = false, val startupRefreshFailed: Boolean = false
    ) : Session
    data class ProviderEdit(val previous: Ready, val message: String? = null, val busy: Boolean = false) : Session
    data object Loading : Session
}

class SessionViewModel(application: Application) : AndroidViewModel(application) {
    private val store = CredentialStore(application)
    private val cache = LiveCatalogCache(application)
    private val repository = XtreamRepository()
    private val state = MutableStateFlow<Session>(Session.Loading)
    val session = state.asStateFlow()
    private var restoreJob: Job? = null

    internal fun applyPairing(mode: PairingMode, payload: org.json.JSONObject) {
        val previous = state.value
        if (mode == PairingMode.PROVIDER) {
            if (previous is Session.Login) {
                if (!payload.optBoolean("remove")) login(payload.optString("server"), payload.optString("username"), payload.optString("password"))
                return
            }
            if (previous !is Session.Ready) return
            if (payload.optBoolean("remove")) {
                signOut()
                return
            }
            editProvider()
            saveProvider(payload.optString("server"), payload.optString("username"), payload.optString("password"))
            return
        }
        if ((previous as? Session.Login)?.busy != false) return
        val account = try {
            Account.create(payload.optString("server"), payload.optString("username"), payload.optString("password"))
        } catch (error: IllegalArgumentException) {
            state.value = Session.Login(error.message)
            return
        }
        state.value = Session.Login(busy = true)
        viewModelScope.launch {
            try {
                val catalog = repository.load(account)
                withContext(Dispatchers.IO) {
                    importSettings(getApplication<Application>(), account, payload)
                    store.save(account)
                }
                state.value = readyWithCategories(account, catalog, credentialsSaved = true)
                cacheAttempt { cache.save(account, catalog) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                state.value = Session.Login(providerMessage(error))
            }
        }
    }

    init {
        restore()
    }

    fun restore() {
        restoreJob?.cancel()
        state.value = Session.Loading
        restoreJob = viewModelScope.launch {
            try {
                val account = withContext(Dispatchers.IO) { store.read() }
                if (account == null) {
                    state.value = Session.Login()
                    return@launch
                }
                val cached = cacheAttempt { cache.load(account) }
                if (cached != null) state.value = readyWithCategories(account, cached, true, startupRefreshing = true)
                try {
                    val fresh = repository.load(account)
                    state.value = readyWithCategories(account, fresh, true)
                    cacheAttempt { cache.save(account, fresh) }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    if (rejectsAccount(error)) {
                        if (cached != null) cacheAttempt { cache.clear(account) }
                        throw error
                    }
                    if (cached == null) throw error
                    state.value = Session.Ready(account, cached, true, startupRefreshFailed = true)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                state.value = Session.RestoreFailed(providerMessage(error))
            }
        }
    }

    fun login(server: String, username: String, password: String) {
        if ((state.value as? Session.Login)?.busy != false) return
        val account = try {
            Account.create(server, username, password)
        } catch (error: IllegalArgumentException) {
            state.value = Session.Login(error.message)
            return
        }
        state.value = Session.Login(busy = true)
        viewModelScope.launch {
            try {
                val catalog = repository.load(account)
                val saved = withContext(Dispatchers.IO) {
                    try {
                        store.save(account)
                        true
                    } catch (error: Exception) {
                        false
                    }
                }
                state.value = readyWithCategories(account, catalog, credentialsSaved = saved)
                if (saved) cacheAttempt { cache.save(account, catalog) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                state.value = Session.Login(providerMessage(error))
            }
        }
    }

    fun signOut() {
        if (state.value is Session.Loading) return
        val account = (state.value as? Session.Ready)?.account
        restoreJob?.cancel()
        state.value = Session.Loading
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { store.clear() }
                state.value = Session.Login()
                if (account != null) cacheAttempt { cache.clear(account) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                state.value = Session.RestoreFailed("Impossibile rimuovere l’account salvato. Riprova.")
            }
        }
    }

    fun editProvider() {
        val current = state.value as? Session.Ready ?: return
        restoreJob?.cancel()
        state.value = Session.ProviderEdit(current.copy(startupRefreshing = false))
    }

    fun cancelProviderEdit() {
        val current = state.value as? Session.ProviderEdit ?: return
        if (!current.busy) state.value = current.previous
    }

    fun saveProvider(server: String, username: String, password: String) {
        val current = state.value as? Session.ProviderEdit ?: return
        if (current.busy) return
        val account = try {
            Account.create(server, username, password)
        } catch (error: IllegalArgumentException) {
            state.value = current.copy(message = error.message)
            return
        }
        state.value = current.copy(message = null, busy = true)
        viewModelScope.launch {
            try {
                val catalog = repository.load(account)
                val saved = withContext(Dispatchers.IO) { runCatching { store.save(account) }.isSuccess }
                state.value = if (saved) readyWithCategories(account, catalog, credentialsSaved = true)
                    else current.copy(message = "Impossibile salvare il nuovo provider su questo dispositivo.")
                if (saved) cacheAttempt { cache.save(account, catalog) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                state.value = current.copy(message = providerMessage(error))
            }
        }
    }

    private fun readyWithCategories(
        account: Account, catalog: Catalog, credentialsSaved: Boolean, startupRefreshing: Boolean = false
    ): Session.Ready {
        LibraryPreferences(getApplication<Application>(), account).registerLiveCategories(catalog.categoryIds)
        return Session.Ready(account, catalog, credentialsSaved, startupRefreshing = startupRefreshing)
    }

    private fun rejectsAccount(error: Exception): Boolean =
        error is AccountRejected || (error is HttpException && error.code() in listOf(401, 403))

    private fun providerMessage(error: Exception): String = when {
        rejectsAccount(error) ->
            "Accesso rifiutato. Controlla lo stato dell’account e le credenziali."
        else -> "Impossibile caricare i canali. Controlla l’indirizzo del provider e la connessione."
    }
}

internal suspend fun <T> cacheAttempt(block: suspend () -> T): T? = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}
