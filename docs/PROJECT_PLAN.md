# Android app identity and language plan

This plan records product requirements and implementation status for the Tizen Archive Manager fork.

## 1. Give the fork its own Android identity

### Finding

The fork uses a separate Android application ID:

- `applicationId`: `dev.tizenarchive.manager`
- Android/Kotlin `namespace`: `dev.tizenarchive.companion`

Keeping the existing namespace and Kotlin package paths avoids an unnecessary source-wide rewrite. The distinct application ID permits the original app and fork to be installed side by side.

### Decision and implementation rules

- Use `dev.tizenarchive.manager` as the long-term `applicationId`; do not change it again after publishing.
- Keep the existing `namespace` and Kotlin package paths for now: they govern generated names such as `R` and `BuildConfig`.
- Keep the manifest action `dev.tizenarchive.companion.COMPANION` stable. It is the shared discovery contract used by helper apps.
- The in-app updater now reads releases from `tizenarchivemanager-art/Tizen-Archive-Manager` and retains the established APK asset name `tizen-archive-android-<version>.apk`.
- Update the F-Droid recipe and distribution metadata to the fork's final package ID and repository URLs before publishing independently.
- Treat the ID change as a new app installation: Android will not upgrade the old-ID installation or migrate its private data. Existing installs can remain beside it; both may appear as handlers for the same links or package files.

## 2. Use Android's automatic language selection with English fallback

### Binding language requirements

- **English is the complete primary, default and fallback language.**
- At runtime, the app automatically follows the Android system language whenever translations for that language are included.
- If Android's system language is not supported by the app, Android automatically displays the English default resources.
- Russian must be completely absent from the app's runtime user interface. Do not copy or retain Russian UI translations from the upstream project.
- The translation structure must make it straightforward to add further languages later. No additional language is required for the initial baseline beyond English.
- An optional manual language selector in the app settings is deferred to a later stage. Do not implement an app-specific language override or language picker now.
- This policy supersedes any earlier planning text that described German as a required initial language. German and other locales may be added later as optional translations.

### Android localization implementation

Use Android's native resource-selection mechanism:

- Keep the complete English resource set in `app/src/main/res/values/strings.xml`.
- Add future translations in locale-qualified resource directories, for example `app/src/main/res/values-de/strings.xml`.
- Keep resource keys consistent across languages.
- Let Android select the matching locale resources based on the configured system language.
- Do not force English as the app locale. English is the fallback because it is the unqualified base resource set.
- Do not add Russian resource directories such as `values-ru` under either the main or debug app source sets.
- Put all user-visible app copy in Android resources, including labels, dialogs, notifications, accessibility descriptions, errors, plurals and formatted text. Dynamic values may remain data, but surrounding words and punctuation belong in resources.

### Verified repository state (2026-11-13)

Pull request #9, **Use English fallback for Android system locales**, has been merged into `main`.

The merged implementation:

- Removes `app/src/main/res/values-ru/strings.xml`.
- Removes `app/src/debug/res/values-ru/strings.xml`.
- Leaves the English base resources as the default and fallback.
- Moves the folder-summary separator into an Android string resource so that visible text remains localizable.
- Updates the UI test so an unsupported Russian system locale is expected to display the English fallback.
- Adds no app-language override and no manual language picker.

The repository's current resource layout was checked: the two Russian Android resource files no longer exist. The app therefore uses Android's native locale selection and falls back to English for unsupported locales.

### Remaining localization work

- Run `scripts/check-ui-localization.py` as a heuristic guard against literal Compose text and accessibility labels; it is wired into `make check` and GitHub Actions. Review any findings and known parser limitations before treating the audit as complete.
- Review Fastlane store-listing and changelog metadata separately. Russian distribution metadata is not an Android runtime translation, but it should not claim or imply that the app has a Russian UI.
- When another language is added, provide a complete matching resource set (for example, German in `values-de`) and test automatic system-locale selection plus English fallback.
- Consider a manual language selector only in a later, separately planned change.

### Completion checks

1. English is the complete default/fallback resource set. **Implemented.**
2. Android automatically selects translations matching the device's configured system language when those resources exist. **Native Android resource selection is retained; no app locale override is used.**
3. Unsupported system locales fall back to English. **Implemented and covered by a UI test.**
4. Russian UI resource overrides are absent from main and debug source sets. **Implemented and verified.**
5. Visible app copy is sourced from Android resources. **IN PROGRESS.** All 22 Kotlin source files under `app/src/main/kotlin` received a source scan; package metadata formatting and status accessibility copy were moved into resources and covered by Compose assertions. `scripts/check-ui-localization.py` now checks common Compose text and accessibility literal patterns and is wired into `make check` and CI. This is a heuristic rather than a full Kotlin parser; review its first CI run and known limitations before marking this DONE.
6. A later translation (for example, German) can be added with locale resources only, without changing UI behavior or overriding the system language. **Structure prepared; additional translations not yet implemented.**
7. Optional manual language selection remains deferred. **Not implemented by design.**

## 3. Overall publication follow-up

Before an independent public release, verify that:

- the in-app updater and release asset naming refer to this fork;
- F-Droid metadata and recipes refer to this fork and its final application ID;
- repository links and distribution metadata are correct;
- the README and store listings describe the actual supported UI languages accurately.

## 4. Wi-Fi installation reliability and Gear S3 testing

### Current device-test findings (2026-12-13)

- The user successfully transferred and installed a package on the watch over Wi-Fi using the build produced for PR #18.
- The operation was intermittent and required several attempts.
- During some attempts the phone reported that the watch did not respond and prompted the user to keep the watch display on.
- One attempt reported that the watch did not accept the authorization/confirmation request, although no corresponding prompt was visible on the watch.
- This is evidence that the Wi-Fi/SDB route is functional on the user's setup, but connection and/or first-time key authorization is not yet reliable.
- The Gear S Plugin detection and Galaxy Wearable route are separate and already confirmed; do not reopen plugin detection as an unresolved task.

### Relevant implementation facts

- The Wi-Fi gateway binds SDB sockets to the Wi-Fi network and connects to the watch on TCP port 26101.
- A new SDB public key can require on-watch authorization. The current confirmation timeout is 60 seconds; the socket read timeout for normal operations is 120 seconds.
- The SDB handshake distinguishes authorization timeout, rejected key, busy connection, and ordinary disconnection.
- PR #18's Image error -24 fallback is in the merged WatchInstaller: it retries once without -w only for that package-manager error. The successful user test indicates that at least one Wi-Fi installation completed after this change, but does not yet isolate which install attempt used the fallback.

### Next investigation

- **IN PROGRESS:** Determine whether the intermittent failures occur during SDB connection, public-key authorization, file transfer, or package installation. Preserve the specific SdbError and stage in diagnostics rather than collapsing distinct failures.
- **TODO:** Review user-facing messages for authorization timeout/rejection and make clear when the watch must be awake and where an authorization prompt should appear.
- **TODO:** Add focused tests for handshake timeout/rejection and retry behavior only after the failing stage is identified.
- **TODO:** Repeat a controlled Wi-Fi install with the watch display kept awake and record the exact message and whether an on-watch authorization prompt appears. Do not repeatedly reset or regenerate the SDB key as a workaround.

### Follow-up test findings (2026-12-13)

- The initial SDB authorization is required only at first connection/key registration. After that, Wi-Fi installation can complete without another on-watch confirmation. This is expected for a persisted authorized SDB key.
- A second test package, **Camera Controller**, was refused with `Operation not allowed [-4]`.
- Samsung documents `Operation not allowed [-4]` as a possible result when a package's API version exceeds the watch platform version; the documented remedy is to use a package targeting an API version supported by the device. This is a package/platform compatibility failure, not an SDB authorization failure.
- The error alone does not establish whether Camera Controller is unsupported on Gear S3; inspect the package's declared API version and metadata before making that conclusion.
- Keep the two failure classes separate in compatibility reporting: connection/authorization errors versus package-manager compatibility refusals. Do not retry `-4` using the `-w` fallback; PR #18 correctly limits that fallback to `-24`.

### Compatibility follow-up

- **IN PROGRESS:** Check whether the catalog exposes the package's declared Tizen API/platform requirement before installation. For Gear S3 (Tizen 4.0.0.7), flag packages targeting a higher API as incompatible when that metadata is available.
- **TODO:** Add a regression test that `Operation not allowed [-4]` is returned as a package refusal without retrying the alternate install mode.

### Additional package-specific test results (2026-12-13)

- The initial SDB authorization is required only when first establishing trust. After that one-time confirmation, the user's Wi-Fi installations complete without further on-watch confirmation prompts.
- Test package "Camera Controller" was refused with `Operation not allowed [-4]`.
- Test package "CatchThemAll" was refused with `Undefined Error [-27]`.
- These are package-manager installation failures, distinct from the earlier intermittent SDB connection/authorization messages. Do not treat them as evidence that the SDB key was rejected.

### Error-code research

- `Operation not allowed [-4]` is documented in Tizen installation troubleshooting as potentially caused by a package API version higher than the target device's platform version. Samsung's baseline SDK guidance gives the same example: package API 5 rejected by a Tizen 4.0.0 device. This is a plausible explanation for the Gear S3 running Tizen 4.0.0.7, but must be verified against the package manifest before drawing a conclusion.
- `Undefined Error [-27]` appears in Gear S3 sideloading reports with the more specific package-manager text `Side loading error`. The available report does not establish a single root cause. Treat it as an unresolved package/signature/side-loading restriction, not a generic connection failure.
- The current main branch (after PR #25) captures bounded raw pkgcmd output, including any error message detail, and exposes it behind an expandable diagnostic view. The earlier three reports came from a build before this diagnostic improvement, so their summary codes alone are insufficient to identify the exact sub-cause.

### Next diagnostic actions

- **TODO:** Inspect the two exact package manifests and signature metadata (API version, profile, package type, author/distributor certificates, and signature validity) before changing installation behavior.
- **TODO:** Compare each package against the watch's Tizen 4.0.0.7 platform version and supported package type.
- **TODO:** Keep `-4` and `-27` as package-specific refusals; do not retry them with the `-24` fallback or alter the SDB authorization flow.

### Additional certificate test result (2026-12-13)

- Test package "TransGear" was refused with `Check certificate error [-12]`.
- Tizen installation troubleshooting documents this code as a certificate-validation failure. Examples include an invalid certificate chain, a device not registered to the distributor certificate, or a non-trusted certificate. The exact underlying reason requires the detailed `pkgcmd` output, not just the summary line.
- This is a package-signature/trust failure, not an SDB connection or first-time authorization failure. Do not retry it using the `-24` install fallback.

### Error-message casing and parser behavior

- The app does not currently contain a catalogue mapping numeric Tizen package-manager codes to descriptions.
- `PkgcmdOutput.kt` parses the watch's output using regular expressions. It extracts the text from `processing result : <message> [<code>] failed` and preserves its capitalization as received.
- Therefore, the lowercase `error` in `Check certificate error` is the package manager's own wording, not a casing rule or a locally generated label.
- There is a parser and a few representative test fixtures, but no complete list of all Tizen error codes. Unknown codes and messages are passed through rather than translated.

### Follow-up

- **IN PROGRESS:** Obtain full raw `pkgcmd` diagnostic lines for the three refusals, especially any `error message:` detail accompanying `-12` and `-27`.
- **TODO:** Inspect the exact package manifests and signature metadata for Camera Controller, CatchThemAll and TransGear: package type, required Tizen API/platform, author certificate, distributor certificate and signature validity.
- **TODO:** Consider a small curated explanation layer for known error codes only after the raw message is retained and unknown codes remain visible. Do not claim to support a complete error-code catalogue without an authoritative, version-specific source.

### Package source clarification (2026-12-13)

- The user confirms all three tested WGT files (Camera Controller, CatchThemAll and TransGear) were downloaded from Tizen Archive, including its paginated app catalogue: https://tizen-archive.com/apps?page=1.
- Prefer the archive's package detail pages and downloadable original WGT files as the source for metadata/signature analysis; do not ask the user to upload files if the archive copy can be retrieved.
- The TransGear archive record is package ID YVmWNadn2z, version 1.1.0, WGT, Tizen API 2.2. It is marked "Not verified" because the signing CA is unknown. Its author signature is intact, but its distributor certificate was issued by "GEAR2 DEVELOPER Public CA Class", which the analyzer does not recognize; the displayed certificate validity is 2014-05-20 to 2016-05-19. This strongly aligns with the observed Check certificate error [-12].
- The archive record lists Gear S2 through Galaxy Watch 3 as target watches, but its analyzer verdict explicitly says installation cannot be predicted. Do not equate the target-device label with a verified installation.
- Find the corresponding archive records for Camera Controller and CatchThemAll and compare their package API/profile/signature metadata against the Gear S3 running Tizen 4.0.0.7.


### Camera Controller compatibility clarification (2026-12-13)

- Samsung's official community support response states that Camera Controller is not supported on Gear S3 because its hardware specifications differ. The response was posted by a Samsung watch-app support representative in 2020: https://eu.community.samsung.com/t5/wearables/gear-s3-frontier/m-p/6735434
- Samsung's current Camera Controller compatibility guidance lists Galaxy Watch models and later, but does not list Gear S3: https://www.samsung.com/us/support/answer/ANS10006831/
- This makes an intentional device/profile restriction a stronger explanation for the observed `Operation not allowed [-4]` than the earlier API-version hypothesis alone. The exact archived WGT version still needs to be identified and checked; do not state that the error code universally means this.
- **IN PROGRESS:** Locate the exact Camera Controller archive record/version and compare its manifest/profile/signature metadata. Treat Gear S3 support as officially unconfirmed/unsupported unless that exact package provides contrary, version-specific evidence.

### Refined interpretation of package-manager error -27 (2026-12-13)

- Do not classify `Undefined Error [-27]` as a generic "side loading error" without the exact package record and raw `pkgcmd` output.
- Tizen Archive package pages explicitly document that some Galaxy Store-signed packages install through `pkgcmd -w` even though `sdb install` returns `-27`. For example, the archive's Video Player 2.3.0 page says "Store signature: installs via pkgcmd -w (sdb install returns -27)" and marks that package Installable.
- This shows that code `-27` is command-path-dependent in at least some Tizen install flows. It does not prove that the user's CatchThemAll `pkgcmd -w` failure has the same cause.
- The current app uses `pkgcmd -w` first. PR #25 adds one ordinary `pkgcmd -i` fallback specifically for `-27`; this is a controlled alternative path, not a conclusion that every `-27` has the same cause. The exact CatchThemAll archive page, verdict, signing metadata and full watch output are still required to confirm the result.
- Archive guidance: a package should be described as installable only when its analyzer verdict says Installable; "Not verified" means the install result cannot be predicted. The archive stores packages unchanged with their original signatures.

### Wi-Fi authorization clarification (2026-12-13)

- The user confirms that on-watch SDB authorization is needed only once when trust is first established. Subsequent Wi-Fi installations do not require another confirmation.
- Treat the earlier "watch did not respond / keep display on" and invisible authorization message as intermittent initial connection/trust-establishment observations, not a prompt expected on every install.
- **DONE:** PR #19 documentation update was merged on 2026-12-13 (merge commit `c7a0009865410ac222591acf14c10eb482a20c1e`); all six reported checks passed.

### Package record lookup still required

- **IN PROGRESS:** Identify the exact Tizen Archive package detail records for Camera Controller and CatchThemAll. Names alone have not yet produced a verified exact record; do not infer package IDs or metadata.
- **DONE:** TransGear exact archive record identified: `YVmWNadn2z`, version 1.1.0, WGT, Tizen API 2.2, Not verified due to unknown distributor CA. The archive shows the distributor certificate as GEAR2 DEVELOPER Public CA Class, validity 2014-05-20 to 2016-05-19.
- **TODO:** Obtain full raw `pkgcmd` output for the CatchThemAll `-27` and TransGear `-12` attempts, preserving all lines rather than only the summary status.

### Cross-check against the archive's install-method documentation

- Tizen Archive documents that a package with a public Galaxy Store signature may be installable through `pkgcmd -w` even when the ordinary `sdb install` command returns `-27`. Its package pages explicitly distinguish these install methods.
- This is important context for CatchThemAll's observed `Undefined Error [-27]`, but it does not explain the failure: the archive's note refers to `sdb install`, while our Wi-Fi installer invokes `pkgcmd -i ... -w`. PR #25 adds a single non-destructive retry using ordinary `pkgcmd -i` after a `-27`; the exact package metadata and hardware result are still needed to confirm whether that resolves the refusal.
- The archive analyzer's `Installable` verdict describes its package/signature assessment and recommended install command; it must not be interpreted as proof that every listed Tizen watch API level supports the package.
- TransGear's archive verdict is `Not verified` due to the unknown distributor CA, consistent with the user's `-12` certificate refusal.
- Exact archive records for Camera Controller and CatchThemAll have not yet been positively identified by title. Do not infer their API or signature metadata from similarly named packages.

### Next validation

- **TODO:** Identify exact Tizen Archive package IDs/versions for Camera Controller and CatchThemAll.
- **TODO:** Compare archive verdict and recommended install method with the actual Wi-Fi command and full raw `pkgcmd` output from the user's run.
- **TODO:** Use one archive package explicitly marked `Installable` with Tizen API 4.0 or lower as a control test on the Gear S3 (Tizen 4.0.0.7). Record package name, version and result. This distinguishes a general Wi-Fi installer issue from per-package incompatibility or signature restrictions.


### the 2048 for Gear – Wi-Fi error -27 (2026-12-14)

- **User test:** The latest APK reports `Side loading error [-27]` when installing **the 2048 for Gear** over Wi-Fi. The same app was installable through Galaxy Wearable before this test. This confirms a difference between the two delivery/install paths; it does not yet identify the failing validation.
- **Package identity candidate:** A public Gear package inventory lists the app as WGT package ID `ijPdW1mWYH`, version `2.9.0`, with app ID `ijPdW1mWYH.gear2048`. Source: https://gist.github.com/avipars/bf4ebf3efa1bcceb77025b8b9159a6df. Treat this as a candidate identity, not yet as a verified match to the exact WGT downloaded by the user or to a Tizen Archive record.
- **Meaning of `-w`:** In the current command `pkgcmd -i -t wgt -p <path> -w`, `-w` is the package manager's store/mount-install mode used by Tizen Archive for packages with a Galaxy Store signature. It is not a Wi-Fi option. Tizen Archive distinguishes this from ordinary `sdb install`, which can return `-27` for a store-signed package even when the `pkgcmd -w` method is supported.
- **Important distinction:** The user's message is specifically `Side loading error [-27]` from the app's `pkgcmd -w` route, not the documented `sdb install` error. The previous implementation retried without `-w` only for `-24`. PR #25 now adds one standard-install attempt after `-27`; if the regular certificate validation rejects the package, both failure reasons are retained. This is a safe fallback, not a guarantee of success.

### Next validation for the 2048 package

- **IN PROGRESS:** Match package ID `ijPdW1mWYH` / version `2.9.0` against the exact Tizen Archive WGT record and verify the downloaded file's SHA-256, API version, profile, author/distributor signatures and analyzer verdict. The package ID/version is only a candidate until matched to the downloaded file.
- **TODO:** Capture the complete raw output from the watch for the failed `pkgcmd -w` attempt, including any `error message:` and `processing result` lines. The user-facing summary alone is insufficient.
- **TODO:** Compare the same exact WGT through Galaxy Wearable and Wi-Fi, confirming that the file hash is identical. This isolates delivery route from package-file differences.
- **TODO:** Run a control installation over Wi-Fi using a different WGT marked `Installable` by Tizen Archive and targeting Tizen API 4.0 or lower. This determines whether the failure is specific to this package or affects the current Wi-Fi installer generally.

### Wi-Fi WGT side-loading remediation (2026-12-14)

- **Finding:** The installer previously staged packages in `/home/owner/share/tmp/sdk_tools`, the Tizen SDK share directory. A current independent Tizen mount-install implementation stages packages in `/opt/usr/apps/tmp`, sets directory/file permissions, and then invokes `pkgcmd -w`. This is a useful implementation comparison, not proof by itself that the old path caused the Gear S3 failures. Reference reviewed: [TizenInstaller](https://github.com/vilementar/TizenInstaller) (MIT); only its staging-path approach informed this change, not its bundled credentials or automatic-uninstall behavior.
- **Change under review:** The Wi-Fi installer now stages packages in `/opt/usr/apps/tmp`, uses directory mode 755 and file mode 644, and removes only the current package's stale copy (not other staged WGT/TPK files).
- **Change under review:** When `pkgcmd -w` returns `-27` (Side loading error), the installer makes one non-destructive retry using ordinary `pkgcmd -i`. This can succeed where the mount-install route is refused but the regular package validation accepts the package. If both attempts fail, both reasons are retained in the result. The existing `-24` fallback remains; certificate error `-12` and compatibility refusal `-4` do not trigger retries.
- **Safety:** No automatic uninstall, downgrade, signature modification, certificate injection, or package-content rewrite is performed. The fallback never removes an installed package.
- **Tests added:** Verify the new staging path and permissions, the `-27` standard-install retry, and preservation of both failure reasons. CI must pass before merging.
- **Status:** **IN PROGRESS** — source and regression tests are prepared in PR for review. A real Gear S3 test is still required; do not mark the Wi-Fi installation issue resolved until the user confirms a successful install with the new APK.
- **Next:** Build from the PR, test the exact `the 2048 for Gear` WGT over Wi-Fi, then test CatchThemAll and one archive package marked `Installable`. Capture the final error if the retry still fails.

### Galaxy Wearable installation confirmation – Gear 2048 (2026-12-14)

- **User test:** During installation through Galaxy Wearable / Gear S PlugIn, the wearable displayed: “App nicht installiert – Gear 2048 stammt nicht von Samsung Galaxy Apps … Tippe auf OK, um diese App jetzt zu installieren.” The user had already enabled installation from unknown sources in the wearable settings; selecting **OK** completed the installation.
- **Interpretation:** This is currently a security confirmation for a package not distributed through Samsung Galaxy Apps, not evidence of an installation failure. The successful continuation after **OK** confirms that the Galaxy Wearable route works, while the warning remains visible. It is not the same failure as Wi-Fi Side loading error [-27].
- **Status:** **IN PROGRESS** — document this as an observed Gear S3 / Galaxy Wearable behavior. Do not attempt to suppress or bypass the watch's security confirmation, and do not weaken the unknown-source security setting. It remains to be verified whether the prompt is expected for every sideloaded package even when the setting is enabled, or whether the setting controls only the default permission and the per-install confirmation is still intentional.
- **Release handling:** Treat the flow as successful when the user explicitly confirms **OK** and the package is installed. If the UI currently reports the prompt as a terminal failure before the user responds, investigate the result-state handling separately; do not classify the watch's confirmation dialog itself as a package-manager error.
### Independent source review of Wi-Fi installer changes (2026-12-14)

- **Review scope:** An external code review supplied a full project archive and a diff affecting `WatchInstaller.kt`, `WatchInstallerTest.kt` and this plan. The review was source-only; it did not provide verified Gradle, emulator or Gear S3 test results.
- **Finding – staging path:** `/opt/usr/apps/tmp` is not verified on the Gear S3 running Tizen 4.0. The installer now checks whether the directory exists and is writable, then falls back to `/home/owner/share/tmp/sdk_tools`. A caller-supplied custom directory does not silently fall back.
- **Finding – permission handling:** An unconditional `chmod 755` could fail on an existing directory owned by another account. Directory preparation now ignores no required failure: it creates and sets permissions only when the directory is absent, leaves existing directory permissions untouched, and proceeds only when the directory is writable.
- **Finding – diagnostics:** When a retry follows `-24` or `-27`, both the mount-install and standard-install failure messages are retained.
- **Finding – nullable error code:** Retry eligibility now explicitly checks the nullable package-manager error code before testing membership in the retryable set.
- **Safety:** `-4` and `-12` remain non-retryable. No installed package is automatically removed, no package content or signature is modified, and the Gear S3 security confirmation is not bypassed.
- **Tests added/updated:** Staging fallback, no writable staging directory, custom-directory behavior, retained diagnostics after `-24`, and the revised staging command are covered by unit tests.
- **Validation status:** Source changes are committed to the PR #25 branch. GitHub Actions and real Gear S3 validation are still required; no hardware fix is claimed.
- **Next:** Run all PR checks, build a debug APK, then test `the 2048 for Gear`, CatchThemAll and a package explicitly marked `Installable` for Tizen API 4.0 or lower on the Gear S3. Capture complete raw `pkgcmd` output if an installation still fails.


### Gear S3 Wi-Fi hardware retest – 2026-12-14

- **User test on the PR #25 debug APK:** The watch displayed the SDB trust/authorization request during the Wi-Fi connection, and the user could approve it. This is positive evidence that first-time Wi-Fi key authorization is now reaching the watch and can be completed; it is separate from the subsequent package-manager result.
- **the 2048 for Gear:** Both install modes were refused: mount install returned `Image error` and the standard-install retry returned `Side loading error [-27]`. The retry therefore executes as intended but does not resolve this package's refusal. Do not add further retries or bypass package-manager checks based on this result alone.
- **TransGear:** Mount install returned `Image error`; standard install returned `Certificate in signature was expired . : <-6> -12`. This directly identifies an expired certificate as the reason for the final certificate-validation refusal. It matches the existing archive record for TransGear 1.1.0, whose distributor certificate validity ended on 2016-05-19 and whose analyzer verdict is `Not verified` due to its unknown CA.
- **Interpretation:** Wi-Fi connection/key authorization and package installation are separate stages. The successful on-watch trust prompt indicates progress in the connection/authorization stage. The remaining errors are package-manager/signature outcomes, not evidence that Wi-Fi transport itself is unavailable.
- **Status:** Wi-Fi trust authorization prompt observed and accepted: **DONE for this test**. the 2048 for Gear Wi-Fi installation: **BLOCKED / unresolved package refusal (-27)**. TransGear: **BLOCKED by expired distributor certificate (-12; detail -6)**. PR #25 remains open; no successful Wi-Fi package installation has yet been confirmed from these two tests.
- **Next:** Obtain the complete raw `pkgcmd` output for both attempts and identify an archive package explicitly marked `Installable` for Tizen API 4.0 or lower as a control. Do not alter or replace package signatures/certificates and do not weaken watch security.


### Dado 1.0.0 control test – Gear S3 (2026-12-14)

- **Control package:** Dado 1.0.0, WGT, package ID `YKqMrA6DuB`, listed by Tizen Archive as **Installable** and targeting Tizen API 4.0 or lower.
- **Galaxy Wearable / Gear S PlugIn:** Installation and uninstallation both work; the app itself runs successfully on the Gear S3. This confirms the control WGT is usable on the test watch through the established Samsung delivery route.
- **Wi-Fi / PR #25 APK:** Installation fails with `Mount install failed: Image error; standard install failed: Side loading error -27`. Both install modes are attempted and the standard fallback does not resolve the refusal.
- **Assessment:** This controlled result shows that the Wi-Fi failure is not limited to the earlier packages' individual compatibility or expired-signature issues. The same control package works through Galaxy Wearable but fails through the Wi-Fi installer. This points to a difference in the Wi-Fi `pkgcmd` installation path or its execution context, but does not yet identify the precise cause. Obtain full raw output from both `pkgcmd` commands before changing the implementation.
- **Do not:** Add more retries, suppress package-manager validation, or modify package signatures/certificates. Keep the existing single fallback.
- **Status:** Galaxy Wearable install/uninstall and app runtime for Dado: **DONE**. Wi-Fi installation of the control package: **BLOCKED (-27)**. PR #25 does not yet fix Wi-Fi WGT installation.
- **Next:** Capture complete raw `pkgcmd` output for the mount and standard attempts, including `key[error]`, `error message:` and `processing result`. Compare the commands and execution context with the successful Galaxy Wearable path where technically observable.

### PR #25 CI status after commit 9025d842 (2026-12-14)

- **check:** SUCCESS.
- **Build test APK:** FAILURE during Gradle plugin resolution. The runner could not resolve `org.jetbrains.kotlin.jvm:org.jetbrains.kotlin.jvm.gradle.plugin:2.4.21` from the configured plugin repositories; the build did not reach Kotlin compilation or APK packaging.
- **Assessment:** This is a dependency-resolution failure, not evidence of a source compilation error. The debug APK workflow is nevertheless not green for this commit and must complete successfully before another hardware build is distributed.

### Raw pkgcmd diagnostics and comparison with original Tizen Archive – 2026-12-14

- **New user comparison:** The same Wi-Fi installation route in the original Tizen Archive app reports `Image error [-24]`. The current Tizen Archive Manager reports `Mount install failed: Image error; standard install failed: Side loading error [-27]`.
- **Interpretation:** These results are not necessarily contradictory. The current app first runs `pkgcmd -i ... -w` (the mount path), then performs one ordinary `pkgcmd -i` fallback after a retryable failure. The original app's visible `-24` may represent only its mount attempt; the current app's final `-27` is from its second, ordinary install attempt. The mount failure may therefore be the same underlying `-24` in both apps. The exact mount error code still needs confirmation from raw output.
- **Diagnostics implementation:** `PkgcmdOutput` now retains up to 16 KiB of the watch's raw package-manager output. Failed mount and standard attempts are included separately in the Wi-Fi installation refusal shown by the app, preserving `key[error]`, `error message:` and `processing result` lines. Absolute watch paths are redacted before display; output is bounded to avoid unbounded UI messages.
- **Retry policy unchanged:** One standard install attempt remains the only fallback after `-24` or `-27`. No further retries or package/signature/security modifications were introduced.
- **Regression tests:** Added coverage for raw output retention, visibility of both attempt outputs, and redaction of absolute watch paths.
- **Status:** **IN PROGRESS** — diagnostic capture is implemented on PR #25; automated checks and a new Gear S3 test are still required.
- **Next:** Verify all PR checks on the latest commit, build a fresh debug APK, and retry the exact same Dado WGT in Tizen Archive Manager. Share the complete refusal text from the app, including both `pkgcmd output` sections. If the original app's `-24` was from the same Dado file, record that package SHA-256 too so both results are tied to the identical artifact.


### Dado 1.0.0 raw pkgcmd result – 2026-12-14

- **Exact control package:** Dado 1.0.0, WGT, package ID `YKqMrA6DuB`; Tizen Archive lists it as Installable, Tizen API 4.0, Galaxy Store (public) distributor signature. Archive SHA-256: `a800ccd413a6c25b9de6e4f6a7b64bab354aae456a0d49cf9f629717b65cb759`.
- **Mount attempt (`pkgcmd -i -t wgt -p <path> -w`):** `key[error] val[-24]`, `key[end] val[fail]`, `processing result: Image error [-24]`; elapsed 31,174 ms. The callback reports `pkgid[]` empty, so this attempt failed before the package manager reported the package ID.
- **Standard retry (`pkgcmd -i -t wgt -p <path>`):** package ID `YKqMrA6DuB` was recognized and progress reached 21%, then `key[error] val[-27]`, `error message: Side loading error`, `processing result: Undefined Error [-27]`; elapsed 991 ms.
- **Interpretation:** This confirms that the two install modes fail at different stages. The mount path fails with -24 before reporting a package ID; the ordinary path reads/recognizes the WGT but is refused with -27. The exact same Dado package installs, uninstalls and runs through Galaxy Wearable / Gear S PlugIn. Wi-Fi transport and SDB authorization are therefore not the remaining failure point. The output does not establish whether the mount failure is caused by Gear S3/Tizen 4 package-manager behavior, staging-path semantics, or another mount-specific condition.
- **Cross-check:** Tizen Archive's Dado record recommends `pkgcmd -i -t wgt -p <path> -w` and lists the public Galaxy Store signature as Installable. It records SHA-256 `a800ccd413a6c25b9de6e4f6a7b64bab354aae456a0d49cf9f629717b65cb759`. The user's raw output does not include a local-file hash, so identity with that exact archive artifact remains to be verified.
- **Do not:** Add more retries, weaken signature checks, modify certificates/signatures, or automatically uninstall packages. The ordinary -27 retry is not a viable substitute for the store/mount path for this package.
- **Next:** Verify the downloaded WGT SHA-256 against the archive digest; then compare the exact Gear S3 staging path and invocation with a known-good, independently documented Gear S3 workflow before changing implementation. Keep PR #25 open and unmerged until a valid control installation succeeds over Wi-Fi.

### External source audit – follow-up register (2026-12-14)

This section consolidates every actionable finding and improvement proposal from the independent source-only audit. Items remain tracked here until explicitly completed or rejected with a reason. The audit did not build the project, run tests, inspect a live Gear S3, or establish the root cause of the installation refusal.

#### High priority – correctness and diagnostics

- **TODO – Classify local staging failures correctly:** `WatchInstaller.prepareDirectory()` currently throws a general `IOException`. `WifiWatchGateway.withWatch()` maps general `IOException` to `SdbError.UNREACHABLE`, so a watch-side staging/preparation failure may be reported as a disconnected watch. Introduce a dedicated preparation exception and convert it to `WatchOutcome.Refused(null, ...)` before the generic I/O handler. Add a gateway regression test. Keep genuine socket/network I/O mapped to unreachable.
- **TODO – Correct remote-path redaction:** Current `REMOTE_PATH` regex is broad and may corrupt non-path text, including URI-like strings and ordinary slash-separated tokens. Replace it with narrow matching for known remote staging paths or redact only exact configured/custom remote paths. Preserve package-manager messages and Tizen URLs. Add tests for staging paths, custom paths, `http://tizen.org/...`, and ordinary text such as `a/b`.
- **TODO – Capture bounded staging context before cleanup:** Add read-only diagnostics for the selected staging directory and staged package immediately before install/cleanup: actual chosen directory, directory existence/permissions, package file existence/size/permissions, and only the minimum required ownership/access information. Bound output and avoid collecting phone paths, usernames, device identifiers, or unrelated system details. Do not change permissions of existing directories.
- **TODO – Test fallback staging path with realistic filesystem behavior:** Existing tests should verify that shell preparation commands and directory selection behave correctly, not merely assert command substrings. Use a focused fake service or temporary-directory abstraction where feasible. Preserve the rule that custom paths do not silently fall back.
- **TODO – Preserve error provenance:** Review `standard.code ?: mounted.code`; the top-level result currently prefers the standard attempt code even when both attempts fail. Keep the final code/message clearly associated with the final attempt while retaining both attempt codes and outputs in structured diagnostics. Do not collapse distinct error causes.

#### Medium priority – robustness and usability

- **TODO – Handle missing parsed package-manager status deliberately:** Evaluate whether a mount attempt that emits usage/error text but no parsed `key[error]` should permit the one normal-install attempt. Define exact eligible output conditions first; do not retry arbitrary transport failures or unknown outcomes.
- **TODO – Reduce diagnostic UI payload:** The current diagnostic payload can reach 16 KiB per attempt and the combined message can approach 32 KiB. Consider a concise primary error plus a separate expandable/copyable diagnostic-details field. Keep output bounded and preserve useful raw lines.
- **TODO – Avoid wasting diagnostic buffer on progress lines:** Consider excluding repetitive `install_percent` lines from the raw-output budget while retaining start/error/end/result lines and the truncation marker.
- **IN PROGRESS – Strengthen tests:** Coverage now includes fallback/custom-directory behavior, cleanup, both retry outcomes, missing status codes, attempt-code provenance, redaction and staging diagnostics. A more realistic filesystem-backed staging test remains open.
- **TODO – Review plan/documentation consistency:** Keep this plan, README, architecture documentation, and PR description aligned with the actual staging paths, retry rules, CI state, and hardware-test evidence. Clearly distinguish source review, automated CI, APK build, emulator tests, and physical Gear S3 tests.
- **TODO – Localize new user-visible diagnostics:** Route any new UI labels/help text through Android string resources. Do not add hard-coded user-facing English copy to Kotlin UI code.

#### Investigation proposals – Gear S3 / Tizen 4.0.0.7

- **IN PROGRESS – Compare with official SDB tooling:** Install the exact same WGT on the Gear S3 using the official Samsung/Tizen `sdb install` workflow from a computer, recording the exact command and complete output. This is a diagnostic comparison only; do not treat it as an alternative app feature or security bypass.
- **TODO – Verify package identity:** Calculate SHA-256 of the locally downloaded Dado WGT and compare it with the Tizen Archive digest `a800ccd413a6c25b9de6e4f6a7b64bab354aae456a0d49cf9f629717b65cb759` before comparing results across tools.
- **TODO – Inspect staging state safely:** If the official tooling comparison does not isolate the cause, capture read-only `id`, `ls -ld` for the selected staging directory, `ls -l` for the staged WGT, and `pkgcmd` usage/help if supported. Keep output minimal and anonymized.
- **TODO – Verify Tizen 4 staging assumptions:** Confirm whether `/opt/usr/apps/tmp` and the fallback `/home/owner/share/tmp/sdk_tools` are valid/readable for the actual Gear S3 Tizen 4.0.0.7 install context. Do not infer support from Tizen 2.x/3.x forum posts or newer-device fixtures.
- **TODO – Compare execution context:** Determine, where safely observable, whether Galaxy Wearable/Gear S PlugIn uses a privileged install context unavailable to SDB shell. Treat this as a hypothesis until evidence supports it.
- **Decision – Retry policy remains fixed:** Keep one normal `pkgcmd -i` retry only for the currently defined retryable codes. Do not add retry cascades, automatic uninstall/downgrade, certificate injection, signature modification, package rewriting, or any security-policy bypass.
- **Decision – No remembered per-device mode suppression yet:** Do not persist a rule to skip `-w` on a device until the Tizen 4 behavior is verified and the effect on store-signed packages is understood.

#### Audit limitations and verification gates

- The external review was source-only and partly overlapped with earlier review work. It did not establish runtime correctness or the cause of the Gear S3 refusal.
- Every TODO above requires a code/test/documentation change or an evidence-backed rejection before removal from this register.
- PR #25 remains OPEN and unmerged. Do not merge until the source corrections are reviewed, required CI is green, and the controlled Gear S3 test provides a defensible result. A successful hardware install is not guaranteed by passing CI.

### Audit follow-up implementation – 2026-12-14

- **DONE – Staging exception classification:** Added public `InstallPreparationException` for the no-writable-staging-directory condition. `WifiWatchGateway.install()` catches it before the generic `IOException` handler and returns a package refusal with no package-manager code, instead of incorrectly reporting the watch as unreachable. The exception is public because the core and app are separate Gradle modules.
- **DONE – Regression coverage:** Updated the no-usable-directory and custom-directory tests to assert the dedicated exception. The gateway conversion is implemented directly in the install block; a dedicated gateway-level test remains desirable if the existing test setup can instantiate the Android gateway without disproportionate scaffolding.
- **DONE – Narrow path redaction:** Replaced the broad absolute-path regex with exact matching of a filename directly under the configured, default, or legacy staging directory. This avoids corrupting Tizen URLs and ordinary slash-separated text while still hiding staged package paths.
- **DONE – Redaction regression test added:** Verifies that a staged WGT path is hidden while `http://tizen.org/category/wearable_clock` and ordinary text `a/b` remain intact.
- **IN PROGRESS – Validation:** These changes are committed to the PR #25 branch. The workflow-run lookup returned no runs for the latest API-created commits at the time of this update; this is not a passing CI result. Recheck Actions after GitHub has registered the commits, and run the complete checks before treating the changes as verified.
- **TODO – Remaining audit register:** Realistic filesystem-backed staging tests, broader test strengthening, documentation consistency, localization review, gateway-level exception coverage, and final security/privacy review remain open. Staging context, structured error provenance, missing-code retry policy, progress-buffer optimization and expandable diagnostic UI are completed in the follow-up entries below.

- **CI update:** Latest branch head `abd2ec0fab21b81d06b490e0b178a6ce51c9580d` has PR workflow runs `check` #138 (run ID `49409542251`) and `Build test APK` #35 (run ID `49409542270`) queued. Neither is verified green yet.

### Audit follow-up implementation – staging context and CI – 2026-12-14

- **DONE – Read-only staging context:** Before the first package-manager attempt, the installer now records `ls -ld <selected-directory>` and `ls -l <staged-package>`. Output is capped at 2 KiB, appended only to refusal diagnostics, and passed through the known staging-path redactor. No ownership changes, chmod changes, or other mutations are performed by these diagnostic commands.
- **DONE – Regression coverage:** The installer test now verifies the extra read-only command and checks that permissions/context are included in a failed install diagnostic. Existing command order and cleanup assertions remain in place.
- **IN PROGRESS – CI reproducibility retry:** On the earlier PR merge commit, the main `check` job passed, including unit tests, lint, localization check, and API 26/35 instrumentation tests. The reproducible build job failed while Gradle resolved `org.jetbrains.kotlin.jvm:2.4.21`; the plugin version is published, so the log does not establish a bad version declaration and may reflect repository/network resolution. The failed job was re-run; it is still running at the last check. Build test APK #35 passed on that earlier commit.
- **TODO – Revalidate latest branch head:** The above run checked out merge commit `01b764f0d4989896c676264b23732e4343bd3fd1`, whose PR head was `abd2ec0fab21b81d06b490e0b178a6ce51c9580d`. It predates the subsequent staging-diagnostics commits. CI must run and pass on the current PR head before the implementation is treated as verified.
- **DONE – Error provenance:** `PkgcmdResult` exposes `mountCode` and `standardCode`; `code` remains the standard attempt's code when present, otherwise the mount attempt's code. See the first-release audit follow-up below.

### PR #25 validation update – 2026-12-15

- **DONE – Latest automated validation:** PR #25 head `50f50a2f6c617228f4fa529464b1941e5cc2d524` has a successful `check` job (run `49412462660`, job `152095134103`). Unit tests, lint, aapt2 cross-check, localization validation, and Android instrumentation tests on API 35 and API 26 all completed successfully.
- **DONE – Reproducible build:** The same run's `reproducible` job (job `152103148596`) passed, including two clean release builds with identical outputs.
- **DONE – Test APK build:** Build test APK run `49412462861` completed successfully.
- **Status:** Automated validation is green for the current PR head. This does not validate installation on physical Tizen hardware.
- **BLOCKED – Gear S3 Wi-Fi installation:** Existing physical-device results still show `-24` for mount installation and `-27` for standard side-loading on valid packages. The TransGear `-12` result is a separate expired-signature refusal. No evidence currently establishes a code-only fix.
- **Next:** Verify the local Dado WGT SHA-256 against the recorded archive digest, then compare installation of that exact file using official Samsung/Tizen `sdb install` on the Gear S3. Keep PR #25 open and unmerged until the comparison is recorded and reviewed.


### Official SDB comparison – Dado 1.0.0 – 2026-12-15

- **DONE – Package identity:** The local file `Dado_1.0.0_a800ccd4.wgt` has SHA-256 `a800ccd413a6c25b9de6e4f6a7b64bab354aae456a0d49cf9f629717b65cb759`, matching the Tizen Archive digest exactly.
- **DONE – SDB connection:** The Gear S3 Frontier (SM-R760) was connected over Wi-Fi using official Tizen Studio SDB at `192.168.178.44:26101`; `sdb devices` reported the device as `device`.
- **DONE – Official SDB install comparison:** Running `sdb install` with that exact WGT transferred all 161,384 bytes successfully to `/home/owner/share/tmp/sdk_tools/Dado_1.0.0_a800ccd4.wgt`. The package manager recognized package ID `YKqMrA6DuB`, reached 21% progress, then returned `Side loading error [-27]`.
- **Assessment:** The official SDB route reproduces the same standard-install failure as Tizen Archive Manager's ordinary `pkgcmd -i` fallback. This rules out the Android app's SDB transport, its file transfer, and its own staging implementation as the sole cause of the final `-27` refusal. The WGT is byte-for-byte identified by SHA-256 with the archive artifact. The failure occurs after the watch-side package manager recognizes the package and begins processing it.
- **Important distinction:** The official `sdb install` comparison exercises the ordinary side-loading path; it does not test the `pkgcmd -w` mount/store path. The earlier `-24` mount failure remains a separate unresolved behavior. Galaxy Wearable / Gear S PlugIn successfully installs and runs the same package, so the two delivery routes evidently have different authorization or package-manager contexts. The precise mechanism is not yet established.
- **Decision:** Do not add more retries or change signature/certificate validation. Do not treat this as an Android-only defect. Preserve both failure modes in diagnostics and investigate the difference between the SDB side-loading context and Samsung's Galaxy Wearable delivery path using documented, non-bypass methods.
- **Status:** Official SDB comparison **DONE**; Wi-Fi installation through Tizen Archive Manager remains **BLOCKED** on Gear S3/Tizen 4.0.0.7. PR #25 remains OPEN and unmerged.
- **Next:** Reassess PR #25's scope and code changes against this evidence. The current hardware evidence does not justify claiming that the implementation fixes Gear S3 Wi-Fi installation; keep the PR open pending a decision on whether to retain the diagnostics/staging improvements as a separate reliability change or continue a narrowly scoped investigation of the install-context difference.

### Official SDB comparison and reassessment – 2026-12-15

- **DONE – Exact package identity:** The local Dado 1.0.0 WGT SHA-256 matches the Tizen Archive digest exactly.
- **DONE – Official SDB control:** Official Tizen Studio `sdb install` successfully transferred the same 161,384-byte WGT to the Gear S3. The watch package manager recognized package ID `YKqMrA6DuB`, reached 21%, then returned `Side loading error [-27]`.
- **Assessment:** The same ordinary side-loading failure occurs outside Tizen Archive Manager. The Android app's SDB transport and file transfer are therefore not the sole cause. Galaxy Wearable succeeds with the same package, indicating a difference in installation context or package-manager route; its exact mechanism remains unverified.
- **Important scope boundary:** The official `sdb install` test exercises ordinary side-loading, not the `pkgcmd -w` mount/store path. The mount failure `-24` remains independently unresolved.
- **Decision:** Do not add retries or weaken/alter package signature validation. Retain bounded diagnostics and safe staging behavior as independently useful reliability improvements, but do not describe PR #25 as fixing Gear S3 Wi-Fi installation.
- **CI update for commit `48a06311841cac3ab1ffba61c35775e1fac5618f`:** The `check` workflow failed before compilation/tests because Gradle could not resolve plugin marker `org.jetbrains.kotlin.jvm:2.4.21` from Google, Maven Central, or the Gradle Plugin Portal. Localization self-test and scan passed. The reproducible job was skipped. The separate debug APK workflow was still running when inspected; its result must be checked before distributing an APK.
- **Next:** Diagnose the plugin-resolution failure without changing the Kotlin plugin version speculatively; then rerun the complete CI on the latest PR head. Keep PR #25 open and unmerged pending CI and scope review.

### Build-tool compatibility correction – 2026-12-15

- **DONE – Compatibility review:** The project pins Kotlin Gradle Plugin 2.4.21 and Android Gradle Plugin 9.5.0 while the Gradle Wrapper was set to 9.8.2. JetBrains documents Kotlin Gradle Plugin 2.4.21 support through Gradle 9.7.0; Android Gradle Plugin 9.5.0 requires Gradle 9.6.0 or newer. The supported intersection is therefore Gradle 9.6.x–9.7.0.
- **DONE – Minimal correction:** Changed the wrapper to Gradle 9.7.0 and updated `distributionSha256Sum` to the official Gradle checksum. No plugin versions or application source were changed.
- **Validation required:** The previous CI failure occurred during plugin marker resolution, before Gradle could report a runtime compatibility error. The wrapper mismatch was an independently verified compatibility defect, but it is not yet proven to be the cause of the repository-resolution failure.
- **Next:** Run the full PR workflows on the new head. If plugin resolution still fails, inspect repository/network resolution separately; do not change Kotlin or AGP versions without a specific failure.

### Dependency-verification correction – 2026-12-15

- **DONE – Root cause identified:** After moving to Gradle 9.7.0, the build resolves `org.jetbrains.kotlin:kotlin-reflect:2.4.0` for the Kotlin Gradle plugin classpath. The dependency-verification file contained entries for Kotlin Reflect 1.6.10 and 2.4.10, but not 2.4.0. Both the JAR and POM were therefore rejected as missing trusted checksums; this is a verification-metadata gap, not a failed artifact signature or evidence of tampering.
- **DONE – Narrow fix:** Added SHA-256 checksums for `kotlin-reflect-2.4.0.jar` and its POM. Values were cross-checked against JetBrains' Kotlin verification metadata and an independent published verification-metadata file. No dependency verification was disabled.
- **Next:** Confirm the exact checksums in CI and run all checks, instrumentation tests, reproducible build, and debug APK build on the new head. If further missing dependencies appear, add only independently verified checksums.


### PR #25 final CI and scope reassessment – 2026-12-15

- **DONE – Current-head CI:** Commit `11659d7a789e65b1621bb445602adf57a1999b39` passed the complete `check` workflow (run `49422605866`): unit tests, lint, aapt2 cross-check, localization validation, and Android instrumentation tests on API 35 and API 26.
- **DONE – Reproducibility:** The same workflow's `reproducible` job passed; two clean builds produced identical outputs.
- **DONE – Debug APK:** Build test APK workflow `49422605933` completed successfully, including APK upload.
- **DONE – PR scope correction:** PR #25 title and description now identify staging reliability and bounded diagnostics as the scope. They explicitly state that Gear S3 Wi-Fi installation is not fixed and document the official SDB comparison.
- **BLOCKED – Hardware installation:** Gear S3/Tizen 4.0.0.7 still rejects the tested valid WGT through both app and official SDB side-loading paths (`-27`); mount installation separately reports `-24`. Galaxy Wearable succeeds with the same package. The underlying installation-context difference is not established.
- **Decision:** Keep PR #25 open and unmerged. Automated validation is complete; do not expand retries or alter signature validation. Review remaining code-quality items separately before deciding whether to merge the staging/diagnostics improvements.
- **Next:** Perform a focused review of the current PR diff for correctness and security, especially staging directory creation/fallback, output redaction, and cleanup behavior. Then address only concrete defects and update this plan.

### First-release audit follow-up – 2026-12-15

- **DONE – Structured install error provenance:** `PkgcmdResult` now exposes `mountCode` and `standardCode` separately when the two install paths are attempted. The existing `code` remains the primary UI code: on a failed two-stage install, use the standard attempt's code when present, otherwise the mount attempt's code. A successful standard retry remains successful and does not inherit the failed mount code as its primary error.
- **DONE – Missing status code policy:** A mount attempt without a parsed status code is treated as an unclassified refusal and is not retried. This is deliberately fail-closed; no retry inference is made from arbitrary output text.
- **DONE – Diagnostic buffer efficiency:** Parsed install-progress lines are no longer copied into the 16 KiB raw diagnostic buffer. Progress callbacks still receive their percentages; package-manager status/error lines remain available.
- **DONE – Regression coverage added:** Tests cover separate mount/standard error codes, missing-code no-retry behavior, and exclusion of progress lines from raw diagnostics.
- **DONE – Diagnostic UI separation:** Wi-Fi refusal rows now show only the primary error summary by default. Full watch diagnostics are behind a show/hide control and rendered in a selectable text container, so large package-manager output no longer expands every queue row automatically. A Compose regression test covers the collapsed and expanded states.
- **IN PROGRESS – Validation:** These changes are on PR #25 branch `fix/wifi-wgt-install-path`; rerun complete CI on the resulting head before treating them as verified.
- **TODO – First-release identity gate:** Review the current Android application ID `dev.tizenarchive.manager` for developer-privacy acceptability before the first public release. The ID is already recorded as the long-term identity in this plan, so do not change it without an explicit decision; after release, changing it would publish a different Android app.
- **TODO – Release metadata gate:** Confirm Fastlane changelog coverage for the actual release `versionCode` (currently 6), verify all required English store metadata and screenshots, and ensure the first release notes accurately describe tested functionality and Wi-Fi limitations.
- **TODO – Final release verification:** Build a signed release APK with a maintainer-controlled key, independently verify its package ID, version, SHA-256 and signing-certificate fingerprint, then publish only after privacy review of the APK, metadata, Git history and release assets.

- **DONE – First-release changelog accuracy:** Confirmed the English changelog exists for the current `versionCode = 6`. Removed the unsupported claim that Wi-Fi installation compatibility was improved; the notes now identify Wi-Fi/SDB as experimental and state the observed Gear S3 result. The changelog remains below Fastlane's 500-byte limit.
- **DONE – README hardware evidence:** Updated the Gear S3 test note with the controlled Dado WGT comparison: mount `-24`, standard SDB `-27`, official Tizen Studio SDB reproducing `-27`, and Galaxy Wearable succeeding with the same package. The unresolved difference between install contexts is explicit.
- **TODO – F-Droid metadata:** The checked recipe still points to the upstream repository and old application identity. F-Droid is deferred, but the recipe must be rebased to the fork's final package ID, source repository, release artifact and signing fingerprint before resubmission; do not submit the current recipe as the fork.

### Public-release privacy gate – 2026-12-15

- **BLOCKED – Git history author metadata:** A review of all 160 commits currently reachable from `main` found 43 commits authored under the legacy developer identity. The associated author metadata includes a non-GitHub contact address. This is already public; changing future commit settings does not remove historical metadata. No history rewrite or force-push has been performed.
- **BLOCKED – Android application identity:** The current `applicationId` contains the same legacy personal alias. Confirm or replace it before the first release; changing it after publication would create a different Android app and prevent normal in-place updates.
- **Security decision:** Do not publish a release while these two privacy gates remain unresolved. History cleanup would require a coordinated rewrite of affected branches/tags and careful preservation of upstream contributor attribution; obtain explicit approval before any force-push or ruleset change.

### Archive source and refined error-code interpretation (2026-12-15)

- The user confirms Camera Controller, CatchThemAll and TransGear were all downloaded from the public Tizen Archive catalog, including its paginated app listings. Do not request these files from the user as the first step; use the archive's package/version detail records and signature analyzer where accessible.
- Tizen Archive states that packages are stored exactly as released by their authors, with original signatures. Its public read-only MCP service can search the catalog and return package/version metadata and signature verdicts, but does not provide package file bytes.
- Error -4 is not uniquely diagnostic. Samsung's baseline SDK troubleshooting documents a package API version higher than the platform version as one cause. Tizen installation troubleshooting also documents "Load archive info fail" under the same "Operation not allowed [-4]" summary. Therefore inspect the detailed error message line before assigning an API-compatibility cause.
- Error -27: A Gear S3 report shows "Side loading error" alongside "Undefined Error [-27]". This supports the package-manager classification as side-loading refusal, but does not prove a single cause for every package.
- Error -12: Tizen tooling documents detailed sub-causes including invalid certificate chain (<-3>), device not registered (<-30>), and non-trusted certificate (<-32>). The summary "Check certificate error [-12]" alone cannot distinguish them. TransGear's archive record identifies an unknown distributor CA (GEAR2 DEVELOPER Public CA Class) and expired certificate dates, making signature trust the strong candidate for that package.
- Do not retry -4, -12 or -27 with the -24 fallback. Preserve the watch's original code and detailed output; explain only confirmed sub-causes.
- **IN PROGRESS:** Use the archive's package detail records for Camera Controller and CatchThemAll to compare API/profile/signature metadata. For TransGear, retain the archive's "Not verified" verdict and unknown distributor CA as evidence, not as a guaranteed complete diagnosis.
- **TODO:** For future real-device reproduction on the current diagnostic build, expand the watch refusal details and capture the full output for each test. This will reveal whether the watch supplies the specific sub-cause above the summary line.
