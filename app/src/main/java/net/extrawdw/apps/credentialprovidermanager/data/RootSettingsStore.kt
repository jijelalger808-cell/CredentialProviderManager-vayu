package net.extrawdw.apps.credentialprovidermanager.data

import java.io.IOException

/**
 * [SecureSettingsStore] backed by the `settings` command run through `su`.
 *
 * It needs neither WRITE_SECURE_SETTINGS nor a `testOnly` APK: the command runs as root and both
 * reads and writes go through the normal SettingsProvider, so the system observers
 * (CredentialManagerService, autofill) are notified exactly as if Settings had made the change.
 */
internal class RootSettingsStore(private val userId: Int) : SecureSettingsStore {

    override fun read(): ProviderSettings {
        val result = RootShell.run(readScript(userId))
        if (!result.ok) throw IOException("Root read failed (exit ${result.exitCode}): ${result.output.take(200)}")
        return parseRead(result.output) ?: throw IOException("Unexpected root output: ${result.output.take(200)}")
    }

    override fun write(key: String, value: String?): Boolean =
        RootShell.run(writeCommand(userId, key, value)).ok

    companion object {
        /** Wraps [value] in single quotes so the shell sees it as one literal word. */
        fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

        fun readScript(userId: Int): String = ProviderSettings.KEYS.joinToString("; ") { key ->
            "v=\$(settings --user $userId get secure $key) || exit 3; echo \"$key=\$v\""
        }

        fun writeCommand(userId: Int, key: String, value: String?): String {
            require(key in ProviderSettings.KEYS) { "Unknown setting: $key" }
            return if (value == null) "settings --user $userId delete secure $key"
            else "settings --user $userId put secure $key ${shellQuote(value)}"
        }

        /** Parses the output of [readScript]; returns null unless all three keys are present. */
        fun parseRead(output: String): ProviderSettings? {
            val values = HashMap<String, String>()
            output.lineSequence().forEach { line ->
                val eq = line.indexOf('=')
                if (eq > 0) {
                    val key = line.substring(0, eq)
                    if (key in ProviderSettings.KEYS) values[key] = line.substring(eq + 1).trimEnd('\r')
                }
            }
            if (!values.keys.containsAll(ProviderSettings.KEYS)) return null
            // `settings get` prints the word "null" for a missing value.
            fun value(key: String) = values[key]?.takeIf { it != "null" }
            return ProviderSettings(value(ProviderSettings.ENABLED), value(ProviderSettings.PRIMARY), value(ProviderSettings.AUTOFILL))
        }
    }
}
