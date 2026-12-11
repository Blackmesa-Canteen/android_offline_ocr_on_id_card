# Demo card / 演示证件

`front.png` is the front of a fictional joke ID card of the Song-dynasty poet 辛弃疾, widely
circulated online (original source unknown). It is the only ID card image allowed in this
repository; it will be removed on request. Its ID number fails the GB 11643 checksum on purpose
and its birth year (1140) is before 1800. `front.json` is a hand transcription of the printed
fields, used as ground truth by the instrumented tests of `:idcard-ppocr`. Variants are generated
at test time and never stored.

`front.png` 是一张广为流传的虚构恶搞身份证（宋代词人辛弃疾）的人像面，原始出处不明。它是本仓库
唯一允许的身份证图片，如有要求将予以删除。其身份证号故意不通过 GB 11643 校验，出生年份（1140）
早于 1800 年。`front.json` 是卡面字段的手工转录，作为 `:idcard-ppocr` 设备测试的标准答案。变体在
测试时生成，从不保存。

- Crop: pixels (133, 103)–(565, 378) of the source image, no other edit. / 裁剪：源图像素
  (133, 103)–(565, 378)，无其他修改。
- SHA-256 `front.png`: `3093bd3c5c3b2974049eae90941427a472fb39bd67a5b750181392df1e31af95`
