> [!CAUTION]
> **Never attach an image of an ID card** (real, specimen or synthetic) or real personal data.
> **请不要附上任何身份证图片**（真实、样本或合成的都不行），也不要包含真实的个人数据。

## Summary / 概述

<!-- What does this change and why? Link related issues (Fixes #123). -->
<!-- 改了什么，为什么改？请关联相关 issue（Fixes #123）。 -->

## Type of change / 改动类型

- [ ] Bug fix / 修复 bug
- [ ] New feature / 新功能
- [ ] Breaking change / 不兼容的改动
- [ ] Documentation or CI only / 仅文档或 CI

## Checklist / 检查清单

- [ ] **No ID card images (real, specimen or synthetic) and no real personal data, in code, tests, docs or this description / 代码、测试、文档和本说明里都没有身份证图片（真实、样本或合成的），也没有真实的个人数据**
- [ ] No frame, recognised text or parsed field is written to storage or logs, in any build type / 任何构建类型都不会把相机画面、识别出的文字或解析出的字段写入存储或日志
- [ ] No new permission, network access, LLM/generative-AI or cloud AI dependency / 没有新增权限、网络访问、大模型/生成式 AI 或云端 AI 依赖
- [ ] Model URLs, revisions and SHA-256 values unchanged, or the change and its source are explained above / 模型的 URL、版本和 SHA-256 没有改动，或已在上文说明改动内容及来源
- [ ] Tests added or updated (fictional text only) / 已添加或更新测试（只用虚构文字）
- [ ] `./gradlew check assembleDebug` passes locally / 本地 `./gradlew check assembleDebug` 通过
- [ ] Checked on a real device, if camera, vision or OCR code changed / 如果改动了相机、视觉或 OCR 代码，已在真机上检查
- [ ] CHANGELOG / docs updated if behaviour changed / 如果行为有变化，已更新 CHANGELOG 或文档
