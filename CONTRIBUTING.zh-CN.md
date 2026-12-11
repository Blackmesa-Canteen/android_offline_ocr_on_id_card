# 参与贡献

[English](CONTRIBUTING.md) | 简体中文

感谢你的关注。这是一个由一个人维护的小型概念验证项目，所以较大的改动请先开 issue 讨论。

## 个人数据：唯一的硬性规定

这个 app 读取的是身份证件。为了不让个人数据进入仓库：

- **绝不添加任何身份证图片**，无论是仓库、issue、pull request、评论还是 discussion 里：
  真实的证件不行，你自己的不行，网上印着"样本"字样的证件不行，合成或生成的也不行。
  合成的证件在别人看来和真的一样，还会被到处转发。
- **测试数据只用文字。** 测试使用手写的、明显虚构的值（张三、李四这样的名字，以及你自己构造、
  校验位正确的身份证号）。不要使用真实人物的姓名、住址或身份证号。
- **日志里不出现识别出的文字。** 在任何构建类型里，都不要把相机画面、识别出的文字或解析出的字段
  写进日志、打印出来或写入存储。debug 日志可以说明*某个步骤执行了*以及耗时多久，绝不能说明它
  *读到了什么*。
- 报告识别问题时，请用文字描述（"住址的第 5 个字被读成了 土，应该是 士"），并使用虚构的文字。

包含身份证图片的 issue 和 pull request 会被直接关闭、不做审查，图片会在 GitHub 允许的范围内删除。

## 环境准备

需要 JDK 21 和 Android SDK。第一次构建会下载 OCR 模型（见
[docs/development.md](docs/development.md)（英文））。

```sh
./gradlew check assembleDebug
```

push 之前请先跑一遍。单元测试在 JVM 上运行，不会用到相机、网络或图片。

## Pull request 的检查项

| 工作流                  | 任务名                  | 作用                                                                    |
| ----------------------- | ----------------------- | ----------------------------------------------------------------------- |
| `ci.yml`                | Test, lint, assemble    | `./gradlew check assembleDebug`；合并前必须通过                         |
| `codeql.yml`            | Analyze (java-kotlin)   | CodeQL `security-extended` 查询；合并前必须通过                         |
| `dependency-review.yml` | Dependency review       | 新增依赖存在中危及以上的已知漏洞，或使用 GPL/AGPL 许可证时失败；合并前必须通过 |

不要给这三个任务改名：分支保护规则和 `dependabot-auto-merge.yml` 都是按名字引用它们的。

## 依赖和模型

任何新增依赖都要在 pull request 里说明理由；依赖必须来自 Google Maven 或 Maven Central。
模型的改动（URL、版本或 SHA-256）要单独提一个 pull request，写明来源和原因，维护者会在真机上
检查识别效果后再合并。Dependabot 每周提出 Gradle 和 GitHub Actions 的更新；patch 和 minor
更新在必需的检查通过后自动合并，[AGENTS.md](AGENTS.md#5-dependency-maintenance)（英文）里列出的
例外除外。GitHub Actions 都锁定到 commit SHA。

## Commit 和 pull request

- 代码注释和 KDoc 采用中英双语：先写英文，再写意思相同的简体中文。标识符、日志信息和 commit
  信息保持英文。
- Commit 信息遵循 [Conventional Commits](https://www.conventionalcommits.org/)：`feat:`、
  `fix:`、`docs:`、`test:`、`build:`、`ci:`、`chore:`、`refactor:`（Dependabot 使用 `deps:`）。
  如果原因不明显，请在正文里说明为什么这样改。
- 每个 commit 只做一件事，每个 pull request 只讲一个主题。
- 用户能感知到的改动，请写进 `CHANGELOG.md` 的 `## [Unreleased]` 下。
- 不需要 DCO 或 CLA：参与贡献即表示你同意你的贡献以 MIT 许可证发布。
- 绝不提交 keystore、密码、`local.properties`、模型文件或构建产物。

## Bug 和安全问题

Bug：用表单提 issue。安全和隐私问题：按 [SECURITY.zh-CN.md](SECURITY.zh-CN.md) 里的方式私下报告。
参与本项目即表示你同意遵守[行为准则](CODE_OF_CONDUCT.zh-CN.md)。

## 发布（维护者）

只有维护者可以发布版本。具体流程见 [AGENTS.md 第 6 节](AGENTS.md#6-releases)（英文）；
下载的文件按 [docs/verifying-releases.zh-CN.md](docs/verifying-releases.zh-CN.md) 校验。

## AI 代理

让 AI 编程代理先读 [AGENTS.md](AGENTS.md)（英文）。
