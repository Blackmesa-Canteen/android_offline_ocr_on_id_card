# Guidance for AI coding agents (and humans) working on this repository

Read this before changing anything. The maintainer reviews every change; your report must say
exactly what you ran, what it printed, and what you did not verify.

## 1. Rules

- **No ID card images, anywhere.** Never add, generate, download or attach an image of an ID card
  (real, specimen or synthetic) to the repository, a test, an issue, a pull request or a comment.
  Test data is hand-written, clearly fictional text (张三, an ID number you built with a valid
  checksum and a region code that does not exist, such as 99xxxx). Never use the name, address or ID number of a real person.
  The single exception is the maintainer-approved fictional demo card: `front.png` and `back.png`
  in `testdata/demo-card/` (SHA-256 in its README) and screenshots of the app scanning it in
  `docs/images/` (metadata stripped). Do not add another card image or stored
  variants of it (generate variants at test time).
- **Recognised data stays in memory.** Never write a frame, recognised text or a parsed field to
  files, preferences, a database, the clipboard (unless the user asks) or logs, in any build
  type, including debug. Log *that* a step ran and its timing, never *what* it read. Do not add
  the `INTERNET` permission, a storage permission, analytics, crash reporting or any SDK that
  talks to a server. Keep `allowBackup="false"` and `FLAG_SECURE` on every screen.
- **No LLM, VLM, generative AI or cloud AI.** Do not add a large language model, a
  vision-language model, a generative model, or any dependency or API that calls an AI service.
  The pipeline is classical computer vision (OpenCV), the two task-specific PP-OCRv5 networks run
  offline with ONNX Runtime, and hand-written rules for the fields
  (`docs/architecture.md#techniques-used-no-llm`). A new model of any kind needs the maintainer's
  agreement in an issue first.
- **Do not change pinned versions or model hashes on your own.** Model URLs, their pinned
  revisions and SHA-256 values, the Gradle wrapper checksum, and the held versions in
  `gradle/libs.versions.toml` change only in a reviewed pull request that says where the new
  value came from. If a model checksum fails, stop and report it; never "fix" it by copying the
  new hash.
- **Never release on your own.** Do not create, push, move or delete a tag, run `release.yml`,
  approve the `release` environment, or edit or publish a GitHub release unless the maintainer
  asks for that exact step (section 6).
- **Never commit secrets.** No keystores (`*.jks`, `*.keystore`), passwords, `local.properties`,
  model files (`*.onnx`) or build outputs.
- **Bilingual comments.** Every code comment and KDoc is written in English first, then
  Simplified Chinese with the same meaning (KDoc: a blank ` *` line between the two; line
  comments: the Chinese line directly below the English one). Identifiers, log messages, string
  literals and commit messages stay in English.
- **Commits:** Conventional Commits (`fix:`, `feat:`, `docs:`, `test:`, `build:`, `ci:`,
  `chore:`, `refactor:`), one logical change each. No `git commit` or `git push` unless asked.
  Never add `Co-Authored-By` lines or "Generated with" footers.

## 2. Build and verify

JDK 21 and the Android SDK. The first build downloads the OCR models (network needed).

```sh
./gradlew check assembleDebug
```

Report the exact command, its exit code and the test counts, not adjectives. That command is the
main step of the required CI check (`Test, lint, assemble` in `.github/workflows/ci.yml`), which
also builds the SBOM (`./gradlew cyclonedxBom --init-script .github/gradle/cyclonedx-init.gradle`;
run it too after a dependency change); `check` runs the unit
tests, lint and the public-API checks. After an intended public-API change, run
`./gradlew updateKotlinAbi` and commit the updated `*/api/*.api` dumps. Instrumented tests
(`./gradlew connectedDebugAndroidTest`) need a device and are not run in CI; say whether you ran
them. Recognition quality on real cards can
only be checked by the maintainer: say so instead of claiming it.

## 3. Keep these in sync

- A user-visible change: `CHANGELOG.md` under `## [Unreleased]`.
- A change to the pipeline, the parser or a privacy control: `docs/architecture.md`, and
  `SECURITY.md` if it changes what the app protects against.
- A model, dictionary or dependency change: `docs/third-party-notices.md`, `docs/models.md` and
  the model table in `docs/development.md`.
- A change to `release.yml`: `docs/verifying-releases.md` and section 6.
- A change to what Dependabot proposes or auto-merges: `.github/dependabot.yml`,
  `.github/workflows/dependabot-auto-merge.yml` and section 5, together.
- A change to a document that has a `*.zh-CN.md` counterpart: update both in the same pull
  request (`README.md`, `SECURITY.md`, `CONTRIBUTING.md`, `CODE_OF_CONDUCT.md`,
  `docs/architecture.md`, `docs/verifying-releases.md`, `docs/dependency-verification.md`). The
  issue and pull request templates in `.github/` are bilingual inline; keep both languages in step
  there too.

## 4. Where things are

- Modules: `idcard-core/` (pure Kotlin rules), `idcard-scanner/` (ports and the `IdCardScanner`
  use case), `idcard-ppocr/` (ONNX Runtime, PP-OCRv5 and OpenCV adapters), `app/` (sample app).
  Roles and the dependency direction are in `docs/architecture.md`; do not make an inner module
  depend on an outer one.
- Public API: `explicitApi()` in the libraries; dumps in `<module>/api/`.
- Tests: `<module>/src/test/` (JVM, with fakes); instrumented tests in
  `<module>/src/androidTest/`.
- Docs: `docs/architecture.md` (design), `docs/development.md` (build, models, toolchain),
  `docs/models.md` (model sources and updates), `docs/third-party-notices.md`, `docs/verifying-releases.md`, `docs/dependency-verification.md`.
- `.github/workflows/`: `ci.yml`, `codeql.yml`, `dependency-review.yml`, `scorecard.yml`,
  `release.yml`, `dependabot-auto-merge.yml`.

## 5. Dependency maintenance

- **Schedule:** Dependabot, weekly, for Gradle and GitHub Actions, after a 7-day cooldown
  (security updates are not delayed). Patch and minor updates arrive grouped
  (`gradle-minor-patch`, `github-actions`). Kotlin (with its plugins and `kotlinx`) and the Android
  Gradle Plugin each have their own group, for every update type. ONNX Runtime, OpenCV,
  `org.bytedeco` and the Gradle wrapper get one PR each; every other major update gets its own PR.
- **Auto-merged:** patch and minor updates. `dependabot-auto-merge.yml` approves the PR and
  enables auto-merge (squash); GitHub merges it after `Test, lint, assemble`,
  `Analyze (java-kotlin)` and `Dependency review` pass. The workflow refuses if those three checks
  are not required on `main`, and turns auto-merge off when anyone other than Dependabot pushes to
  the PR.
- **Waits for a human** (the workflow leaves a comment): every major update, and any update of the
  Android Gradle Plugin, Kotlin (and `kotlinx`), the Gradle wrapper, ONNX Runtime, OpenCV or `org.bytedeco` (its
  unit-test build). ONNX Runtime and OpenCV change what the model sees or computes, so the
  maintainer checks recognition on a device first.
- **Checksums:** `gradle/verification-metadata.xml` pins the SHA-256 of `com.microsoft.onnxruntime`,
  `org.opencv` and `org.bytedeco` and trusts every other group, because Dependabot cannot update
  that file. Their Dependabot PRs fail CI until a human records and cross-checks the new checksums
  (`docs/dependency-verification.md`); never widen the trust rule to make a build pass.
- **Not proposed at all:** Kotlin 2.4.30 and later, because CodeQL, a required check, cannot
  analyse it yet. Entries go in `ignore` in `.github/dependabot.yml`, each with its reason; remove
  one only when its reason no longer holds.
- **Models** are not Gradle dependencies; Dependabot never updates them (section 1).
- **Repository settings this relies on** (the maintainer's, not yours to change): "Allow
  auto-merge"; Actions "Allow GitHub Actions to create and approve pull requests"; branch
  protection on `main` requiring the three status checks above.

## 6. Releases

A release is the maintainer's decision. An agent may prepare the release PR when asked; it never
tags, runs the release workflow or approves the `release` environment unless told to do that
exact step.

1. **Release PR:** `gradle.properties` gets `VERSION_NAME=X.Y.Z` and a higher `VERSION_CODE`
   (it must strictly increase); `CHANGELOG.md` renames `## [Unreleased]` to
   `## [X.Y.Z] - YYYY-MM-DD`, adds an empty `## [Unreleased]` above it and updates the compare
   links. Merge it like any other PR.
2. **Tag:** the maintainer tags the merge commit on `main` and pushes the tag:
   `git tag -a vX.Y.Z -m "vX.Y.Z" <commit> && git push origin vX.Y.Z`. Pushing a tag starts
   nothing.
3. **Run:** the maintainer starts `release.yml` on that tag (Actions, "Run workflow", choose the
   tag; or `gh workflow run release.yml --ref vX.Y.Z`). Job `Verify, test, SBOM` checks that the
   run is on a tag equal to `v` + `VERSION_NAME`, that the commit is on `main` and that the
   CHANGELOG section exists. Job `Build signed APK` waits for approval of the `release`
   environment, the only place the keystore exists, and fails unless the APK has one non-debug
   signer matching the repository variable `RELEASE_CERT_SHA256`. Job `Publish draft release`
   attests build provenance and creates a **draft** release.
4. **After:** the maintainer downloads the draft's files, checks them as in
   `docs/verifying-releases.md`, and publishes the draft by hand.

If a run fails: never move or re-push a pushed tag and never replace release files by hand. Fix
on `main` through a PR and release a new patch version; a transient failure can be re-run. A
wrong certificate: stop and tell the maintainer.
