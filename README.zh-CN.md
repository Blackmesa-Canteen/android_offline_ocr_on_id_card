# 安卓离线中国身份证识别

[English](README.md) | 简体中文

[![CI](https://img.shields.io/github/actions/workflow/status/Blackmesa-Canteen/android_offline_ocr_on_id_card/ci.yml?branch=main&label=CI)](https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card/actions/workflows/ci.yml)
[![CodeQL](https://img.shields.io/github/actions/workflow/status/Blackmesa-Canteen/android_offline_ocr_on_id_card/codeql.yml?branch=main&label=CodeQL)](https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card/actions/workflows/codeql.yml)
[![OpenSSF Scorecard](https://api.scorecard.dev/projects/github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card/badge)](https://scorecard.dev/viewer/?uri=github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card)
[![Licence: MIT](https://img.shields.io/badge/licence-MIT-blue)](LICENSE)
[![Kotlin 2.4](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)](gradle/libs.versions.toml)
[![Android 8.0+ (API 26)](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white)](https://developer.android.com/about/versions/oreo)
[![ONNX Runtime](https://img.shields.io/badge/ONNX%20Runtime-on--device-005CED?logo=onnx&logoColor=white)](https://onnxruntime.ai/)

传统功夫机器视觉 + 轻量 OCR 模型，拒绝云端大模型，离线处理。

对准身份证，读出正面的姓名、性别、民族、出生日期、住址和公民身份号码，以及背面的签发机关和
有效期限。PoC 项目。

<p align="center"><img src="docs/images/scan-live-results.jpg" width="320" alt="扫描虚构示例卡：字段实时显示，号码打码并提示校验位不符"></p>

- **不用大模型，不联网。** 图像处理用 OpenCV，文字检测和识别用两个 PP-OCRv5 模型，字段提取用
  手写规则；app 没有 `INTERNET` 权限。[原理](docs/architecture.zh-CN.md#techniques-used-no-llm)
- **隐私。** 相机画面和识别结果只在内存中，不写入存储或日志。
- **可验证。** 模型按版本和 SHA-256 锁定；发布包附带校验和、SBOM 和构建来源证明。

> **从 0.x 升级？** 旧版会把相机画面存到公共存储，已撤下，见
> [SECURITY.zh-CN.md](SECURITY.zh-CN.md#legacy-versions-0x)。

## 安装

Android 8.0+，`arm64-v8a`。从
[Releases](https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card/releases) 下载，
[校验方法](docs/verifying-releases.zh-CN.md)。

## 构建

JDK 21 和 Android SDK。首次构建会下载 OCR 模型并校验 SHA-256。

```sh
git clone https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card.git
cd android_offline_ocr_on_id_card
./gradlew check assembleDebug    # CI 运行的内容（SBOM 步骤除外）
```

详见 [docs/development.md](docs/development.md)（英文）。

## 作为库使用

三个库模块从 1.0.0 之后的第一个版本起，按每个发布标签在
[JitPack](https://jitpack.io/#Blackmesa-Canteen/android_offline_ocr_on_id_card) 上发布。在
`settings.gradle.kts` 中添加仓库：

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}
```

然后选一个模块（会带上它所依赖的模块：`idcard-ppocr` 包含 `idcard-scanner` 和 `idcard-core`；把
`<tag>` 换成发布标签，例如 `v1.1.1`）：

```kotlin
implementation("com.github.Blackmesa-Canteen.android_offline_ocr_on_id_card:idcard-ppocr:<tag>")
```

| 构件 | 内容 |
| ---- | ---- |
| `idcard-core` | 只有规则：身份号码校验、正反面解析、多帧投票。纯 Kotlin/JVM，不依赖 Android。 |
| `idcard-scanner` | Android：端口（`OcrEngine`、`CardRectifier` 等）和 `IdCardScanner` 用例；OCR 引擎自备。 |
| `idcard-ppocr` | Android：离线引擎（基于 ONNX Runtime 的 PP-OCRv5、OpenCV 矫正和质量门），含模型（AAR 约 19 MB；ONNX Runtime 和 OpenCV 作为依赖引入），仅 `arm64-v8a`。 |

Android 模块要求 minSdk 26、compileSdk 34 或更高。API 和约定见
[docs/architecture.zh-CN.md](docs/architecture.zh-CN.md#modules-and-packages)。

## 隐私

只申请相机权限；无网络、无统计、无崩溃上报，关闭备份。全程 `FLAG_SECURE`，身份证号点按前打码
（可选的"调试信息"浮层会显示原始 OCR 文字，包括完整号码），离开 app 即清空结果。详见 [SECURITY.zh-CN.md](SECURITY.zh-CN.md)。

## 用途

技术验证，不是身份核验产品。用它处理他人证件时，请遵守当地法律。

## AI 辅助开发

代码和文档由维护者指导和审查，借助 Claude 编写。这指开发方式；app 运行时不用任何大模型。

## 贡献与许可证

见 [CONTRIBUTING.zh-CN.md](CONTRIBUTING.zh-CN.md)，AI 代理见 [AGENTS.md](AGENTS.md)（英文）。
issue 和 PR 里请勿附身份证图片或号码。

[MIT](LICENSE) 许可证 · [第三方组件](docs/third-party-notices.md) · [变更记录](CHANGELOG.md)
