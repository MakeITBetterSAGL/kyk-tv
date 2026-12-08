package app.kyktv.player

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.HttpException

sealed interface Session {
    data class Login(val message: String? = null, val busy: Boolean = false) : Session
    data class RestoreFailed(val message: String, val busy: Boolean = false) : Session
    data class Ready(val account: Account, val catalog: Catalog, val credentialsSaved: Boolean) : Session
    data object Loading : Session
}

class SessionViewModel(application: Application) : AndroidViewModel(application) {
    private val store = CredentialStore(application)
    private val repository = XtreamRepository()
    private val state = MutableStateFlow<Session>(Session.Loading)
    val session = state.asStateFlow()

    init {
        restore()
    }

    fun restore() {
        state.value = Session.Loading
        viewModelScope.launch {
            try {
                val account = withContext(Dispatchers.IO) { store.read() }
                state.value = if (account == null) Session.Login()
                    else Session.Ready(account, repository.load(account), credentialsSaved = true)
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
                state.value = Session.Ready(account, catalog, credentialsSaved = saved)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                state.value = Session.Login(providerMessage(error))
            }
        }
    }

    fun signOut() {
        val previous = state.value
        if (previous is Session.Loading || (previous as? Session.RestoreFailed)?.busy == true) return
        state.value = Session.Loading
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { store.clear() }
                state.value = Session.Login()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                state.value = Session.RestoreFailed("Impossibile rimuovere l’account salvato. Riprova.")
            }
        }
    }

    private fun providerMessage(error: Exception): String = when {
        error is AccountRejected || (error is HttpException && error.code() in listOf(401, 403)) ->
            "Accesso rifiutato. Controlla lo stato dell’account e le credenziali."
        else -> "Impossibile caricare i canali. Controlla l’indirizzo del provider e la connessione."
    }
}
