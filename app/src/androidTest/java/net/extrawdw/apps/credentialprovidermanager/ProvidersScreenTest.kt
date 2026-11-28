package net.extrawdw.apps.credentialprovidermanager

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.extrawdw.apps.credentialprovidermanager.data.*
import net.extrawdw.apps.credentialprovidermanager.ui.ProvidersScreen
import net.extrawdw.apps.credentialprovidermanager.ui.theme.CredentialProviderManagerTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProvidersScreenTest {
    @get:Rule val compose = createComposeRule()
    private fun text(id: Int, vararg args: Any) =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *args)
    private val saved = ProviderSettings("one/one.Credential", "one/one.Credential", "one/one.Fill")
    private val apps = listOf(
        ProviderApp("one", listOf(ProviderService("one/one.Credential", "Credential service label", null)),
            listOf(ProviderService("one/one.Fill", "Different autofill label", null))),
        ProviderApp("two", listOf(ProviderService("two/two.Credential", "Second vault", null)), emptyList()),
    )
    private fun show(canWrite: Boolean = true, onPreferred: (ProviderSettings, String?) -> Unit = { _, _ -> },
        onToggle: (ProviderSettings, String, Boolean) -> Unit = { _, _, _ -> }) {
        compose.setContent {
            CredentialProviderManagerTheme {
                ProvidersScreen(ProvidersUiState(snapshot = ProviderSnapshot(apps = apps, settings = saved, canWrite = canWrite), loading = false),
                    {}, onPreferred, onToggle, { _, _ -> }, {})
            }
        }
    }

    @Test fun preferredUsesCredentialServiceBranding() {
        show()
        compose.onAllNodesWithText("Credential service label").onFirst().assertIsDisplayed()
    }

    @Test fun missingPermissionShowsSetupAndDisablesProviderChanges() {
        show(canWrite = false)
        compose.onNodeWithText(text(R.string.set_up_access)).assertIsDisplayed().performClick()
        compose.onNodeWithText(text(R.string.copy_command)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.close)).performClick()
        compose.onAllNodesWithText("Credential service label").onFirst().assertIsNotEnabled()
    }

    @Test fun preferredCannotBeDisabledByItsSwitch() {
        show()
        compose.onNode(isToggleable() and hasText(text(R.string.preferred_always_enabled)))
            .performScrollTo().assertIsNotEnabled().assertIsOn()
    }

    @Test fun enablingAdditionalProviderRequiresConsentAndUsesCapturedState() {
        var result: Triple<ProviderSettings, String, Boolean>? = null
        show(onToggle = { before, pkg, enabled -> result = Triple(before, pkg, enabled) })
        compose.onNode(isToggleable() and hasText("Second vault")).performScrollTo().performClick()
        compose.onNodeWithText(text(R.string.enable_provider_title, "Second vault")).assertIsDisplayed()
        assertNull(result)
        compose.onNodeWithText(text(R.string.confirm)).performClick()
        assertEquals(Triple(saved, "two", true), result)
    }

    @Test fun selectingNoneRequiresConsentBeforeClearingProviders() {
        var result: Pair<ProviderSettings, String?>? = null
        show(onPreferred = { before, pkg -> result = before to pkg })
        compose.onAllNodesWithText("Credential service label").onFirst().performClick()
        compose.onNodeWithText(text(R.string.none)).performClick()
        compose.onNodeWithText(text(R.string.disable_all_title)).assertIsDisplayed()
        assertNull(result)
        compose.onNodeWithText(text(R.string.confirm)).performClick()
        assertEquals(saved to null, result)
    }
}

