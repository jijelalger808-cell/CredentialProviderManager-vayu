package net.extrawdw.apps.credentialprovidermanager

import net.extrawdw.apps.credentialprovidermanager.data.*
import org.junit.Assert.*
import org.junit.Test

class ProviderSettingsTest {
    private val initial = ProviderSettings("old/old.C:other/other.C:missing/.C", "old/old.C", "old/old.Fill")

    @Test fun shortComponentsAreCanonicalizedAndDeduplicated() {
        assertEquals(setOf("one/one.Service", "two/two.Service", "unknown"),
            ComponentNames.parse(":one/.Service:one/one.Service::two/two.Service:unknown:"))
        assertEquals(emptySet<String>(), ComponentNames.parse(null))
    }

    @Test fun preferredReplacesOldPrimaryAndPreservesAdditionalAndUnknownProviders() {
        val next = ProviderChanges.preferred(initial, setOf("new/.One", "new/.Two"), "new/new.Fill")
        assertEquals(setOf("other/other.C", "missing/missing.C", "new/new.One", "new/new.Two"), next.enabledComponents)
        assertEquals(setOf("new/new.One", "new/new.Two"), next.primaryComponents)
        assertEquals("new/new.Fill", next.autofill)
    }

    @Test fun selectingAnExistingAdditionalProviderKeepsItEnabled() {
        val next = ProviderChanges.preferred(initial, setOf("other/.C"), "other/other.Fill")
        assertEquals(setOf("other/other.C", "missing/missing.C"), next.enabledComponents)
    }

    @Test fun selectingNoneClearsAllThreeSettings() {
        assertEquals(ProviderSettings("", "", null), ProviderChanges.preferred(initial, emptySet(), null))
    }

    @Test fun autofillOnlyPreferredKeepsAdditionalCredentials() {
        val next = ProviderChanges.preferred(initial, emptySet(), "fill/fill.Service")
        assertEquals(setOf("other/other.C", "missing/missing.C"), next.enabledComponents)
        assertTrue(next.primaryComponents.isEmpty())
        assertEquals("fill/fill.Service", next.autofill)
    }

    @Test fun credentialOnlyPreferredKeepsAospPlaceholder() {
        val next = ProviderChanges.preferred(initial, setOf("new/.C"), ProviderSettings.CREDENTIAL_ONLY)
        assertEquals("credential-provider", next.autofill)
    }

    @Test fun toggleDoesNotChangePrimaryOrAutofill() {
        val next = ProviderChanges.toggle(initial, setOf("new/.C", "new/.Other"), true)
        assertEquals(initial.primary, next.primary)
        assertEquals(initial.autofill, next.autofill)
        assertTrue(next.enabledComponents.containsAll(setOf("new/new.C", "new/new.Other", "missing/missing.C")))
    }

    @Test fun disableRemovesAllComponentsInTargetAppOnly() {
        val enabled = ProviderChanges.toggle(initial, setOf("new/.C", "new/.Other"), true)
        val next = ProviderChanges.toggle(enabled, setOf("new/.C", "new/.Other"), false)
        assertEquals(initial.enabledComponents, next.enabledComponents)
    }

    @Test fun preferredCannotBeDisabledAsAnAdditionalProvider() {
        val error = assertThrows(ProviderException::class.java) { ProviderChanges.toggle(initial, setOf("old/.C"), false) }
        assertEquals(ProviderError.PRIMARY_CANNOT_DISABLE, error.error)
    }

    @Test fun enablingAdditionalRequiresPreferredSelection() {
        val error = assertThrows(ProviderException::class.java) {
            ProviderChanges.toggle(ProviderSettings(null, null, null), setOf("new/.C"), true)
        }
        assertEquals(ProviderError.PREFERRED_REQUIRED, error.error)
    }

    @Test fun providerLimitCountsPackagesRatherThanComponents() {
        val five = ProviderSettings("a/.C:b/.C:c/.C:d/.C:e/.C", "a/.C", "a/.F")
        val error = assertThrows(ProviderException::class.java) { ProviderChanges.toggle(five, setOf("f/.C"), true) }
        assertEquals(ProviderError.TOO_MANY_PROVIDERS, error.error)
        assertTrue(ProviderChanges.toggle(five, setOf("e/.C", "e/.D"), true).enabledComponents.contains("e/e.D"))
    }

    @Test fun replacementKeepsPrimaryEnabledAtEveryWrite() {
        val store = MemoryStore(initial)
        val next = ProviderChanges.preferred(initial, setOf("new/.C"), "new/new.Fill")
        SettingsTransaction(store).apply(initial, next)
        assertEquals(next, store.current)
        store.history.forEach { assertTrue(it.enabledComponents.containsAll(it.primaryComponents)) }
    }

    @Test fun noOpDoesNotWrite() {
        val store = MemoryStore(initial)
        SettingsTransaction(store).apply(initial, initial)
        assertTrue(store.history.isEmpty())
    }

    @Test fun staleSnapshotDoesNotWrite() {
        val store = MemoryStore(initial.copy(autofill = "external/.F"))
        assertThrows(SettingsChangedException::class.java) {
            SettingsTransaction(store).apply(initial, initial.copy(autofill = null))
        }
        assertTrue(store.history.isEmpty())
    }

    @Test fun independentAutofillDoesNotRepairOrRewriteCredentialValues() {
        val before = ProviderSettings("unrelated/.C", "unavailable/.C", "old/.F")
        val store = MemoryStore(before)
        SettingsTransaction(store).apply(before, before.copy(autofill = null))
        assertEquals(listOf(ProviderSettings.AUTOFILL), store.keys)
        assertEquals(before.enabled, store.current.enabled)
        assertEquals(before.primary, store.current.primary)
    }

    @Test fun rejectedWriteRestoresExactOriginalStrings() {
        val store = MemoryStore(initial, failOnWrite = 3)
        val next = ProviderChanges.preferred(initial, setOf("new/.C"), "new/.Fill")
        val error = assertThrows(SettingsWriteException::class.java) { SettingsTransaction(store).apply(initial, next) }
        assertEquals(initial, store.current)
        assertTrue(error.restored)
        val failure = error.cause as ProviderException
        assertEquals(ProviderError.WRITE_REJECTED, failure.error)
        assertEquals(ProviderSettings.AUTOFILL, failure.setting)
    }

    @Test fun exceptionAfterWriteStillRollsBackThatWrite() {
        val store = MemoryStore(initial, failOnWrite = 2, writeThenThrow = true)
        assertThrows(SettingsWriteException::class.java) {
            SettingsTransaction(store).apply(initial, ProviderChanges.preferred(initial, setOf("new/.C"), "new/.F"))
        }
        assertEquals(initial, store.current)
    }

    @Test fun failedRollbackIsReported() {
        val store = MemoryStore(initial, failOnWrite = 3, failFromThenOn = true)
        val error = assertThrows(SettingsWriteException::class.java) {
            SettingsTransaction(store).apply(initial, ProviderChanges.preferred(initial, setOf("new/.C"), "new/.F"))
        }
        assertFalse(error.restored)
    }

    @Test fun externalChangeToOurKeyIsNeverOverwrittenByRollback() {
        val store = MemoryStore(initial)
        store.afterWrite = { count -> if (count == 2) store.current = store.current.copy(primary = "external/.C") }
        val error = assertThrows(SettingsWriteException::class.java) {
            SettingsTransaction(store).apply(initial, ProviderChanges.preferred(initial, setOf("new/.C"), "new/.F"))
        }
        assertEquals("external/.C", store.current.primary)
        assertFalse(error.restored)
    }

    @Test fun externalAutofillChangeIsPreservedDuringCredentialRollback() {
        val store = MemoryStore(initial)
        store.afterWrite = { count -> if (count == 1) store.current = store.current.copy(autofill = "external/.F") }
        assertThrows(SettingsWriteException::class.java) {
            SettingsTransaction(store).apply(initial, ProviderChanges.preferred(initial, setOf("new/.C"), "new/.F"))
        }
        assertEquals("external/.F", store.current.autofill)
        assertEquals(initial.enabled, store.current.enabled)
    }

    private class MemoryStore(
        var current: ProviderSettings,
        val failOnWrite: Int = -1,
        val writeThenThrow: Boolean = false,
        val failFromThenOn: Boolean = false,
    ) : SecureSettingsStore {
        var writes = 0
        val history = mutableListOf<ProviderSettings>()
        val keys = mutableListOf<String>()
        var afterWrite: (Int) -> Unit = {}
        override fun read() = current
        override fun write(key: String, value: String?): Boolean {
            writes++
            val fails = writes == failOnWrite || (failFromThenOn && failOnWrite > 0 && writes >= failOnWrite)
            if (fails && !writeThenThrow) return false
            current = current.withValue(key, value)
            history += current
            keys += key
            afterWrite(writes)
            if (fails) throw SecurityException("Permission revoked")
            return true
        }
    }
}
