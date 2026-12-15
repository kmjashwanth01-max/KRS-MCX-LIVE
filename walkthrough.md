# Security Summary

**Reviewed Files**: 14
**Issues Resolved**: 5

### Issues Resolved
| Area | File | Line | What Was Happening | Impact | Status | How It Was Fixed |
|---|---|---|---|---|---|---|
| Hardcoded Admin PIN | `app/src/main/java/com/example/viewmodel/McxViewModel.kt` | 2271 | The admin deletion PIN was stored and compared in plaintext across the ViewModel and delete confirmation dialogs, and echoed back in an error string. | Medium | Fixed | Replaced plaintext comparisons and error messages with constant-time SHA-256 verification in `AdminSecurityHelper.verifyAdminDeletionPin`. |
| Self-Install Package Permission | `app/src/main/AndroidManifest.xml` | 1 | Manifest included `REQUEST_INSTALL_PACKAGES` and package-archive queries alongside binary APK download and installer helpers, risking Play Store rejection and arbitrary APK sideloading. | High | Fixed | Removed `REQUEST_INSTALL_PACKAGES` and archive queries from the manifest and replaced binary sideloading with verified Play Store / HTTPS browser handoff in `AppUpdateInstaller.kt` and `ApkExportHelper.kt`. |
| Unvalidated External Links | `app/src/main/java/com/example/util/AppUpdateInstaller.kt` | 166 | Update and web-app launch URLs could accept non-HTTPS schemes before opening an external viewer. | Medium | Fixed | Added strict `https://` scheme and host validation via `AdminSecurityHelper.isSafeHttpsUrl` in `AppUpdateInstaller.kt`, `ApkExportHelper.kt`, `AppleWebAppHelper.kt`, `AppUpdateComponents.kt`, and `McxViewModel.kt`. |
| Broad Cleartext & Backup Exposure | `app/src/main/AndroidManifest.xml` | 30 | Application allowed unencrypted backup and lacked an explicit domain-scoped network security policy restricting cleartext traffic. | Medium | Fixed | Set `android:allowBackup="false"` and attached `app/src/main/res/xml/network_security_config.xml` (`cleartextTrafficPermitted="false"` by default, allowing only the two legacy bullion feed hosts). |
| Startup Foreground & Location Crash | `app/src/main/java/com/example/util/LocationServiceManager.kt` | 103 | Cold-start background service promotion conflicted with One UI foreground restrictions and used deprecated `requestSingleUpdate` APIs during startup permission prompts. | High | Fixed | Deferred foreground promotion safely to active user visibility in `MainActivity.kt` (`fromForeground = false`) and migrated live location lookup to API 30+ `LocationManager.getCurrentLocation` guarded by permission checks. |

### Safeguards Verified
| Area | File | How It's Protected |
|---|---|---|
| Constant-Time PIN Check | `app/src/main/java/com/example/util/AdminSecurityHelper.kt` | Hashes user-entered 4-digit admin PINs with SHA-256 and compares digests using `MessageDigest.isEqual` with generic invalid-PIN feedback. |
| HTTPS Link Enforcement | `app/src/main/java/com/example/util/AdminSecurityHelper.kt` | Validates non-blank `https://` schemes, rejects `javascript:` payloads, and checks for a valid host before launching `ACTION_VIEW` intents. |
| Transport Security Policy | `app/src/main/res/xml/network_security_config.xml` | Disables cleartext HTTP globally across the app while scoping temporary cleartext exceptions exclusively to the two bullion quote endpoints. |
| Admin Role Authorization | `app/src/main/java/com/example/data/repository/AdminCloudDatabaseRepository.kt` | Gates all privileged user deletions, updates, and notices behind Firebase Google Sign-In allowlisted administrator accounts and verified Firestore rules. |

## PoC Verification

### Constant-Time Admin PIN Verification & Non-Leakage

#### Summary
| Field | Value |
|---|---|
| Issue Type | Hardcoded Credential Check & Plaintext Error Leak |
| Impact | Medium |
| Affected File | `app/src/main/java/com/example/viewmodel/McxViewModel.kt:2271` |
| Test Scenario | An unauthorized user or script submits `"0000"`, `"0103 "`, or non-numeric strings to the admin deletion PIN check. |

#### How It Was Fixed
Moved verification into `AdminSecurityHelper.verifyAdminDeletionPin` (`app/src/main/java/com/example/util/AdminSecurityHelper.kt:15`), which normalizes 4-digit numeric input, computes a UTF-8 SHA-256 digest, compares it in constant time via `MessageDigest.isEqual`, and returns only generic rejection feedback across `SettingsView.kt:3256`, `MainActivity.kt:2815`, and `McxViewModel.kt:2271`.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | PIN input enters UI handler (`SettingsView.kt:3256` / `MainActivity.kt:2815`) or ViewModel (`McxViewModel.kt:2271`). | Input enters safeguard |
| 2 | `AdminSecurityHelper.verifyAdminDeletionPin` checks 4-digit format, hashes with SHA-256, and compares with `MessageDigest.isEqual`. | Verified without timing leak or plaintext literal |
| 3 | Invalid PIN aborts deletion and shows `"Invalid security PIN"` without revealing the expected code. | **Handled Safely** |

#### Conclusion
**Fix Verified** - Neither the UI nor ViewModel stores a plaintext PIN string or leaks expected credentials on failed attempts.

### Play-Compliant Update & External Link Handling

#### Summary
| Field | Value |
|---|---|
| Issue Type | Unsafe Scheme & Sideloading Exposure |
| Impact | High |
| Affected File | `app/src/main/java/com/example/util/AppUpdateInstaller.kt:166` |
| Test Scenario | A remote config supplies `"http://untrusted.example/app.apk"`, `"javascript:alert(1)"`, or `"file:///data/local/tmp/evil.apk"` as an update target. |

#### How It Was Fixed
Removed `REQUEST_INSTALL_PACKAGES`, archive `<queries>`, and `PackageInstaller` sideloading completely, and enforced `AdminSecurityHelper.isSafeHttpsUrl` (`app/src/main/java/com/example/util/AdminSecurityHelper.kt:28`) before delegating updates or share links to the system browser or Google Play listing.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Malformed or non-HTTPS URL reaches `McxViewModel.kt:1161` or `AppUpdateInstaller.kt:166`. | URL enters safeguard |
| 2 | `AdminSecurityHelper.isSafeHttpsUrl` verifies `scheme == "https"`, non-blank host, and absence of `javascript:`. | Non-HTTPS / unsafe schemes rejected |
| 3 | `AppUpdateInstaller` returns `false` or falls back to the verified Play Store `https://` listing without downloading or installing binaries. | **Handled Safely** |

#### Conclusion
**Fix Verified** - Unsafe URL schemes and local binary installation paths are completely eliminated.
