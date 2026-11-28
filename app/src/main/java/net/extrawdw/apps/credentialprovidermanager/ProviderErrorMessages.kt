package net.extrawdw.apps.credentialprovidermanager

import android.content.Context
import net.extrawdw.apps.credentialprovidermanager.data.*

internal fun Context.providerErrorMessage(failure: Throwable): String = when (failure) {
    is SettingsChangedException -> getString(R.string.error_settings_changed)
    is SettingsWriteException -> getString(
        if (failure.restored) R.string.error_rolled_back else R.string.error_rollback_incomplete,
        failure.cause?.let { providerErrorMessage(it) }.orEmpty(),
    )
    is ProviderException -> when (failure.error) {
        ProviderError.NO_CREDENTIAL_SERVICES -> getString(R.string.error_no_credentials)
        ProviderError.PREFERRED_REQUIRED -> getString(R.string.error_preferred_required)
        ProviderError.PRIMARY_CANNOT_DISABLE -> getString(R.string.error_primary_disable)
        ProviderError.TOO_MANY_PROVIDERS -> getString(R.string.error_provider_limit)
        ProviderError.PROVIDER_UNAVAILABLE -> getString(R.string.provider_unavailable)
        ProviderError.AUTOFILL_RESTRICTED -> getString(R.string.autofill_restricted)
        ProviderError.AUTOFILL_UNAVAILABLE -> getString(R.string.autofill_unavailable)
        ProviderError.PERMISSION_REQUIRED -> getString(R.string.permission_required)
        ProviderError.CREDENTIAL_UNSUPPORTED -> getString(R.string.credential_unsupported)
        ProviderError.WRITE_REJECTED -> getString(R.string.error_write_rejected, failure.setting.orEmpty())
        ProviderError.WRITE_NOT_RETAINED -> getString(R.string.error_write_not_retained)
    }
    is SecurityException -> getString(R.string.error_permission_denied)
    else -> getString(R.string.error_change_failed)
}
