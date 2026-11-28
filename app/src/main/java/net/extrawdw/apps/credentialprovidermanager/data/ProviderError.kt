package net.extrawdw.apps.credentialprovidermanager.data

/** Stable error identities, localized at the UI boundary rather than in the settings logic. */
enum class ProviderError {
    NO_CREDENTIAL_SERVICES,
    PREFERRED_REQUIRED,
    PRIMARY_CANNOT_DISABLE,
    TOO_MANY_PROVIDERS,
    PROVIDER_UNAVAILABLE,
    AUTOFILL_RESTRICTED,
    AUTOFILL_UNAVAILABLE,
    PERMISSION_REQUIRED,
    CREDENTIAL_UNSUPPORTED,
    WRITE_REJECTED,
    WRITE_NOT_RETAINED,
}

class ProviderException(val error: ProviderError, val setting: String? = null) :
    IllegalArgumentException(error.name)
