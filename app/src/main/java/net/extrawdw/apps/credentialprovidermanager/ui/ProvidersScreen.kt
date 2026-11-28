package net.extrawdw.apps.credentialprovidermanager.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Process
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import net.extrawdw.apps.credentialprovidermanager.ProvidersUiState
import net.extrawdw.apps.credentialprovidermanager.R
import net.extrawdw.apps.credentialprovidermanager.data.*

private data class Confirmation(val title: String, val body: String, val accept: () -> Unit)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProvidersScreen(
    state: ProvidersUiState,
    refresh: () -> Unit,
    preferred: (ProviderSettings, String?) -> Unit,
    toggle: (ProviderSettings, String, Boolean) -> Unit,
    autofill: (ProviderSettings, String?) -> Unit,
    dismissMessage: () -> Unit,
) {
    val context = LocalContext.current
    val layoutDirection = LocalLayoutDirection.current
    val resources = LocalResources.current
    val snapshot = state.snapshot
    val saved = snapshot.settings
    val editable = snapshot.canWrite && saved != null && snapshot.credentialFeature && !state.busy
    var showPreferred by rememberSaveable { mutableStateOf(false) }
    var showAutofill by rememberSaveable { mutableStateOf(false) }
    var showDetails by rememberSaveable { mutableStateOf(false) }
    var showAccess by rememberSaveable { mutableStateOf(false) }
    var confirmation by remember { mutableStateOf<Confirmation?>(null) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it, duration = SnackbarDuration.Long); dismissMessage() }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.fillMaxHeight().widthIn(max = 760.dp).fillMaxWidth()
                    .consumeWindowInsets(padding),
                // Pad items, not the viewport, so scrolling can continue behind the system bars.
                contentPadding = PaddingValues(
                    start = padding.calculateStartPadding(layoutDirection) + 20.dp,
                    top = padding.calculateTopPadding() + 12.dp,
                    end = padding.calculateEndPadding(layoutDirection) + 20.dp,
                    bottom = padding.calculateBottomPadding() + 32.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge)
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.screen_intro),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (state.loading || state.busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                item {
                    if (snapshot.canWrite) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("●", color = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.permission_granted), style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.weight(1f))
                            TextButton(onClick = { showAccess = true }) { Text(stringResource(R.string.details)) }
                        }
                    } else {
                        ElevatedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(stringResource(R.string.allow_changes), style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(R.string.permission_setup_description))
                                Button(onClick = { showAccess = true }) { Text(stringResource(R.string.set_up_access)) }
                            }
                        }
                    }
                }
                snapshot.error?.let { item { Notice(it) } }
                if (!snapshot.credentialFeature) item { Notice(stringResource(R.string.credential_feature_unavailable)) }
                if (snapshot.autofillRestricted) item { Notice(stringResource(R.string.autofill_restricted)) }
                item {
                    SectionLabel(stringResource(R.string.preferred_service_section))
                    Spacer(Modifier.height(8.dp))
                    Card(
                        onClick = { showPreferred = true },
                        enabled = editable && !snapshot.autofillRestricted,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                            snapshot.preferred?.branding?.let { ServiceIcon(it); Spacer(Modifier.width(16.dp)) }
                            Column(Modifier.weight(1f)) {
                                Text(snapshot.preferred?.branding?.label ?: if (saved == null) stringResource(R.string.selection_unavailable) else if (saved.hasPreferred) stringResource(R.string.custom_configuration) else stringResource(R.string.none),
                                    style = MaterialTheme.typography.titleLarge)
                            }
                            Text(stringResource(R.string.change), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                item {
                    SectionLabel(stringResource(R.string.other_services))
                    Spacer(Modifier.height(4.dp))
                    Text(if (saved?.hasPreferred == true) stringResource(R.string.other_services_description)
                        else stringResource(R.string.choose_preferred_description),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val others = snapshot.apps.filter { it.credentials.isNotEmpty() }
                if (!state.loading && others.isEmpty()) item { Notice(stringResource(R.string.no_providers)) }
                items(others, key = { it.packageName }) { app ->
                    val primary = saved?.primaryComponents.orEmpty().intersect(app.credentialComponents).isNotEmpty()
                    val enabledCount = saved?.enabledComponents.orEmpty().intersect(app.credentialComponents).size
                    val enabled = enabledCount > 0
                    val active = editable && saved?.hasPreferred == true && !primary
                    val change: (Boolean) -> Unit = { turnOn ->
                        if (saved != null) {
                            if (turnOn) confirmation = Confirmation(
                                resources.getString(R.string.enable_provider_title, app.branding.label),
                                resources.getString(R.string.enable_provider_message),
                            ) { toggle(saved, app.packageName, true) }
                            else toggle(saved, app.packageName, false)
                        }
                    }
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                        Column(Modifier.fillMaxWidth().toggleable(enabled, enabled = active, role = Role.Switch, onValueChange = change)
                            .padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ServiceIcon(app.branding)
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(app.branding.label, style = MaterialTheme.typography.titleMedium)
                                    Text(when {
                                        primary -> stringResource(R.string.preferred_always_enabled)
                                        enabledCount in 1 until app.credentials.size -> stringResource(R.string.some_services_enabled)
                                        else -> app.credentials.flatMap { it.capabilities }.distinct().joinToString(" · ").ifBlank { resources.getString(R.string.credential_service) }
                                    }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Switch(checked = enabled || primary, onCheckedChange = null, enabled = active)
                            }
                            if (app.credentials.size > 1) {
                                app.credentials.forEach { service ->
                                    Spacer(Modifier.height(12.dp))
                                    ServiceRow(service, subtitle = service.component.substringAfter('/'))
                                }
                            }
                        }
                    }
                }
                if (snapshot.systemProviders.isNotEmpty()) {
                    item { SectionLabel(stringResource(R.string.managed_by_android)) }
                    items(snapshot.systemProviders, key = { "system:${it.component}" }) {
                        ServiceRow(it, stringResource(R.string.system_provider_description))
                    }
                }
                item {
                    SectionLabel(stringResource(R.string.autofill_section))
                    Spacer(Modifier.height(8.dp))
                    val current = snapshot.apps.flatMap { it.autofill }.find { it.component == saved?.autofill?.let(ComponentNames::canonical) }
                    OutlinedCard(onClick = { showAutofill = true }, enabled = editable && !snapshot.autofillRestricted) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (current != null) { ServiceIcon(current); Spacer(Modifier.width(14.dp)) }
                            Column(Modifier.weight(1f)) {
                                Text(current?.label ?: when (saved?.autofill) {
                                    null, "" -> stringResource(R.string.none)
                                    ProviderSettings.CREDENTIAL_ONLY -> stringResource(R.string.credential_only)
                                    else -> stringResource(R.string.custom_autofill)
                                }, style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(R.string.autofill_service), style = MaterialTheme.typography.bodySmall)
                            }
                            Text(stringResource(R.string.change), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.autofill_override_description),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (snapshot.unknownComponents.isNotEmpty()) item {
                    Notice(stringResource(R.string.unknown_providers))
                }
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { showDetails = !showDetails }) { Text(if (showDetails) stringResource(R.string.hide_configuration) else stringResource(R.string.view_configuration)) }
                        TextButton(onClick = refresh, enabled = !state.busy && !state.loading) { Text(stringResource(R.string.refresh)) }
                    }
                    if (showDetails) Configuration(snapshot)
                    TextButton(onClick = { openSettings(context) }) { Text(stringResource(R.string.open_system_credential_settings)) }
                }
            }
            // Keep status icons legible as list content scrolls underneath them.
            Spacer(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .windowInsetsTopHeight(WindowInsets.safeDrawing)
                    .background(Brush.verticalGradient(listOf(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.background.copy(alpha = 0.8f),
                    ))),
            )
        }
    }

    if (showAccess) AccessDialog(onDismiss = { showAccess = false }, refresh = refresh)
    if (showPreferred) {
        ProviderPicker(stringResource(R.string.preferred_service), { showPreferred = false }) {
            item {
                PickerOption(stringResource(R.string.none), stringResource(R.string.none_description), saved?.hasPreferred == false) {
                    showPreferred = false
                    if (saved != null) confirmation = Confirmation(resources.getString(R.string.disable_all_title),
                        resources.getString(R.string.disable_all_message)) {
                        preferred(saved, null)
                    }
                }
            }
            items(snapshot.apps.filter { app -> app.autofill.none { it.component == snapshot.credentialAutofill } || app.credentials.isNotEmpty() }, key = { it.packageName }) { app ->
                PickerOption(app.branding.label, app.packageName, snapshot.preferred?.packageName == app.packageName, app.branding,
                    additional = app.credentials.drop(1)) {
                    showPreferred = false
                    if (saved != null) confirmation = Confirmation(resources.getString(R.string.prefer_provider_title, app.branding.label),
                        resources.getString(if (app.autofill.isNotEmpty()) R.string.prefer_provider_autofill_message else R.string.prefer_provider_message)) {
                        preferred(saved, app.packageName)
                    }
                }
            }
        }
    }
    if (showAutofill) {
        ProviderPicker(stringResource(R.string.autofill_service), { showAutofill = false }) {
            item {
                PickerOption(stringResource(R.string.none), stringResource(R.string.none_autofill_description), saved?.autofill.isNullOrEmpty()) {
                    showAutofill = false
                    if (saved != null) autofill(saved, null)
                }
            }
            items(snapshot.apps.flatMap { it.autofill }, key = { it.component }) { service ->
                PickerOption(service.label, service.component, service.component == saved?.autofill?.let(ComponentNames::canonical), service) {
                    showAutofill = false
                    if (saved != null) confirmation = Confirmation(resources.getString(R.string.use_autofill_title, service.label),
                        resources.getString(R.string.use_autofill_message)) { autofill(saved, service.component) }
                }
            }
        }
    }
    confirmation?.let { pending ->
        AlertDialog(onDismissRequest = { confirmation = null }, title = { Text(pending.title) }, text = { Text(pending.body) },
            confirmButton = { TextButton(onClick = { confirmation = null; pending.accept() }, enabled = editable) { Text(stringResource(R.string.confirm)) } },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text(stringResource(R.string.cancel)) } })
    }
}

@Composable
private fun SectionLabel(text: String) = Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)

@Composable
private fun Notice(text: String) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(16.dp)) {
        Text(text, Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ServiceIcon(service: ProviderService) {
    val bitmap = service.icon
    if (bitmap != null) Image(bitmap, contentDescription = null, modifier = Modifier.size(40.dp))
    else Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { Text(service.label.take(1)) }
    }
}

@Composable
private fun ServiceRow(service: ProviderService, subtitle: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        ServiceIcon(service)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(service.label, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ProviderPicker(title: String, dismiss: () -> Unit, items: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) },
        text = { LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp), content = items) },
        confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } })
}

@Composable
private fun PickerOption(label: String, subtitle: String, selected: Boolean, service: ProviderService? = null,
    additional: List<ProviderService> = emptyList(), onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected, onClick = null)
            Spacer(Modifier.width(8.dp))
            if (service != null) { ServiceIcon(service); Spacer(Modifier.width(12.dp)) }
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall)
            }
        }
        additional.forEach { Spacer(Modifier.height(8.dp)); ServiceRow(it, it.component) }
    }
}

@Composable
private fun AccessDialog(onDismiss: () -> Unit, refresh: () -> Unit) {
    val context = LocalContext.current
    // AOSP UserHandle.getUserId(uid) uses uid / PER_USER_RANGE (100000); that helper is hidden.
    val userId = Process.myUid() / 100_000
    val userOption = if (userId == 0) "" else " --user $userId"
    val command = "adb shell pm grant$userOption ${context.packageName} android.permission.WRITE_SECURE_SETTINGS"
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.permission_name)) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.adb_instructions))
            SelectionContainer { Text(command, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
            TextButton(onClick = { copy(context, command) }) { Text(stringResource(R.string.copy_command)) }
        }
    }, confirmButton = { TextButton(onClick = { refresh(); onDismiss() }) { Text(stringResource(R.string.check_access)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } })
}

@Composable
private fun Configuration(snapshot: ProviderSnapshot) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val text = buildString {
        ProviderSettings.KEYS.forEach { key -> appendLine("$key\n${snapshot.settings?.value(key) ?: resources.getString(R.string.not_set)}\n") }
        appendLine(resources.getString(R.string.discovered_services))
        snapshot.apps.forEach { app ->
            (app.credentials + app.autofill).forEach { appendLine("${it.label}\n${it.component}") }
        }
    }.trim()
    SelectionContainer { Text(text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
    TextButton(onClick = { copy(context, text) }) { Text(stringResource(R.string.copy_configuration)) }
}

private fun copy(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(context.getString(R.string.clipboard_label), text))
}

private fun openSettings(context: Context) {
    val intents = listOf(
        Intent().setClassName(
            "com.android.settings",
            "com.android.settings.applications.credentials.CredentialsPickerActivity",
        ),
        Intent("android.settings.CREDENTIAL_PROVIDER"),
        Intent(Settings.ACTION_SETTINGS),
    )
    for (intent in intents) {
        try { context.startActivity(intent); return } catch (_: android.content.ActivityNotFoundException) {
        } catch (_: SecurityException) { }
    }
    Toast.makeText(context, context.getString(R.string.settings_unavailable), Toast.LENGTH_SHORT).show()
}
