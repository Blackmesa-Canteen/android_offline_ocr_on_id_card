# 参与贡献

[English](CONTRIBUTING.md) | 简体中文

较大的改动请先开 issue 讨论。

## 个人数据

- 仓库、issue、pull request 和评论里都不放身份证图片，真实、样本和合成的都包括在内。唯一例外是
  `testdata/demo-card/` 中的虚构演示证件（正反两面，SHA-256 见其 README），以及 `docs/images/` 中
  app 扫描它的截图。
- 测试数据用虚构文字：张三这样的名字，身份证号用未分配的地区码（99xxxx）并带正确的校验位。
- 日志只记录执行了哪个步骤、耗时多久，不记录读到的内容。
- 识别问题请用文字描述，并使用虚构内容。

含身份证图片的 issue 和 pull request 会被关闭，图片会被删除。

## 构建

需要 JDK 21 和 Android SDK。push 前请运行：

```sh
./gradlew check assembleDebug
```

## 必过检查

`Test, lint, assemble`、`Analyze (java-kotlin)` 和 `Dependency review` 必须通过。分支保护和
Dependabot 自动合并都按这些任务名引用它们。

## 依赖和模型

新增依赖须来自 Google Maven 或 Maven Central（Gradle 插件也可从 Gradle Plugin Portal 解析），并在 pull request 里说明理由。模型改动（URL、
版本或 SHA-256）单独提 pull request 并注明来源，维护者在真机上检查后再合并。Dependabot 规则见
[AGENTS.md](AGENTS.md#5-dependency-maintenance)（英文）。

## Commit 和 pull request

- 注释和 KDoc：先英文，后简体中文。
- 遵循 [Conventional Commits](https://www.conventionalcommits.org/)；每个 commit 一件事，每个
  pull request 一个主题。
- 用户可感知的改动写进 `CHANGELOG.md` 的 `## [Unreleased]`。
- 贡献以 MIT 许可证发布，无需 CLA。
- keystore、密码、`local.properties`、模型和构建产物不进 git。

## 其他

Bug：用 issue 表单。安全和隐私：[SECURITY.zh-CN.md](SECURITY.zh-CN.md)。行为准则：
[CODE_OF_CONDUCT.zh-CN.md](CODE_OF_CONDUCT.zh-CN.md)。版本由维护者发布
（[AGENTS.md](AGENTS.md#6-releases)，英文）。AI 代理请先读 [AGENTS.md](AGENTS.md)（英文）。
