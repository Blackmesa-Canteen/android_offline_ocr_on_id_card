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

把手机摄像头对准居民身份证正面，app 就能读出姓名、性别、民族、出生日期、住址和公民身份号码。
全部在手机上完成，不联网。这是一个个人、非商业的技术验证项目（PoC）。

- **不用大模型，不上云，不联网。** 不用大语言模型、视觉语言模型或任何生成式 AI，也没有
  `INTERNET` 权限。图像处理交给 OpenCV；两个小巧的 PP-OCRv5 网络只负责找到并转写印刷文字；
  字段提取靠手写规则（标签、版式、GB 11643 校验位、多帧投票）。
  [原理说明](docs/architecture.md#techniques-used-no-llm)（英文）。
- **什么都不留。** 相机画面和识别出的文字只在内存里，任何版本都不会写入存储或日志。
- **可以验证。** 模型按版本和 SHA-256 锁定；发布包附带校验和、SBOM 和构建来源证明。

> **状态：** 1.0 版正在重写，还没有发布。旧的 0.x 版（基于 Paddle-Lite 的演示）会把相机画面
> 保存到公共存储，它的发布包已经撤下。如果你装过旧版，请看
> [SECURITY.zh-CN.md](SECURITY.zh-CN.md#legacy-versions-0x)。

## 安装

需要 Android 8.0 或更高版本、64 位 ARM 手机（`arm64-v8a`）。1.0 发布后，从
[Releases 页面](https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card/releases)
下载 APK，安装前请先校验：[docs/verifying-releases.zh-CN.md](docs/verifying-releases.zh-CN.md)。

## 构建

需要 JDK 21 和 Android SDK。第一次构建会从锁定版本的 Hugging Face 仓库下载 OCR 模型，
SHA-256 对不上就构建失败。

```sh
git clone https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card.git
cd android_offline_ocr_on_id_card
./gradlew check assembleDebug    # 和 CI 跑的一样
```

详情见 [docs/development.md](docs/development.md)（英文）。

## 隐私

app 只申请相机权限。没有网络访问，没有统计分析，没有崩溃上报，也关闭了 Android 备份。
所有界面都开启了 `FLAG_SECURE`，截图和最近任务缩略图里都看不到证件；身份证号默认打码显示；
点"重新扫描"或者离开 app，识别结果就会清空。威胁模型和漏洞报告方式见
[SECURITY.zh-CN.md](SECURITY.zh-CN.md)。

## 法律与用途说明

本项目是用于技术评估的概念验证，不是产品，也不是经过认证的身份核验工具。所有处理都在设备上
完成，项目不收集任何数据。如果你改造它来处理他人的身份证件，需要自行遵守适用的法律，例如
中国的《个人信息保护法》或澳大利亚的《1988 年隐私法》。本说明不构成法律意见。

## AI 辅助开发

代码和文档是在维护者的指导下借助 AI 编程助手（Anthropic 的 Claude 模型）编写的，每一处改动
都经过维护者审查，并由维护者负责。这里说的是代码怎么写出来的，和 app 运行时用什么技术无关：
app 本身不使用任何大模型或生成式 AI（见上文）。

## 参与贡献与许可证

请看 [CONTRIBUTING.zh-CN.md](CONTRIBUTING.zh-CN.md)，AI 代理请看 [AGENTS.md](AGENTS.md)（英文）。
**请不要在 issue 或 pull request 里附上任何身份证图片，也不要贴身份证号。**
许可证：[MIT](LICENSE)。第三方组件和模型：[docs/third-party-notices.md](docs/third-party-notices.md)。
变更记录：[CHANGELOG.md](CHANGELOG.md)。
