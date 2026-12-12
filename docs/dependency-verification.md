# Dependency verification

English | [简体中文](dependency-verification.zh-CN.md)

Gradle checks the native libraries that process the card image against SHA-256 values in
`gradle/verification-metadata.xml` and fails the build on a mismatch or a missing value. Every
other dependency is trusted. Review every change to that file.
Reference: [Gradle: Verifying dependencies](https://docs.gradle.org/9.9.3/userguide/dependency_verification.html).

## What is verified

| Component | Version | Used in | Pinned files |
| --------- | ------- | ------- | ------------ |
| `com.microsoft.onnxruntime:onnxruntime-android` | 1.32.0 | app (runs the OCR models) | `.aar`, `.pom` |
| `com.microsoft.onnxruntime:onnxruntime` | 1.32.0 | JVM unit tests | `.jar`, `.pom` |
| `org.opencv:opencv` | 4.14.0 | app (image processing) | `.aar`, `.module`, `.pom` |
| `org.bytedeco:opencv` | 4.14.0-1.5.14 | JVM unit tests | `.jar`, `-linux-x86_64.jar`, `.pom` |
| `org.bytedeco:openblas` | 0.3.34-1.5.14 | JVM unit tests | `.jar`, `-linux-x86_64.jar`, `.pom` |
| `org.bytedeco:javacpp` | 1.5.14 | JVM unit tests | `.jar`, `.pom` |
| `org.bytedeco:javacpp-presets` | 1.5.14 | JVM unit tests (parent POM) | `.pom` |

The rule, in `<trusted-artifacts>`:

- `<trust group="^(?!(?i:com[.]microsoft[.]onnxruntime|org[.]opencv|org[.]bytedeco)([.]|$)).*$" regex="true"/>`
  trusts every group except those three, in any letter case, and their subgroups. Gradle matches
  the pattern against the whole group name; trusted means not checked at all.
- `verify-metadata` is `true`: POM and `.module` files are pinned too, since a tampered one could
  add a dependency.
- `*-sources.jar` and `*-javadoc.jar` are trusted (IDE downloads, not part of the build output).
- `verify-signatures` is `false`: the checksums already fix the bytes, and PGP checks would need a
  key ring in the repository.

## Why only these

- **They run native code on the camera frame.** ONNX Runtime runs the models; OpenCV prepares
  their input. The `org.bytedeco` builds run the same code in the unit tests.
- **Dependabot cannot update this file.** It updates `build.gradle(.kts)`,
  `gradle/libs.versions.toml`, `gradle.lockfile` and the wrapper files
  ([GitHub Docs: supported ecosystems, Gradle](https://docs.github.com/en/code-security/reference/supply-chain-security/supported-ecosystems-and-repositories#gradle));
  support for `verification-metadata.xml` is an open request since 2020
  ([dependabot-core#1996](https://github.com/dependabot/dependabot-core/issues/1996)). Pinning
  every artifact would make every Gradle Dependabot PR fail CI and stop the auto-merge of patch
  and minor updates.
- **The rest comes from repositories that do not replace a published version** (Maven Central,
  Google Maven), scoped in `settings.gradle.kts`, plus the Gradle Plugin Portal as a fallback for
  plugin markers and for the CycloneDX plugin of the SBOM init script.

## Dependabot

- Patch and minor updates of trusted dependencies do not touch this file and are auto-merged,
  except those `dependabot-auto-merge.yml` holds for a human (AGP, Kotlin and `kotlinx`, the
  Gradle wrapper; AGENTS.md, section 5).
- An update of `com.microsoft.onnxruntime`, `org.opencv` or `org.bytedeco` fails
  `Test, lint, assemble` with "Dependency verification failed" (the report says "Checksums are
  missing from verification metadata"). That is expected. `.github/dependabot.yml` keeps these
  groups out of the grouped `gradle-minor-patch` PR, so they do not block it, and
  `dependabot-auto-merge.yml` leaves them for a human, who adds the checksums to the PR branch as
  below.

## Updating a pinned artifact

1. Change the version in `gradle/libs.versions.toml` (or check out the Dependabot PR) and delete
   the old `<component>` entries of that library from `gradle/verification-metadata.xml`.
2. Record the new checksums, preferably from an empty Gradle home:

   ```sh
   GRADLE_USER_HOME="$(mktemp -d)" ./gradlew --write-verification-metadata sha256 \
     help check assembleDebug assembleRelease \
     cyclonedxBom --init-script .github/gradle/cyclonedx-init.gradle
   ```

   The diff should touch only the components of the updated library; find out why if it does not.
3. Cross-check each new value against Maven Central. OpenCV publishes `.sha256`; ONNX Runtime and
   `org.bytedeco` publish only `.sha1` (and `.md5`), so compare a direct download:

   ```sh
   p=org/opencv/opencv/4.14.0/opencv-4.14.0.aar; b=https://repo1.maven.org/maven2
   curl -fsSLo f "$b/$p" && sha256sum f && sha1sum f
   curl -fsS "$b/$p.sha256"; echo; curl -fsS "$b/$p.sha1"; echo
   ```

   The SHA-256 must equal the new value in the file, and Central's `.sha256`/`.sha1` must match.
4. ONNX Runtime and OpenCV: the maintainer checks recognition on a device (AGENTS.md, section 5).
   Say in the commit message what was compared.

A checksum error for a version that did **not** change means different bytes were served: stop,
do not regenerate, and find out why. `./gradlew --dependency-verification lenient <tasks>` reports
failures without failing; use it only to collect information, never in CI.

## Last check (2026-12-11)

- Generation with `help check assembleDebug assembleRelease` added only the 7 components above.
- The SBOM task (CycloneDX, used by `release.yml` and now by `ci.yml`) also reads
  `opencv-4.14.0.pom`; it was missing at first and broke the v1.1.0 release run. Added on
  2026-12-11, equal to Central's `.sha256` and a direct download.
- Every pinned file equals a direct download from Maven Central. OpenCV `.aar` and `.module`
  match Central's `.sha256` and `.sha1`; all ONNX Runtime and `org.bytedeco` files match Central's
  `.sha1` (no `.sha256` published).
- One changed hex digit in the `opencv-4.14.0.aar` value fails `:app:assembleDebug` with
  "Dependency verification failed for configuration ':app:debugRuntimeClasspath' ...
  opencv-4.14.0.aar (org.opencv:opencv:4.14.0) from repository MavenRepo" (report: "Expected a
  sha256 checksum of ...494e but was ...494d"). ONNX Runtime 1.31.0 instead of 1.32.0 fails
  `:idcard-ppocr:compileDebugKotlin` with "2 artifacts failed verification:
  onnxruntime-android-1.31.0.aar ... onnxruntime-android-1.31.0.pom".

## What is not covered

- **Trusted groups**, including the Android Gradle Plugin, Kotlin and other build plugins: a
  replaced version on Maven Central, Google Maven or the Gradle Plugin Portal, or a modified file in the local Gradle cache,
  is not detected.
- **New versions** of anything: a malicious release under a real name is trusted on first use.
- **Trust on first use for the pinned files:** Central's `.sha1`/`.sha256` come from the same
  server, so the cross-check catches a corrupted or swapped download, not a compromised publisher.
- **Outside Gradle's dependency resolution:** the OCR models (SHA-256 in the build script,
  [models.md](models.md)), the Gradle distribution (`distributionSha256Sum`), the JDK, Android SDK
  packages and GitHub Actions (pinned by commit SHA).
