# Publishing downloadable Android releases

The stable download is always:

**https://github.com/aarsh21/open-factor/releases/latest/download/open-factor.apk**

A CI artifact is not a published app release. `.github/workflows/open-factor-release.yml` attaches the signed original-media APK to the repository's **Releases** section, along with `SHA256SUMS`, the media-verification receipt, the public signing-certificate receipt and `whats-new.json`. Installed apps update themselves from these files: see [Updates](UPDATES.md). Never rename or remove them.

## Normal release

1. Increase **both** `versionName` and `versionCode` in `openfactor/app/build.gradle.kts`. Stable names use `major.minor.patch`, and the code follows from the name: 0.23.0 is 2300000. The numbers after it are for its nightlies, and `python3 tooling/check.py` says which code belongs to a version.
2. Add reviewed changes, update/backup guidance and known limitations in `docs/open-factor/releases/v<version>.md`. If `releases/next.md` exists, it already holds them: rename it. Update the README's versioned release link. Add the same changes, shorter, at the top of `openfactor/app/src/main/assets/whats-new.json`; `python3 tooling/check.py` fails while any of these disagree. Do not invent artifact hashes or verification results before the build runs; attached CI-generated receipts identify the actual APK.
3. Merge the reviewed changes into `main`.
4. The complete **Open Factor Android** push workflow must pass for the current main commit: build/unit/lint/public-APK checks and the API26/API35 device matrix. It runs on **every** push to main, including docs-only commits, so a later commit can never leave a version bump without a release run. When nothing but `docs/`, `site/`, `promo/` or a root Markdown file differs from the last main commit that passed, the app is the same one, so the run only checks the words (`tooling/check.py`) and finishes without building and testing the app again (`tooling/ci_app_unchanged.py`). Whenever that comparison is not possible, everything runs.
5. Its successful completion starts **Open Factor Release**. The release workflow resolves the *current* main commit (not necessarily the one that triggered it) and requires that exact commit's successful push CI. It builds the original-media variant, runs release unit tests and lint, signs it, verifies the packaged assets and certificate, then creates `v<version>` targeting that main commit with a direct APK download in its notes.

Already published versions with an uploaded APK are left unchanged. Incomplete/draft releases, missing release notes, stale/non-main commits, failed CI, missing credentials, invalid media and non-increasing versions fail or skip rather than overwrite an existing download. Unversioned/docs-only merges do not create duplicate releases. Stable releases are published one after another, and so are nightlies. A nightly and a stable release can be published at the same time: they have different tags, and a nightly is never the latest.

If main has advanced past the triggering commit, the run releases the newer main commit when its CI has already passed. If that CI is still running (before the build, or when main advances during the build), the run skips: that CI's success starts the release run that owns publication. If the current main commit has no running or successful push CI (it failed, or was pushed with `[skip ci]`), the run **fails** instead of silently stranding the version: rerun that CI or push a fixing commit. Never push to main with `[skip ci]`.

Before publishing, the gate also requires that no tag `v<version>` exists unless it already points (after dereferencing annotated tags) at the commit being released, and it re-checks this immediately before `gh release create`, which would otherwise reuse a stray tag and ignore `--target`. Existing releases are looked up across every page, including drafts.

The workflow never publishes from a PR or fork workflow run. Manual dispatch is restricted to `main` and requires successful full push CI for the same commit. No untrusted PR artifacts are consumed by the signing job. The release workflow itself must be merged into the default branch before GitHub can trigger it.

## Nightly releases

Every night at 02:00 in India the same workflow publishes what `main` has on top of the last stable release, as a GitHub **pre-release** such as `v0.22.1-nightly.4`: 0.22.1 with four commits. It has the same package and signature as the stable app, so it installs over it. To make one at once:

```sh
gh workflow run open-factor-release.yml --ref main -f channel=nightly -f verify_only=false
```

- Started by hand, it needs the Android CI of the current main commit to have passed already. A night that finds that CI still running leaves the nightly to the next night.
- It passes the same gates as a stable release: the full Android CI of that exact commit, release unit tests, lint, media, version and certificate checks.
- Nothing is published when only words changed since the last stable or nightly release, or while a stable version is still waiting for its release.
- It never becomes the *latest* release. The download link above, the website and the app keep offering the stable version. The app counts a nightly as the version it is built on, so it offers the next stable one, and never another nightly.
- Android refuses to install an older version code over a newer one. Someone who wants to leave a nightly before the next stable release has to export a backup, remove the app and restore the backup in the stable one.
- Write what is coming in `docs/open-factor/releases/next.md`. Nightlies show it above their list of commits. `tooling/nightly.py` decides and names them.

## Signing credentials

These repository Actions secrets are configured with the existing, persistent release identity:

- `OPENFACTOR_RELEASE_KEYSTORE_BASE64`: base64-encoded keystore with alias `open-factor`.
- `OPENFACTOR_RELEASE_KEYSTORE_PASSWORD`: its password.

The current certificate SHA-256 is `26d674e28f0df6bfe2fe4a9fc4e2fed332621521d2459331eea645c944e22505`. Both the baseline and finished APK must match it. Changing keys breaks normal in-place updates and requires an explicit migration decision.

Secrets are exposed only to the trusted-main signing step, which runs after the Gradle build, unit test and lint step has finished and its Gradle/Kotlin daemons have been stopped, so no signing material exists on disk while Gradle or its plugins run. The signing step only runs `zipalign` and `apksigner`: it writes private temporary files with restrictive permissions, removes secret values from its environment after materializing them, and deletes the files right after signing and again with an EXIT trap. Verification, checksums and publication follow in steps without the secrets. An earlier step checks only whether both secrets are configured, so missing credentials fail before the build. These CI steps mirror `tooling/build_media_release.sh`, which remains the local one-command build; keep the two in step.

The GitHub token is given only to the steps that call `gh`, not to the whole job. The signing job restores no Gradle cache from an earlier run (`cache-disabled`), so it builds everything itself, and every third-party action in all workflows is pinned to a full commit SHA with its version in a trailing comment; update pins deliberately by resolving the new tag's commit. Keystores/passwords are never committed, included in release assets or included in uploaded build evidence. Keep an independent secure backup of the existing signing material; repository secrets are not a recovery mechanism.

## Original-media bootstrap

The ignored source reference pack is not available on hosted runners. Instead, the release workflow uses the reviewed **0.8.0** APK, pinned to SHA-256 `2c804aebbe3877edc7a728348422e05890fa0a47389fa14760e8ce4f23fb941c`, as a static-media input. After signature/checksum validation, the full media verifier checks its manifest and backend video identities before only manifest-listed static assets are staged. The original provenance manifest and asset bytes are preserved, and no APK code is reused. Videos remain streamed/cached, not bundled.

This pin is deliberately not the moving `latest` release. Media changes require a reviewed baseline and verifier update. See [media packaging](MEDIA-PACKAGING.md).

Local builds can exercise the same path:

```sh
export OPENFACTOR_MEDIA_PACK_APK=/absolute/path/to/downloaded/open-factor.apk
export OPENFACTOR_MEDIA_PACK_SHA256=2c804aebbe3877edc7a728348422e05890fa0a47389fa14760e8ce4f23fb941c
# Also supply ANDROID_HOME, OPENFACTOR_KEYSTORE and OPENFACTOR_PASSWORD_FILE privately.
bash tooling/build_media_release.sh
```

The optional input variables must be supplied together. Without them, the existing local original-static staging path is unchanged. Source builds do not accept this static-only reuse option.

## Verify without publishing / recover a failed run

The manual workflow defaults to **verify only**: it builds, signs, validates and uploads an Actions artifact without creating or replacing a GitHub Release, even for a version already published.

```sh
gh workflow run open-factor-release.yml --ref main -f verify_only=true
```

To retry an unpublished version after fixing a transient failure, dispatch with `verify_only=false` or rerun the failed release job. A real publication still requires a new version and passing CI for the exact current main commit. If a run failed because the current main commit has no successful push CI, rerun that CI (its success starts a release run) or push a fixing commit. If a tag/release was partially created, inspect it and repair it deliberately; this workflow does not delete tags, clobber release assets or silently change an existing APK. Do not create a replacement signing identity to work around missing secrets.

## Local verification of this automation

- All **17 Python tooling tests** passed with the explicitly supplied public baseline APK. This includes path/duplicate/digest/boundary/output-ownership rejection and real full-manifest reuse. Without the optional public-baseline environment variable, that one integration case skips.
- The local signed-release build succeeded using only the pinned downloaded APK for static media. All **3,394** media files and the complete provenance manifest were byte-identical to the baseline; the output retained the existing signing certificate. The produced APK matched the published 0.8.0 hash in this local build.
- Release unit tests/lint and shell/YAML syntax checks were exercised. Hosted-runner signing/publication is not established by these local checks; inspect the **Open Factor Release** workflow's result after merge or a verification-only dispatch.
