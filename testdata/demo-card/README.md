# Demo card / 演示证件

`front.png` and `back.png` are the two sides of a fictional joke ID card of the Song-dynasty poet
辛弃疾, widely circulated online (original source unknown). They are the only ID card images
allowed in this repository; they will be removed on request. The ID number fails the GB 11643
checksum on purpose and the birth year (1140) is before 1800, so the front never completes a scan;
the back completes with three warnings (start before 1984, a 67-year period, expired).
`front.json` and `back.json` are hand transcriptions of the printed fields, used as ground truth
by the instrumented tests of `:idcard-ppocr`. Variants are generated at test time and never
stored.

`front.png` 和 `back.png` 是一张广为流传的虚构恶搞身份证（宋代词人辛弃疾）的两面，原始出处
不明。它们是本仓库唯一允许的身份证图片，如有要求将予以删除。身份证号故意不通过 GB 11643 校验，
出生年份（1140）早于 1800 年，因此正面永远不会完成扫描；背面会完成，并带有三个警告（起始日期早于
1984 年、期限 67 年、已过期）。`front.json` 和 `back.json` 是卡面字段的手工转录，作为
`:idcard-ppocr` 设备测试的标准答案。变体在测试时生成，从不保存。

- Crop: pixels (133, 103)–(565, 378) of the source image, no other edit. / 裁剪：源图像素
  (133, 103)–(565, 378)，无其他修改。
- SHA-256 `front.png`: `3093bd3c5c3b2974049eae90941427a472fb39bd67a5b750181392df1e31af95`
- Crop of `back.png`: pixels (133, 529)–(565, 804) of the source image, no other edit. / `back.png`
  的裁剪：源图像素 (133, 529)–(565, 804)，无其他修改。
- SHA-256 `back.png`: `3e3da1bdc7699ee1b4b953c6b0bbfdd7a44b02b2c4ff090aee246cfef413956a`
