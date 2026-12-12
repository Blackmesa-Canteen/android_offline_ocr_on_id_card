# 安全策略

[English](SECURITY.md) | 简体中文

## 报告漏洞

请通过 **Security → Report a vulnerability** 私下报告
（https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card/security/advisories/new），
不要发公开 issue。请写明发现了什么、如何复现、影响的版本。只用虚构数据，不附身份证图片。

确认的问题会在新版本中修复，并以 GitHub 安全公告发布。本项目由一人维护，不承诺响应时间。

## 支持的版本

| 版本          | 是否支持                                            |
| ------------- | --------------------------------------------------- |
| 最新 1.x      | 支持                                                |
| 0.x           | 不支持；已撤下，见[旧版本](#legacy-versions-0x)     |
| `main`        | 尽力而为                                            |

## 威胁模型

主要风险是个人数据离开手机内存。app 没有 `INTERNET` 和存储权限，不写入、不记录读到的内容（唯一
保存的是一项界面设置：是否打开"调试信息"），
关闭备份，全程 `FLAG_SECURE`，离开前台即清空结果。模型在构建时校验 SHA-256。详见
[docs/architecture.zh-CN.md](docs/architecture.zh-CN.md)。

app 无法防范：已 root 或被入侵的手机、有录屏或无障碍权限的恶意软件、被篡改的 APK
（[校验发布包](docs/verifying-releases.zh-CN.md)）。

## 范围

属于范围：识别数据进入存储、日志、剪贴板、备份、截图或网络；"重新扫描"或离开 app 后数据仍在；
绕过模型校验；本仓库的工作流、签名和依赖。

不属于范围：ONNX Runtime、OpenCV、CameraX 或 PaddleOCR 模型的上游问题（请向上游报告）；识别
错误（请开 issue）；需要已被入侵或已解锁手机的攻击。

<a id="legacy-versions-0x"></a>
## 旧版本（0.x）

0.x 版的 Paddle-Lite 演示会把每一帧处理结果存到公共存储的 `DCIM/result.jpg`，并在日志中记录
识别文字。v0.2.0-alpha 已于 2026-12-11 撤下，git 历史中的一张样例身份证图片也已清除。

装过 0.x 的请卸载并删除 `DCIM/result.jpg`。历史重写前 clone 过本仓库的，请重新 clone。
