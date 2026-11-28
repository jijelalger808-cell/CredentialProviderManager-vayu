package net.extrawdw.apps.credentialprovidermanager

import net.extrawdw.apps.credentialprovidermanager.data.ProviderSettings
import net.extrawdw.apps.credentialprovidermanager.data.RootSettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RootSettingsStoreTest {
    private val pass = "proton.android.pass/proton.android.pass.features.credentials.shared.services.PassCredentialProviderService"

    @Test fun parsesAllThreeKeys() {
        val out = "credential_service=$pass\ncredential_service_primary=$pass\nautofill_service=null\n"
        assertEquals(ProviderSettings(pass, pass, null), RootSettingsStore.parseRead(out))
    }

    @Test fun keepsEmptyValuesAndIgnoresNoise() {
        val out = "warning: something\ncredential_service=\ncredential_service_primary=\r\nautofill_service=credential-provider\n"
        assertEquals(ProviderSettings("", "", "credential-provider"), RootSettingsStore.parseRead(out))
    }

    @Test fun rejectsIncompleteOutput() {
        assertNull(RootSettingsStore.parseRead("credential_service=a\ncredential_service_primary=b\n"))
    }

    @Test fun quotesSingleQuotesAndDollars() {
        assertEquals("'a'\\''b\$c'", RootSettingsStore.shellQuote("a'b\$c"))
    }

    @Test fun buildsWriteCommands() {
        assertEquals("settings --user 0 put secure credential_service 'x/.Y\$Z'",
            RootSettingsStore.writeCommand(0, "credential_service", "x/.Y\$Z"))
        assertEquals("settings --user 10 delete secure autofill_service",
            RootSettingsStore.writeCommand(10, "autofill_service", null))
    }
}
