<!-- No ID card images or real personal data. / 不要附身份证图片或真实个人数据。 -->

## Summary / 概述

<!-- What and why; link issues (Fixes #123). / 改了什么、为什么；关联 issue（Fixes #123）。 -->

## Checklist / 检查清单

- [ ] `./gradlew check assembleDebug` passes / 通过
- [ ] No ID card images or real personal data (only exception: the demo card in `testdata/demo-card/` and its screenshots in `docs/images/`) / 无身份证图片或真实个人数据（唯一例外：`testdata/demo-card/` 中的演示证件及 `docs/images/` 中的截图）
- [ ] Nothing recognised goes to storage or logs; no new permission or AI dependency / 识别内容不进存储和日志；无新增权限或 AI 依赖
- [ ] Tested on a device if camera or OCR code changed / 改了相机或 OCR 代码时已在真机测试
