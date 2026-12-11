# Verifying a release

English | [简体中文](verifying-releases.zh-CN.md)

The app handles identity documents, so a tampered APK could send what it reads anywhere. Check
the APK on a computer before you install it. The commands below use version 1.0.0; replace it
with the release you downloaded.

## What a release contains

`.github/workflows/release.yml` attaches three files to every GitHub release from 1.0.0 on:

| File                          | What it is                                                                  |
| ----------------------------- | --------------------------------------------------------------------------- |
| `idcard-ocr-vX.Y.Z.apk`       | The signed release APK (`arm64-v8a`)                                        |
| `sbom.cdx.json`               | CycloneDX SBOM of the release runtime classpath (`releaseRuntimeClasspath`) |
| `SHA256SUMS.txt`              | SHA-256 of the APK and the SBOM                                             |

All three are covered by a GitHub build provenance attestation (Sigstore), recorded by the
workflow run that built them. The withdrawn 0.x release had none of this; do not install it
([SECURITY.md](../SECURITY.md#legacy-versions-0x)).

## 1. Checksum

```sh
v=1.0.0
base="https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card/releases/download/v$v"
curl -fsSLO "$base/idcard-ocr-v$v.apk"
curl -fsSLO "$base/SHA256SUMS.txt"
sha256sum -c SHA256SUMS.txt --ignore-missing    # macOS: shasum -a 256 -c SHA256SUMS.txt --ignore-missing
```

Expected: `idcard-ocr-v1.0.0.apk: OK`. This catches a broken or swapped download. It does not
prove who built the file: `SHA256SUMS.txt` comes from the same release page.

## 2. Build provenance

Needs the [GitHub CLI](https://cli.github.com/).

```sh
gh attestation verify "idcard-ocr-v$v.apk" \
  --repo Blackmesa-Canteen/android_offline_ocr_on_id_card \
  --signer-workflow Blackmesa-Canteen/android_offline_ocr_on_id_card/.github/workflows/release.yml
```

This proves the file was built by this repository's release workflow, from the commit the
attestation names. It does not prove that commit is safe; it ties the APK to public source.

## 3. Signing certificate

`apksigner` is part of the Android SDK build tools (`$ANDROID_HOME/build-tools/<version>/apksigner`).

```sh
apksigner verify --print-certs "idcard-ocr-v$v.apk"
```

Expected output, among other lines:

```
Signer #1 certificate SHA-256 digest: TODO-RELEASE-CERT-SHA256
```

**TODO:** replace `TODO-RELEASE-CERT-SHA256` with the SHA-256 of the release signing certificate
once the key exists, here, in the README's install section if one is added, and in the
repository variable `RELEASE_CERT_SHA256`.

The SHA-256 digest is what matters; the certificate's name (DN) is a label anyone can copy.
Android refuses to update an installed app with an APK signed by a different key, but nothing
checks the first install, so check it then.

If any check fails, do not install the APK, and report it as described in
[SECURITY.md](../SECURITY.md).

## What the release workflow checks

`release.yml` never runs on a push. The maintainer starts it by hand on a `vX.Y.Z` tag. It
refuses to build unless it runs on a tag, the tag matches `VERSION_NAME` in
`gradle.properties`, the tagged commit is on `main`, and `CHANGELOG.md` has a non-empty
`## [X.Y.Z]` section. The signing job runs in the `release` environment (manual approval) and
fails if the APK is unsigned, has more than one signer, is signed with the Android debug
certificate, or does not match the repository variable `RELEASE_CERT_SHA256`. The certificate
SHA-256 is printed in the run summary. The job that publishes the release never sees the keystore,
and it creates a draft, which the maintainer checks and publishes by hand.
