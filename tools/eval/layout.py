"""Card layout: field areas of the upright 856x540 card, the filter (port of CardLayout.kt), and
the measurement on the demo card that the areas come from.

卡片版面：摆正后 856x540 卡片上的字段区域、过滤函数（CardLayout.kt 的移植），以及得出这些区域
所用的演示证件测量。

Run `tools/eval/run.sh layout.py` to measure: each side of the demo card is resized to 856x540,
read with PP-OCRv5, and every line is matched to the field whose ground truth (label + value)
contains it. Printed: the field, the line's normalised box and centre, and the area its centre
falls in. Recognised text is never printed.
运行 `tools/eval/run.sh layout.py` 进行测量：演示证件每一面缩放到 856x540，用 PP-OCRv5 识别，
每一行匹配到其标准答案（标签 + 值）包含该行的字段。只打印字段名、该行的归一化框与中心，以及
中心所在的区域；从不打印识别出的文字。
"""

from __future__ import annotations

import json
import os

import cv2

import pipeline as pl

# Field areas as (left, top, right, bottom), fractions of the card's width and height, measured
# on the demo card (see main) with margins for printing and rectification tolerance. Keep in sync
# with idcard-core CardLayout.kt.
# 字段区域 (左, 上, 右, 下)，为卡片宽高的比例，在演示证件上测得（见 main），并为印刷与矫正误差
# 留有余量。须与 idcard-core 的 CardLayout.kt 保持一致。
FRONT_AREAS = {
    "name": (0.02, 0.05, 0.64, 0.22),
    "sex_ethnicity": (0.02, 0.22, 0.64, 0.34),
    "birth": (0.02, 0.34, 0.64, 0.47),
    "address": (0.02, 0.47, 0.64, 0.77),
    "id_number": (0.02, 0.77, 0.98, 0.97),
}
BACK_AREAS = {
    "title": (0.28, 0.03, 0.98, 0.45),
    "authority": (0.18, 0.62, 0.98, 0.785),
    "validity": (0.18, 0.785, 0.98, 0.97),
}
AREAS = {"front": FRONT_AREAS, "back": BACK_AREAS}


def area_of(box, side, width, height):
    """The first area of `side` that contains the box centre, or None.

    `side` 中第一个包含框中心的区域；没有则为 None。
    """
    cx = float(box[:, 0].min() + box[:, 0].max()) / 2 / width
    cy = float(box[:, 1].min() + box[:, 1].max()) / 2 / height
    for name, (x0, y0, x1, y1) in AREAS[side].items():
        if x0 <= cx < x1 and y0 <= cy < y1:
            return name
    return None


def filter_lines(lines, side, width, height):
    """Keep the (box, text, score) lines whose centre lies in a field area of `side`.

    保留中心落在 `side` 某个字段区域内的 (框, 文本, 分数) 行。
    """
    return [x for x in lines if area_of(x[0], side, width, height) is not None]


def in_any_area(box, width, height):
    """True if the box centre lies in a field area of either side (usable before recognition).

    框中心落在任一面的某个字段区域内时为 True（可在识别前使用）。
    """
    return any(area_of(box, side, width, height) is not None for side in AREAS)


def _keys(side, gt):
    if side == "front":
        return {"name": "姓名" + gt["name"],
                "sex_ethnicity": "性别" + gt["gender"] + "民族" + gt["ethnicity"],
                "birth": "出生" + gt["birth"], "address": "住址" + gt["address"],
                "id_number": "公民身份号码" + gt["id_number"]}
    return {"title": "中华人民共和国居民身份证", "authority": "签发机关" + gt["issuing_authority"],
            "validity": "有效期限" + gt["validity_start"] + "-" + gt["validity_end"]}


def main():
    from evaluate import substring_distance

    testdata = os.path.join(os.environ.get("TESTDATA", "/testdata"), "demo-card")
    pl.fetch_models()
    ocr = pl.PPOCRv5()
    for side in ("front", "back"):
        img = cv2.imread(os.path.join(testdata, f"{side}.png"))
        card = cv2.resize(img, (pl.CARD_W, pl.CARD_H), interpolation=cv2.INTER_CUBIC)
        with open(os.path.join(testdata, f"{side}.json")) as f:
            gt = {k: "".join(str(v).split()) for k, v in json.load(f).items() if isinstance(v, str)}
        keys = _keys(side, gt)
        lines, _ = ocr(card)
        print(f"\n{side}: {img.shape[1]}x{img.shape[0]} px resized to {pl.CARD_W}x{pl.CARD_H}, "
              f"{len(lines)} lines")
        print(f"{'field':<15}{'len':>4}{'x0':>7}{'y0':>7}{'x1':>7}{'y1':>7}{'cx':>7}{'cy':>7}  area")
        for box, text, _ in lines:
            t = "".join(text.split())
            field, best = "other", 1.0
            for k, v in keys.items():
                d = substring_distance(t, v) / max(1, len(t)) if t else 1.0
                if d < best:
                    field, best = k, d
            if best > 0.34:
                field = "other"
            x0, x1 = box[:, 0].min() / pl.CARD_W, box[:, 0].max() / pl.CARD_W
            y0, y1 = box[:, 1].min() / pl.CARD_H, box[:, 1].max() / pl.CARD_H
            print(f"{field:<15}{len(t):>4}{x0:>7.3f}{y0:>7.3f}{x1:>7.3f}{y1:>7.3f}"
                  f"{(x0 + x1) / 2:>7.3f}{(y0 + y1) / 2:>7.3f}  "
                  f"{area_of(box, side, pl.CARD_W, pl.CARD_H) or '-'}")


if __name__ == "__main__":
    main()
