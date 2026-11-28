package net.extrawdw.apps.credentialprovidermanager

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.extrawdw.apps.credentialprovidermanager.data.ProviderRepository
import net.extrawdw.apps.credentialprovidermanager.data.ProviderSettings
import net.extrawdw.apps.credentialprovidermanager.data.ProviderSnapshot

data class ProvidersUiState(
    val snapshot: ProviderSnapshot = ProviderSnapshot(),
    val loading: Boolean = true,
    val busy: Boolean = false,
    val message: String? = null,
)

class ProvidersViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = ProviderRepository(application)
    private val mutex = Mutex()
    var state by mutableStateOf(ProvidersUiState())
        private set
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = refreshQuietly()
    }
    private val packages = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refreshQuietly()
    }

    init {
        ProviderSettings.KEYS.forEach {
            application.contentResolver.registerContentObserver(Settings.Secure.getUriFor(it), false, observer)
        }
        ContextCompat.registerReceiver(application, packages, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        refresh()
    }

    /** User-initiated (and first-launch) refresh: also asks for root, which may show a Magisk prompt. */
    fun refresh() {
        viewModelScope.launch {
            mutex.withLock { reload(probeRoot = true) }
        }
    }

    /** Automatic refresh (resume, settings or package changes): never triggers a root prompt. */
    fun refreshQuietly() {
        viewModelScope.launch {
            mutex.withLock { reload() }
        }
    }

    private suspend fun reload(probeRoot: Boolean = false) {
        try {
            val snapshot = withContext(Dispatchers.IO) { repository.load(probeRoot) }
            state = state.copy(snapshot = snapshot, loading = false)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            state = state.copy(loading = false, snapshot = state.snapshot.copy(canWrite = false),
                message = getApplication<Application>().getString(R.string.error_load))
        }
    }

    fun preferred(expected: ProviderSettings, pkg: String?) = change { repository.selectPreferred(expected, pkg) }
    fun toggle(expected: ProviderSettings, pkg: String, enabled: Boolean) = change { repository.toggle(expected, pkg, enabled) }
    fun autofill(expected: ProviderSettings, component: String?) = change { repository.selectAutofill(expected, component) }
    fun dismissMessage() { state = state.copy(message = null) }

    private fun change(action: () -> Unit) {
        if (state.busy) return
        state = state.copy(busy = true, message = null)
        viewModelScope.launch {
            mutex.withLock {
                try {
                    withContext(Dispatchers.IO) { action() }
                    state = state.copy(message = getApplication<Application>().getString(R.string.settings_updated))
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    state = state.copy(message = getApplication<Application>().providerErrorMessage(e))
                } finally {
                    reload()
                    state = state.copy(busy = false)
                }
            }
        }
    }

    override fun onCleared() {
        getApplication<Application>().contentResolver.unregisterContentObserver(observer)
        getApplication<Application>().unregisterReceiver(packages)
    }
}
