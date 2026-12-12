# 依赖校验

[English](dependency-verification.md) | 简体中文

Gradle 按 `gradle/verification-metadata.xml` 中的 SHA-256 值校验处理证件图像的原生库，值不匹配或
缺失时构建失败。其他依赖都被信任。对该文件的每次修改都要审查。
参考：[Gradle: Verifying dependencies](https://docs.gradle.org/9.9.3/userguide/dependency_verification.html)。

## 校验哪些依赖

| 组件 | 版本 | 用于 | 锁定的文件 |
| ---- | ---- | ---- | ---------- |
| `com.microsoft.onnxruntime:onnxruntime-android` | 1.32.0 | app（运行 OCR 模型） | `.aar`、`.pom` |
| `com.microsoft.onnxruntime:onnxruntime` | 1.32.0 | JVM 单元测试 | `.jar`、`.pom` |
| `org.opencv:opencv` | 4.14.0 | app（图像处理） | `.aar`、`.module`、`.pom` |
| `org.bytedeco:opencv` | 4.14.0-1.5.14 | JVM 单元测试 | `.jar`、`-linux-x86_64.jar`、`.pom` |
| `org.bytedeco:openblas` | 0.3.34-1.5.14 | JVM 单元测试 | `.jar`、`-linux-x86_64.jar`、`.pom` |
| `org.bytedeco:javacpp` | 1.5.14 | JVM 单元测试 | `.jar`、`.pom` |
| `org.bytedeco:javacpp-presets` | 1.5.14 | JVM 单元测试（父 POM） | `.pom` |

`<trusted-artifacts>` 中的规则：

- `<trust group="^(?!(?i:com[.]microsoft[.]onnxruntime|org[.]opencv|org[.]bytedeco)([.]|$)).*$" regex="true"/>`
  信任除这三个 group（不区分大小写）及其子 group 之外的所有 group。Gradle 用该模式匹配整个
  group 名；被信任意味着完全不校验。
- `verify-metadata` 为 `true`：POM 和 `.module` 文件也被锁定，因为被篡改的元数据文件可以添加依赖。
- `*-sources.jar` 和 `*-javadoc.jar` 被信任（IDE 下载，不属于构建产物）。
- `verify-signatures` 为 `false`：校验和已经锁定了字节，PGP 校验还需要在仓库中维护密钥环。

## 为什么只校验这些

- **它们在相机画面上运行原生代码。** ONNX Runtime 运行模型，OpenCV 准备模型输入。
  `org.bytedeco` 构建在单元测试中运行同样的代码。
- **Dependabot 不能更新此文件。** 它更新 `build.gradle(.kts)`、`gradle/libs.versions.toml`、
  `gradle.lockfile` 和 wrapper 文件
  （[GitHub Docs: supported ecosystems, Gradle](https://docs.github.com/en/code-security/reference/supply-chain-security/supported-ecosystems-and-repositories#gradle)）；
  对 `verification-metadata.xml` 的支持自 2020 年起仍是未解决的需求
  （[dependabot-core#1996](https://github.com/dependabot/dependabot-core/issues/1996)）。锁定所有
  构件会让每个 Gradle Dependabot PR 的 CI 失败，补丁和次版本更新也就无法自动合并。
- **其余依赖来自不允许替换已发布版本的仓库**（Maven Central、Google Maven），其范围在
  `settings.gradle.kts` 中限定；另以 Gradle Plugin Portal 作为插件标记和 SBOM init 脚本所用
  CycloneDX 插件的后备仓库。

## Dependabot

- 被信任依赖的补丁和次版本更新不涉及此文件，会自动合并，但 `dependabot-auto-merge.yml` 留给人处理的
  除外（AGP、Kotlin 和 `kotlinx`、Gradle wrapper；AGENTS.md 第 5 节）。
- `com.microsoft.onnxruntime`、`org.opencv` 或 `org.bytedeco` 的更新会让 `Test, lint, assemble`
  失败，提示 "Dependency verification failed"（报告中为 "Checksums are missing from verification
  metadata"）。这是预期行为。`.github/dependabot.yml` 把这些 group 排除在合并的
  `gradle-minor-patch` PR 之外，避免阻塞它；`dependabot-auto-merge.yml` 把它们留给人处理，由人按下文
  把校验和加到 PR 分支上。

## 更新锁定的构件

1. 修改 `gradle/libs.versions.toml` 中的版本（或检出 Dependabot PR），并从
   `gradle/verification-metadata.xml` 删除该库旧的 `<component>` 条目。
2. 记录新的校验和，最好使用空的 Gradle home：

   ```sh
   GRADLE_USER_HOME="$(mktemp -d)" ./gradlew --write-verification-metadata sha256 \
     help check assembleDebug assembleRelease \
     cyclonedxBom --init-script .github/gradle/cyclonedx-init.gradle
   ```

   diff 应只涉及所更新库的组件；否则要查明原因。
3. 将每个新值与 Maven Central 交叉核对。OpenCV 发布 `.sha256`；ONNX Runtime 和 `org.bytedeco`
   只发布 `.sha1`（和 `.md5`），因此比较直接下载的文件：

   ```sh
   p=org/opencv/opencv/4.14.0/opencv-4.14.0.aar; b=https://repo1.maven.org/maven2
   curl -fsSLo f "$b/$p" && sha256sum f && sha1sum f
   curl -fsS "$b/$p.sha256"; echo; curl -fsS "$b/$p.sha1"; echo
   ```

   SHA-256 必须等于文件中的新值，且与 Central 的 `.sha256`/`.sha1` 一致。
4. ONNX Runtime 和 OpenCV：维护者在设备上检查识别效果（AGENTS.md 第 5 节）。在 commit message
   中写明比较了什么。

版本**未**变化却出现校验和错误，说明服务器返回了不同的字节：停下来，不要重新生成，先查明原因。
`./gradlew --dependency-verification lenient <tasks>` 只报告失败而不让构建失败；仅用于收集信息，
绝不用于 CI。

## 最近一次检查（2026-12-11）

- 用 `help check assembleDebug assembleRelease` 生成，只添加了上表的 7 个组件。
- SBOM 任务（CycloneDX，`release.yml` 使用，现在 `ci.yml` 也使用）还会读取 `opencv-4.14.0.pom`；
  最初漏掉了它，导致 v1.1.0 的发布流程失败。已于 2026-12-11 补上，与 Central 的 `.sha256` 及直接
  下载的文件一致。
- 每个锁定的文件都与从 Maven Central 直接下载的文件一致。OpenCV 的 `.aar` 和 `.module` 与
  Central 的 `.sha256` 和 `.sha1` 一致；所有 ONNX Runtime 和 `org.bytedeco` 文件与 Central 的
  `.sha1` 一致（未发布 `.sha256`）。
- 把 `opencv-4.14.0.aar` 的值改动一个十六进制位后，`:app:assembleDebug` 失败："Dependency
  verification failed for configuration ':app:debugRuntimeClasspath' ... opencv-4.14.0.aar
  (org.opencv:opencv:4.14.0) from repository MavenRepo"（报告："Expected a sha256 checksum of
  ...494e but was ...494d"）。把 ONNX Runtime 从 1.32.0 改为 1.31.0 后，
  `:idcard-ppocr:compileDebugKotlin` 失败："2 artifacts failed verification:
  onnxruntime-android-1.31.0.aar ... onnxruntime-android-1.31.0.pom"。

## 不覆盖的范围

- **被信任的 group**，包括 Android Gradle Plugin、Kotlin 及其他构建插件：Maven Central、
  Google Maven 或 Gradle Plugin Portal 上被替换的版本，或本地 Gradle 缓存中被修改的文件，都不会被发现。
- **任何依赖的新版本**：以真实名称发布的恶意版本在首次使用时即被信任。
- **锁定文件的首次使用信任：** Central 的 `.sha1`/`.sha256` 来自同一服务器，因此交叉核对能发现
  损坏或被调换的下载，不能发现被攻破的发布者。
- **Gradle 依赖解析之外：** OCR 模型（SHA-256 在构建脚本中，[models.md](models.md)（英文））、Gradle
  发行版（`distributionSha256Sum`）、JDK、Android SDK 软件包和 GitHub Actions（按 commit SHA
  锁定）。
