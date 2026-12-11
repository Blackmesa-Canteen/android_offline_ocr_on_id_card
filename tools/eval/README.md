# Local OCR evaluation

Measures how well PP-OCRv5 reads the front of an ID card under simulated capture conditions, and
compares five front ends: **A** raw frame, **B** classical card rectifier (856×540) then OCR,
**C** B plus the 0.x app's binarisation (the control promised in `docs/architecture.md`),
**B_layout** B with the app's layout filter (lines whose box centre lies outside every field area
of the front are dropped; `layout.py`, a port of `CardLayout.kt`), and **D_clahe** B plus CLAHE
(clip 2.0, 8 × 8 tiles) on the L channel in CIELAB. Without a card, B, B_layout and D read the raw
frame, and B_layout equals B.

## Rules

- The source card is the repository's fictional demo card (`testdata/demo-card/`), mounted
  read-only. Variants, crops, debug renders and models go to the git-ignored `build/eval` (or
  `EVAL_DIR`); never commit them.
- Variants simulate capture conditions only: placement, scale, tilt, rotation, background, blur,
  noise, exposure, colour temperature, glare, JPEG. Card text, digits and the portrait are never
  edited and no text is drawn.
- Outputs are metrics. `results.csv` and the summary hold CER, exact-match flags, ID length and
  checksum result, timings and sharpness; recognised text is never written or printed.

## Run

```sh
export PODMAN="host-spawn podman"      # inside a toolbox; omit on the host
tools/eval/run.sh prepare.py           # models (SHA-256 checked), demo card and its ground truth
# another card: tools/eval/run.sh prepare.py --source /data/page.jpg, with a hand-written
# /data/ground_truth.json (prepare.py creates an empty template)
tools/eval/run.sh augment.py -n 300    # variants/vNNNN.jpg + variants/variants.csv (fixed seed)
tools/eval/run.sh evaluate.py          # results.csv + summary
tools/eval/run.sh evaluate.py --summary-only
tools/eval/run.sh evaluate.py --rectifier-sweep   # rectifier parameter grid, no OCR
tools/eval/run.sh layout.py            # measure the field areas on both sides of the demo card
```

`run.sh` starts a throwaway `python:3.12-slim` container (pinned digest), installs
`requirements.txt`, mounts the eval dir at `/data`, and this directory and `testdata/` read-only
at `/work` and `/testdata`.

## Reading the summary

- Cells are **mean CER / exact-match %** per field, by front end and severity (0 = clean,
  3 = worst level of any applied factor). CER = edit distance to the best-matching substring
  of up to 3 adjacent recognised lines, divided by the field length, capped at 1. The ID number is
  compared to the closest run of `[0-9X]`.
- `rect%`: the rectifier found the card with every corner within 3 % of the card diagonal.
- `id fail%`: an 18-character ID was read and fails the GB 11643 checksum, as the demo number
  should. Any ID that *passes* is a misread that looks valid and is counted separately.
- `lap_var`: variance of the Laplacian of the rectified grey card. Sensor noise and glare raise it,
  so read it together with the noise level.
- Timings are this host's CPU with 4 threads: compare stages, not phones. B_layout's timings come
  from a second run that recognises only the boxes inside a field area of either side, i.e. what
  filtering before recognition would save; its accuracy is B's lines filtered after recognition,
  as in the app. D's CLAHE time is in the `legacy` column.
- `compare_summary`: B vs B_layout vs D per field; B vs D by exposure bucket (dark or bright
  gain, level 1–3) and by the mean grey level of the image read (the gate rejects below 50); and
  D applied only below a grey-level threshold. `lines` is the number of lines kept, `rec in` the
  number of boxes sent to the recogniser.
- `layout.py` measures the field areas on both sides of the demo card and prints field names and
  normalised boxes only, never recognised text.
- One source image, upscaled for large cards: treat every number as indicative.

---

# 本地 OCR 评测

在模拟的拍摄条件下评估 PP-OCRv5 读取身份证正面的效果，并比较五种前端：**A** 原始画面；
**B** 经典方法矫正卡片（856×540）后再识别；**C** 在 B 的基础上加 0.x 应用的二值化
（即 `docs/architecture.md` 中承诺的对照组）；**B_layout** 在 B 的基础上加应用的版面过滤（框中心
落在正面所有字段区域之外的行被丢弃；`layout.py`，移植自 `CardLayout.kt`）；**D_clahe** 在 B 的
基础上对 CIELAB 的 L 通道做 CLAHE（clip 2.0，8 × 8 分块）。找不到卡片时，B、B_layout 和 D 读取
原始画面，B_layout 与 B 相同。

## 规则

- 源卡片是仓库中的虚构演示证件（`testdata/demo-card/`），以只读方式挂载。变体、裁剪、调试图
  与模型写到被 git 忽略的 `build/eval`（或 `EVAL_DIR`）；不要提交它们。
- 变体只模拟拍摄条件：摆放、缩放、透视、旋转、背景、模糊、噪声、曝光、色温、眩光、JPEG。
  从不修改卡面文字、数字或头像，也不绘制任何文字。
- 输出只有指标。`results.csv` 与汇总只包含 CER、完全匹配标记、身份证号长度与校验结果、
  耗时和清晰度；识别出的文字从不写出或打印。

## 运行

命令见上文英文部分。`run.sh` 启动一次性的 `python:3.12-slim` 容器（固定摘要），安装
`requirements.txt`，把评测目录挂载到 `/data`，本目录和 `testdata/` 以只读方式挂载到 `/work` 和
`/testdata`。默认使用演示证件及其标注 `front.json`；用 `--source` 评测其他卡片时，
`ground_truth.json` 需人工转录（`prepare.py` 会生成空模板）。

## 如何阅读汇总

- 单元格为各字段的**平均 CER / 完全匹配率**，按前端与严重度分组（0 为无干扰，3 为所施加
  因素中的最高级别）。CER = 与最多 3 个相邻识别行拼接后最匹配子串的编辑距离除以字段长度，
  上限为 1。身份证号与最接近的 `[0-9X]` 连续串比较。
- `rect%`：矫正器找到卡片且每个角点误差都在卡片对角线的 3% 以内。
- `id fail%`：读出 18 位号码且未通过 GB 11643 校验（演示号码本应如此）。*通过*校验的号码
  是看似有效的误读，单独计数。
- `lap_var`：矫正后灰度卡片的拉普拉斯方差。传感器噪声和眩光会使其升高，需结合噪声级别解读。
- 耗时来自本机 CPU（4 线程）：用于比较各阶段，不代表手机性能。B_layout 的耗时来自第二次运行，
  只识别中心落在任一面字段区域内的框，即在识别前过滤能节省的时间；其准确率是 B 的识别结果在识别后
  过滤（与应用相同）。D 的 CLAHE 耗时记在 `legacy` 列。
- `compare_summary`：B、B_layout 与 D 的逐字段比较；B 与 D 按曝光分组（暗或亮增益，1–3 级）和按所读
  图像的平均灰度分组（质量门在 50 以下拒绝）；以及仅在灰度低于阈值时使用 D。`lines` 为保留的行数，
  `rec in` 为送入识别器的框数。
- `layout.py` 在演示证件两面上测量字段区域，只打印字段名和归一化的框，从不打印识别出的文字。
- 只有一张源图，大尺寸卡片由放大得到：所有数字仅供参考。
