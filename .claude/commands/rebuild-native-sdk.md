# Rebuild Native SDK

Pull the latest libnunchuk changes, rebuild the native SDK AAR, publish to local Maven, then build and install the debug APK on the connected device.

## Instructions

Execute the following steps sequentially. Stop and report if any step fails.

> **Do NOT bump the native SDK version for debug rebuilds.** Keep `VERSION` in
> `nunchuk-android-nativesdk/build.gradle` and `nativeSdk` in
> `my-android/gradle/libs.versions.toml` unchanged — republish over the same
> version. Bumping to a version that only exists in local Maven breaks the build
> for anyone who pulls without rebuilding. Because a same-version republish can be
> served stale from the Gradle cache, force a refresh in Step 4 with
> `--refresh-dependencies` (or the app may keep using the previously cached AAR).

> **Publish under the version the app consumes.** If nativesdk's `VERSION` differs
> from my-android's `nativeSdk` (e.g. someone already landed a "Release x.y.z"
> commit on nativesdk), temporarily set `VERSION` to the app's `nativeSdk` value
> for `./gradlew publish`, then `git checkout -- build.gradle`. Never edit
> `libs.versions.toml` to match nativesdk — version bumps happen only at release.

## Hotfix mode

When the request is a **hotfix** for the lib (e.g. a libnunchuk security/bug fix
that has to reach testers), do this instead of the dev flow below:

1. **my-android**: `git checkout main && git pull --ff-only origin main` (working tree
   must be clean — stop and ask otherwise). Tell the user which branch they were on.
2. **nativesdk**: `git checkout main && git pull --ff-only origin main`.
3. **libnunchuk**: `git fetch origin && git checkout origin/main`, then
   `git submodule update --init --recursive` so the related dependencies
   (`contrib/*`) match the pinned hashes. Leave pre-existing local edits inside
   `contrib/*` (Android build patches) alone.
4. Build + publish as in Steps 2–3 (respect the version rule above).
5. **Update the submodule hash** in nativesdk: `git add src/main/native/libnunchuk`,
   commit `Bump libnunchuk to <short-sha>: <reason>`, and `git push origin main`
   (GitLab only — never `github_origin`).
6. Instead of installing, **build and distribute Development Debug to Firebase**:
   ```bash
   cd /Users/mega_lh/MyProject/my-android && FIREBASE_TOKEN=$(sed -n 's/^firebase.token=//p' local.properties) ./gradlew :nunchuk-app:assembleDevelopmentDebug :nunchuk-app:appDistributionUploadDevelopmentDebug --refresh-dependencies
   ```
   Report the Firebase release link.

### Step 1: Pull latest libnunchuk

```bash
cd /Users/mega_lh/MyProject/nunchuk-android-nativesdk/src/main/native/libnunchuk && git pull
```

Report what changed (files count, insertions/deletions). If already up to date, say so and continue.

### Step 2: Build native SDK AAR

```bash
cd /Users/mega_lh/MyProject/nunchuk-android-nativesdk && ./gradlew assembleArm64_v8aRelease
```

Use a 10-minute timeout. Check the last lines of output to confirm `BUILD SUCCESSFUL`. If the build fails, stop and show the error.

### Step 3: Publish to local Maven

```bash
cd /Users/mega_lh/MyProject/nunchuk-android-nativesdk && ./gradlew publish
```

Confirm `BUILD SUCCESSFUL`.

### Step 4: Build debug APK and install the Nunchuk app

Install the Nunchuk app (`:nunchuk-app`) — NOT the native SDK's test app. Always target the module + flavor explicitly so the task can't be misrouted if cwd shifts.

The app has product flavors (`development`, `production`); `installDebug` alone is ambiguous. Use the `development` flavor for dev work:

```bash
cd /Users/mega_lh/MyProject/my-android && ./gradlew :nunchuk-app:installDevelopmentDebug --refresh-dependencies
```

Use a 10-minute timeout. Confirm the APK was installed on the device. The
`--refresh-dependencies` flag ensures the republished (same-version) native AAR
is picked up instead of a stale cached copy.

### Summary

After all steps complete, report a brief summary:
- libnunchuk changes pulled (or "already up to date")
- Native SDK version published
- APK installed successfully (or failure details)
