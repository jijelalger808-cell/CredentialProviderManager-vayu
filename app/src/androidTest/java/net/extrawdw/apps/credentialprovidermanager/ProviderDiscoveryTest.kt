package net.extrawdw.apps.credentialprovidermanager

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.service.credentials.CredentialProviderService
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.extrawdw.apps.credentialprovidermanager.data.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Read-only checks against real providers. Never changes the user's provider settings. */
@RunWith(AndroidJUnit4::class)
class ProviderDiscoveryTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun discoversCredentialServicesUsingTheirActualLabelsAndIcons() {
        val pm = context.packageManager
        val snapshot = ProviderRepository(context).load()
        val expected = pm.queryIntentServices(Intent(CredentialProviderService.SERVICE_INTERFACE),
            PackageManager.ResolveInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
            .mapNotNull { it.serviceInfo }
            .filter { it.permission == Manifest.permission.BIND_CREDENTIAL_PROVIDER_SERVICE }
        val found = snapshot.apps.flatMap { it.credentials }
        assertEquals(expected.map { ComponentName(it.packageName, it.name).flattenToString() }.toSet(), found.map { it.component }.toSet())
        expected.forEach { service ->
            val actual = found.single { it.component == ComponentName(service.packageName, service.name).flattenToString() }
            assertEquals(service.loadLabel(pm).toString().trim(), actual.label)
            assertNotNull("Missing service icon: ${actual.component}", actual.icon)
            assertTrue("Wrong service icon: ${actual.component}",
                service.loadIcon(pm).toBitmap(96, 96).sameAs(actual.icon!!.asAndroidBitmap()))
        }
    }

    @Test fun secureSettingsAreReadWithoutChangingThem() {
        val before = readSettings()
        val snapshot = ProviderRepository(context).load()
        assertEquals(before, snapshot.settings)
        assertEquals(before, readSettings())
        assertEquals(context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED, snapshot.canWrite)
    }

    @Test fun nonExportedCredentialAndAutofillServicesAreIncluded() {
        val pm = context.packageManager
        val snapshot = ProviderRepository(context).load()
        for ((action, permission) in listOf(
            CredentialProviderService.SERVICE_INTERFACE to Manifest.permission.BIND_CREDENTIAL_PROVIDER_SERVICE,
            "android.service.autofill.AutofillService" to Manifest.permission.BIND_AUTOFILL_SERVICE,
        )) {
            val nonExported = pm.queryIntentServices(Intent(action), PackageManager.ResolveInfoFlags.of(0))
                .mapNotNull { it.serviceInfo }.filter { !it.exported && it.permission == permission }
            val actual = snapshot.apps.flatMap { if (action == CredentialProviderService.SERVICE_INTERFACE) it.credentials else it.autofill }
                .map { it.component }.toSet()
            nonExported.forEach {
                assertTrue("AOSP permits non-exported provider ${it.packageName}/${it.name}",
                    ComponentName(it.packageName, it.name).flattenToString() in actual)
            }
        }
    }

    private fun readSettings() = ProviderSettings(
        Settings.Secure.getString(context.contentResolver, ProviderSettings.ENABLED),
        Settings.Secure.getString(context.contentResolver, ProviderSettings.PRIMARY),
        Settings.Secure.getString(context.contentResolver, ProviderSettings.AUTOFILL),
    )
}

