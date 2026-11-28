package net.extrawdw.apps.credentialprovidermanager

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import net.extrawdw.apps.credentialprovidermanager.ui.ProvidersScreen
import net.extrawdw.apps.credentialprovidermanager.ui.theme.CredentialProviderManagerTheme

class MainActivity : ComponentActivity() {
    private val model by lazy { ViewModelProvider(this)[ProvidersViewModel::class.java] }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CredentialProviderManagerTheme {
                ProvidersScreen(model.state, model::refresh, model::preferred, model::toggle,
                    model::autofill, model::dismissMessage)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        model.refreshQuietly()
    }
}
