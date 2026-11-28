package net.extrawdw.apps.credentialprovidermanager.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Process
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import android.service.autofill.AutofillService
import android.service.credentials.CredentialProviderService
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import org.xmlpull.v1.XmlPullParser
import net.extrawdw.apps.credentialprovidermanager.R

// These Settings keys and the system-provider action are hidden constants, not hidden API calls.
private const val SYSTEM_CREDENTIAL_ACTION = "android.service.credentials.system.CredentialProviderService"
private const val SYSTEM_CREDENTIAL_PERMISSION = "android.permission.PROVIDE_DEFAULT_ENABLED_CREDENTIAL_SERVICE"

data class ProviderService(
    val component: String,
    val label: String,
    val icon: ImageBitmap?,
    val capabilities: List<String> = emptyList(),
) {
    val packageName get() = ComponentNames.packageName(component)
}

data class ProviderApp(
    val packageName: String,
    val credentials: List<ProviderService>,
    val autofill: List<ProviderService>,
) {
    // Deliberately prefer CredentialProviderService branding, as requested, even for combined apps.
    val branding get() = credentials.firstOrNull() ?: autofill.first()
    val credentialComponents get() = credentials.map { it.component }.toSet()
}

/** How this app is able to change Settings.Secure. ROOT works without ADB or a test-only APK. */
enum class AccessMode { ROOT, PERMISSION, NONE }

data class ProviderSnapshot(
    val apps: List<ProviderApp> = emptyList(),
    val systemProviders: List<ProviderService> = emptyList(),
    val settings: ProviderSettings? = null,
    val canWrite: Boolean = false,
    val autofillRestricted: Boolean = false,
    val credentialAutofill: String? = null,
    val credentialFeature: Boolean = true,
    val error: String? = null,
    val access: AccessMode = AccessMode.NONE,
) {
    val preferred: ProviderApp? get() {
        val saved = settings ?: return null
        val autofill = saved.autofill?.let(ComponentNames::canonical)
        return apps.find { app -> app.autofill.any { it.component == autofill } }
            ?: apps.find { it.credentialComponents.intersect(saved.primaryComponents).isNotEmpty() }
    }
    val unknownComponents: Set<String> get() {
        val saved = settings ?: return emptySet()
        val known = apps.flatMap { it.credentialComponents }.toSet()
        return (saved.enabledComponents + saved.primaryComponents) - known
    }
}

class ProviderRepository(private val context: Context) {
    private val pm = context.packageManager
    private val resolver = context.contentResolver
    private val directStore = object : SecureSettingsStore {
        override fun read() = ProviderSettings(
            Settings.Secure.getString(resolver, ProviderSettings.ENABLED),
            Settings.Secure.getString(resolver, ProviderSettings.PRIMARY),
            Settings.Secure.getString(resolver, ProviderSettings.AUTOFILL),
        )
        override fun write(key: String, value: String?) = Settings.Secure.putString(resolver, key, value)
    }
    // AOSP UserHandle.getUserId(uid) is uid / PER_USER_RANGE (100000); that helper is hidden.
    private val rootStore = RootSettingsStore(Process.myUid() / 100_000)
    @Volatile private var rootGranted = false

    private fun storeFor(access: AccessMode): SecureSettingsStore =
        if (access == AccessMode.ROOT) rootStore else directStore

    /**
     * Root is probed only when [probe] is true (first launch and explicit refresh), so a denied or
     * pending Magisk prompt is not re-triggered by every background refresh. Once granted it is cached.
     */
    private fun hasRoot(probe: Boolean): Boolean {
        if (rootGranted) return true
        if (probe) rootGranted = RootShell.isAvailable()
        return rootGranted
    }

    fun load(probeRoot: Boolean = false): ProviderSnapshot {
        val permission = context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED
        val access = when {
            hasRoot(probeRoot) -> AccessMode.ROOT
            permission -> AccessMode.PERMISSION
            else -> AccessMode.NONE
        }
        val canWrite = access != AccessMode.NONE
        val settings = runCatching { storeFor(access).read() }
        if (access == AccessMode.ROOT && settings.isFailure) rootGranted = false // re-probe on the next explicit refresh
        val credentials = query(CredentialProviderService.SERVICE_INTERFACE, Manifest.permission.BIND_CREDENTIAL_PROVIDER_SERVICE)
        val autofill = query(AutofillService.SERVICE_INTERFACE, Manifest.permission.BIND_AUTOFILL_SERVICE)
        val system = query(SYSTEM_CREDENTIAL_ACTION, Manifest.permission.BIND_CREDENTIAL_PROVIDER_SERVICE)
            .filter { isSystem(it) && pm.checkPermission(SYSTEM_CREDENTIAL_PERMISSION, it.packageName) == PackageManager.PERMISSION_GRANTED }
        val bridge = credentialAutofill(autofill)
        val userCredentials = credentials.map { describe(it, credential = true) }
        val userAutofill = autofill.map { describe(it, credential = false) }
        val apps = (userCredentials.map { it.packageName } + userAutofill.map { it.packageName }).distinct()
            .map { pkg -> ProviderApp(pkg, userCredentials.filter { it.packageName == pkg }, userAutofill.filter { it.packageName == pkg }) }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.branding.label })
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            Log.d("ProviderDiscovery", "Credential services: ${userCredentials.joinToString { it.component }}")
            Log.d("ProviderDiscovery", "Autofill services: ${userAutofill.joinToString { it.component }}")
        }
        return ProviderSnapshot(
            apps = apps,
            systemProviders = system.map { describe(it, credential = true) },
            settings = settings.getOrNull(),
            canWrite = canWrite,
            autofillRestricted = context.getSystemService(UserManager::class.java).hasUserRestriction(UserManager.DISALLOW_AUTOFILL),
            credentialAutofill = bridge,
            credentialFeature = pm.hasSystemFeature(PackageManager.FEATURE_CREDENTIALS),
            error = settings.exceptionOrNull()?.let { context.getString(R.string.read_access_blocked) },
            access = access,
        )
    }

    fun selectPreferred(expected: ProviderSettings, packageName: String?) {
        val fresh = editable(expected)
        val app = packageName?.let { pkg -> fresh.apps.find { it.packageName == pkg } ?: throw ProviderException(ProviderError.PROVIDER_UNAVAILABLE) }
        if (fresh.autofillRestricted) throw ProviderException(ProviderError.AUTOFILL_RESTRICTED)
        val credentials = app?.credentialComponents.orEmpty()
        val autofill = app?.autofill?.find { it.component == expected.autofill?.let(ComponentNames::canonical) }
            ?: app?.autofill?.firstOrNull()
        val autofillValue = autofill?.component ?: if (credentials.isNotEmpty()) {
            // Newer AOSP uses the configured credential-autofill bridge. Older builds use a sentinel.
            fresh.credentialAutofill ?: ProviderSettings.CREDENTIAL_ONLY
        } else null
        SettingsTransaction(storeFor(fresh.access)).apply(expected, ProviderChanges.preferred(expected, credentials, autofillValue))
    }

    fun toggle(expected: ProviderSettings, packageName: String, enabled: Boolean) {
        val fresh = editable(expected)
        val app = fresh.apps.find { it.packageName == packageName } ?: throw ProviderException(ProviderError.PROVIDER_UNAVAILABLE)
        SettingsTransaction(storeFor(fresh.access)).apply(expected, ProviderChanges.toggle(expected, app.credentialComponents, enabled))
    }

    fun selectAutofill(expected: ProviderSettings, component: String?) {
        val fresh = editable(expected)
        if (fresh.autofillRestricted) throw ProviderException(ProviderError.AUTOFILL_RESTRICTED)
        if (component != null && fresh.apps.none { app -> app.autofill.any { it.component == component } }) {
            throw ProviderException(ProviderError.AUTOFILL_UNAVAILABLE)
        }
        SettingsTransaction(storeFor(fresh.access)).apply(expected, expected.copy(autofill = component))
    }

    private fun editable(expected: ProviderSettings): ProviderSnapshot {
        val fresh = load()
        if (!fresh.canWrite) throw ProviderException(ProviderError.PERMISSION_REQUIRED)
        if (!fresh.credentialFeature) throw ProviderException(ProviderError.CREDENTIAL_UNSUPPORTED)
        if (fresh.settings != expected) throw SettingsChangedException()
        return fresh
    }

    // PackageManager filters disabled components. Do not require exported=true: Android can bind
    // non-exported services (for example 1Password); AOSP validates the binding permission.
    private fun query(action: String, permission: String): List<ServiceInfo> = pm.queryIntentServices(
        Intent(action), PackageManager.ResolveInfoFlags.of(PackageManager.GET_META_DATA.toLong()),
    ).mapNotNull { it.serviceInfo }
        .filter { (it.permission == permission || (permission == Manifest.permission.BIND_AUTOFILL_SERVICE && it.permission == "android.permission.BIND_AUTOFILL")) }
        .distinctBy { ComponentName(it.packageName, it.name) }
        .sortedBy { ComponentName(it.packageName, it.name).flattenToString() }

    private fun isSystem(service: ServiceInfo) = service.applicationInfo.flags and
        (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0

    @SuppressLint("DiscouragedApi")
    private fun credentialAutofill(autofill: List<ServiceInfo>): String? = runCatching {
        val id = context.resources.getIdentifier("config_defaultCredentialManagerAutofillService", "string", "android")
        if (id == 0) return@runCatching null
        val configured = ComponentName.unflattenFromString(context.resources.getString(id)) ?: return@runCatching null
        autofill.firstOrNull { ComponentName(it.packageName, it.name) == configured && isSystem(it) }
            ?.let { configured.flattenToString() }
    }.getOrNull()

    private fun describe(service: ServiceInfo, credential: Boolean): ProviderService {
        val component = ComponentName(service.packageName, service.name).flattenToString()
        // ServiceInfo honors service-level resources and performs Android's application fallback.
        val label = runCatching { service.loadLabel(pm).toString().trim() }.getOrNull()
            ?.takeIf { it.isNotEmpty() } ?: service.packageName
        val icon = runCatching { service.loadIcon(pm).toBitmap(96, 96).asImageBitmap() }.getOrNull()
        return ProviderService(component, label, icon, if (credential) capabilities(service) else emptyList())
    }

    private fun capabilities(service: ServiceInfo): List<String> = runCatching {
        val values = mutableListOf<String>()
        service.loadXmlMetaData(pm, "android.credentials.provider")?.use { xml ->
            val resources = pm.getResourcesForApplication(service.applicationInfo)
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType == XmlPullParser.START_TAG && xml.name == "capability") {
                    val ns = "http://schemas.android.com/apk/res/android"
                    val attributeNs = if (xml.getAttributeValue(null, "name") != null) null else ns
                    val id = xml.getAttributeResourceValue(attributeNs, "name", 0)
                    val name = if (id != 0) resources.getString(id) else xml.getAttributeValue(attributeNs, "name")
                    when (name) {
                        "android.credentials.TYPE_PASSWORD_CREDENTIAL" -> values += context.getString(R.string.capability_passwords)
                        "androidx.credentials.TYPE_PUBLIC_KEY_CREDENTIAL" -> values += context.getString(R.string.capability_passkeys)
                        null -> Unit
                        else -> values += context.getString(R.string.capability_other)
                    }
                }
            }
        }
        values.distinct()
    }.getOrDefault(emptyList())
}
