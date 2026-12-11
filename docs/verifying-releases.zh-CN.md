# 校验发布包

[English](verifying-releases.md) | 简体中文

这个 app 处理的是身份证件，被篡改过的 APK 可以把读到的内容发到任何地方。安装之前，请先在电脑上
校验 APK。下面的命令以 1.0.0 版为例，请换成你下载的版本。

## 发布包里有什么

从 1.0.0 起，`.github/workflows/release.yml` 会给每个 GitHub release 附上三个文件：

| 文件                          | 说明                                                                        |
| ----------------------------- | --------------------------------------------------------------------------- |
| `idcard-ocr-vX.Y.Z.apk`       | 已签名的 release APK（`arm64-v8a`）                                         |
| `sbom.cdx.json`               | release 运行时 classpath（`releaseRuntimeClasspath`）的 CycloneDX SBOM      |
| `SHA256SUMS.txt`              | APK 和 SBOM 的 SHA-256                                                      |

这三个文件都有 GitHub 构建来源证明（build provenance attestation，基于 Sigstore），由构建它们的那次
工作流运行记录。已撤下的 0.x 发布包没有这些；请不要安装它
（[SECURITY.zh-CN.md](../SECURITY.zh-CN.md#legacy-versions-0x)）。

## 1. 校验和

```sh
v=1.0.0
base="https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card/releases/download/v$v"
curl -fsSLO "$base/idcard-ocr-v$v.apk"
curl -fsSLO "$base/SHA256SUMS.txt"
sha256sum -c SHA256SUMS.txt --ignore-missing    # macOS: shasum -a 256 -c SHA256SUMS.txt --ignore-missing
```

预期输出：`idcard-ocr-v1.0.0.apk: OK`。这一步能发现下载损坏或被调包的文件，但证明不了文件是谁构建的：
`SHA256SUMS.txt` 和 APK 来自同一个发布页面。

## 2. 构建来源证明

需要安装 [GitHub CLI](https://cli.github.com/)。

```sh
gh attestation verify "idcard-ocr-v$v.apk" \
  --repo Blackmesa-Canteen/android_offline_ocr_on_id_card \
  --signer-workflow Blackmesa-Canteen/android_offline_ocr_on_id_card/.github/workflows/release.yml
```

这一步证明文件是由本仓库的发布工作流、从证明里写明的那个 commit 构建出来的。它证明不了那个 commit
是安全的，但能把 APK 和公开的源代码对应起来。

## 3. 签名证书

`apksigner` 包含在 Android SDK 的 build tools 里（`$ANDROID_HOME/build-tools/<version>/apksigner`）。

```sh
apksigner verify --print-certs "idcard-ocr-v$v.apk"
```

预期输出中应包含这一行（还会有其他行）：

```
Signer #1 certificate SHA-256 digest: a69699ad47a1f5086b839e8a889d7c30aaaad6f1faafa10f55ab8dd642f33315
```

证书的 DN 是 `CN=996Worker, O=Blackmesa-Canteen`。同一个 SHA-256 也保存在仓库变量
`RELEASE_CERT_SHA256` 中，发布流程会据此校验。

要看的是 SHA-256 摘要；证书的名称（DN）只是个标签，谁都可以照抄。Android 不允许用另一把密钥签名的
APK 去更新已安装的 app，但第一次安装时没有任何检查，所以第一次安装前一定要核对。

只要有任何一项校验失败，就不要安装这个 APK，并按 [SECURITY.zh-CN.md](../SECURITY.zh-CN.md)
里的方式报告。

## 发布工作流会检查什么

`release.yml` 不会因为 push 而运行，要由维护者在 `vX.Y.Z` tag 上手动启动。下列条件有一条不满足，它就
拒绝构建：必须在 tag 上运行；tag 要和 `gradle.properties` 里的 `VERSION_NAME` 一致；tag 指向的 commit
要在 `main` 上；`CHANGELOG.md` 里要有内容不为空的 `## [X.Y.Z]` 小节。签名任务在 `release` 环境里运行
（需要人工批准）；APK 没有签名、有多个签名者、用的是 Android debug 证书，或者和仓库变量
`RELEASE_CERT_SHA256` 对不上时，签名任务都会失败。证书的 SHA-256 会打印在运行摘要里。负责发布 release
的任务始终接触不到 keystore；它创建的是一个草稿，由维护者检查后手动发布。
