package net.extrawdw.apps.credentialprovidermanager.data

/** The framework stores component lists, not package names. Unknown entries are preserved. */
object ComponentNames {
    fun canonical(value: String): String {
        val slash = value.indexOf('/')
        if (slash <= 0 || slash == value.lastIndex) return value
        val pkg = value.substring(0, slash)
        val cls = value.substring(slash + 1)
        return "$pkg/${if (cls.startsWith('.')) pkg + cls else cls}"
    }

    fun parse(value: String?): Set<String> = value.orEmpty().split(':')
        .filter { it.isNotBlank() }.map(::canonical).toCollection(linkedSetOf())

    fun packageName(component: String): String = component.substringBefore('/')
}

data class ProviderSettings(
    val enabled: String?,
    val primary: String?,
    val autofill: String?,
) {
    val enabledComponents get() = ComponentNames.parse(enabled)
    val primaryComponents get() = ComponentNames.parse(primary)
    val hasPreferred get() = primaryComponents.isNotEmpty() || !autofill.isNullOrBlank()
    fun value(key: String): String? = when (key) {
        ENABLED -> enabled
        PRIMARY -> primary
        AUTOFILL -> autofill
        else -> error("Unknown setting: $key")
    }
    fun withValue(key: String, value: String?): ProviderSettings = when (key) {
        ENABLED -> copy(enabled = value)
        PRIMARY -> copy(primary = value)
        AUTOFILL -> copy(autofill = value)
        else -> error("Unknown setting: $key")
    }

    companion object {
        const val ENABLED = "credential_service"
        const val PRIMARY = "credential_service_primary"
        const val AUTOFILL = "autofill_service"
        const val CREDENTIAL_ONLY = "credential-provider"
        val KEYS = listOf(ENABLED, PRIMARY, AUTOFILL)
    }
}

object ProviderChanges {
    /** Mirrors DefaultCombinedPicker: retain additional providers, replace the old primary. */
    fun preferred(before: ProviderSettings, credentials: Set<String>, autofill: String?): ProviderSettings {
        val primary = credentials.map(ComponentNames::canonical).toSet()
        if (primary.isEmpty() && autofill.isNullOrEmpty()) return ProviderSettings("", "", null)
        val enabled = (before.enabledComponents - before.primaryComponents) + primary
        return ProviderSettings(enabled.joinToString(":"), primary.joinToString(":"), autofill)
    }

    fun toggle(before: ProviderSettings, credentials: Set<String>, enabled: Boolean): ProviderSettings {
        val components = credentials.map(ComponentNames::canonical).toSet()
        if (components.isEmpty()) throw ProviderException(ProviderError.NO_CREDENTIAL_SERVICES)
        if (!before.hasPreferred) throw ProviderException(ProviderError.PREFERRED_REQUIRED)
        if (!enabled && components.intersect(before.primaryComponents).isNotEmpty()) {
            throw ProviderException(ProviderError.PRIMARY_CANNOT_DISABLE)
        }
        val next = if (enabled) before.enabledComponents + components else before.enabledComponents - components
        if (enabled) {
            if (next.map(ComponentNames::packageName).distinct().size > 5) {
                throw ProviderException(ProviderError.TOO_MANY_PROVIDERS)
            }
        }
        return before.copy(enabled = next.joinToString(":"))
    }
}

interface SecureSettingsStore {
    fun read(): ProviderSettings
    fun write(key: String, value: String?): Boolean
}

class SettingsChangedException : IllegalStateException("Stale provider settings")
class SettingsWriteException(val restored: Boolean, cause: Throwable) : IllegalStateException(cause)

/** Secure settings has no multi-key transaction/CAS API. Detect conflicts and roll back our writes. */
class SettingsTransaction(private val store: SecureSettingsStore) {
    fun apply(before: ProviderSettings, after: ProviderSettings) {
        if (store.read() != before) throw SettingsChangedException()
        if (before == after) return
        val steps = mutableListOf<Pair<String, String?>>()
        // Enable the incoming primary before selecting it; remove the outgoing one last.
        val staged = if (before.primaryComponents != after.primaryComponents) before.enabledComponents + after.primaryComponents else before.enabledComponents
        val stageValue = if (staged == before.enabledComponents) before.enabled else staged.joinToString(":")
        if (stageValue != before.enabled) steps += ProviderSettings.ENABLED to stageValue
        if (before.primary != after.primary) steps += ProviderSettings.PRIMARY to after.primary
        if (before.autofill != after.autofill) steps += ProviderSettings.AUTOFILL to after.autofill
        if (stageValue != after.enabled) steps += ProviderSettings.ENABLED to after.enabled
        data class Write(val key: String, val old: String?, val new: String?)
        val attempted = mutableListOf<Write>()
        var expected = before
        try {
            for ((key, value) in steps) {
                if (store.read() != expected) throw SettingsChangedException()
                attempted += Write(key, expected.value(key), value)
                if (!store.write(key, value)) throw ProviderException(ProviderError.WRITE_REJECTED, key)
                expected = expected.withValue(key, value)
                if (store.read() != expected) throw ProviderException(ProviderError.WRITE_NOT_RETAINED)
            }
        } catch (failure: Exception) {
            var restored = true
            for (write in attempted.asReversed()) {
                try {
                    val current = store.read().value(write.key)
                    if (current == write.new) {
                        if (!store.write(write.key, write.old) || store.read().value(write.key) != write.old) restored = false
                    } else if (current != write.old) {
                        restored = false // Do not overwrite somebody else's concurrent change.
                    }
                } catch (_: Exception) { restored = false }
            }
            throw SettingsWriteException(restored, failure)
        }
    }
}
