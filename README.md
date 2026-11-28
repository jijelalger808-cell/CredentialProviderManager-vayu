# Credential Provider Manager — vayu (root edition)

Standalone app for rooted phones whose ROM has no "Passwords, passkeys & autofill" settings page
(target: Poco X3 Pro `vayu`, crDroid 13.1 / Android 17, Magisk, Proton Pass).
It changes `credential_service`, `credential_service_primary` and `autofill_service` in `Settings.Secure`.

Derived from [dingwen07/CredentialProviderManager](https://github.com/dingwen07/CredentialProviderManager)
(GPL-3.0, commit `c7eb009`). This project is GPL-3.0 as well; see `LICENSE`. Changes from upstream:

- Settings are read and written through `su -c settings … secure …` (Magisk). No ADB, no `WRITE_SECURE_SETTINGS`.
- `android:testOnly` removed, so the APK installs normally. Package id is `dev.vayu.credentialprovidermanager`
  (it can coexist with the upstream app).
- Root is requested at first launch and on Refresh / Check access, never by background refreshes.
- `WRITE_SECURE_SETTINGS` via ADB still works as a fallback, but reading the settings that way needs a
  `testOnly` build (re-add `android:testOnly="true"` to the manifest).
- Providers are discovered dynamically; nothing assumes Google Play Services.

## Build

```sh
./build.sh          # → app/build/outputs/apk/debug/app-debug.apk
```

Or open the folder in Android Studio and press Run / Build APK. Requirements: internet on the first build,
Android SDK platform 37 (Android Studio installs it on request). Gradle fetches JDK 25 by itself.

No computer? Push this folder to a **private** GitHub repository (below), open **Actions → Build APK → Run workflow**
and download the `CredentialProviderManager-root-debug` artifact.

```sh
gh repo create CredentialProviderManager-vayu --private --source=. --push
```

## Use

1. Install the APK, open it, approve the Magisk prompt (header shows *Write access granted*).
2. **Preferred service → Change → Proton Pass → Confirm.**
3. **View configuration** should show for `credential_service` and `credential_service_primary`:
   `proton.android.pass/proton.android.pass.features.credentials.shared.services.PassCredentialProviderService`
4. Set Proton Pass battery usage to unrestricted, then retry creating a passkey.

crDroid removes the `android.settings.CREDENTIAL_PROVIDER` activity, so "Open system credential settings"
does nothing there; this app replaces it. If passkey creation still says the device is unsupported with the
values above in place, the provider selection is not the cause — watch `adb logcat -s CredentialManager`.

## بالعربية

تطبيق مستقل يعمل بصلاحيات Root (Magisk): يضبط مزود مفاتيح المرور (Proton Pass) بدون ADB. للبناء: `./build.sh`
أو افتح المجلد في Android Studio. الـ APK الناتج: `app/build/outputs/apk/debug/app-debug.apk`.
بعد التثبيت وافق على نافذة Magisk، ثم اختر Proton Pass من «Preferred service» وأكّد.
