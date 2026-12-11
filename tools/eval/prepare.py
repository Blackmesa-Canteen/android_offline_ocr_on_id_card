"""Fetch and verify the models, take the upright front card, check the ground truth.

By default the card is the repository's demo card (testdata/demo-card/front.png, already cropped)
and the ground truth is testdata/demo-card/front.json. With --source PAGE, the front is found on a
photo or scan of a page instead, and the ground truth must be written by hand.

获取并校验模型，取得正立的卡片正面，检查标注。

默认使用仓库中的演示证件（testdata/demo-card/front.png，已裁好），标注为
testdata/demo-card/front.json。使用 --source PAGE 时，改为从一页照片或扫描件中查找正面，标注需手写。

Output (eval dir only): front.png, front.json, debug/source_cards.png.
Never prints field values: only field names, lengths and whether the ID checksum passes.
输出（仅在评测目录）：front.png、front.json、debug/source_cards.png。
从不打印字段值：只打印字段名、长度以及身份证号校验位是否通过。
"""

from __future__ import annotations

import argparse
import json
import os
import re

import cv2
import numpy as np

import pipeline as pl

FIELDS = ("name", "gender", "ethnicity", "birth", "address", "id_number")
ID_LABEL = "公民身份号码"


def gb11643_ok(id18: str) -> bool:
    """GB 11643-1999 check character (ISO 7064 MOD 11-2).

    GB 11643-1999 校验码（ISO 7064 MOD 11-2）。
    """
    if not re.fullmatch(r"\d{17}[\dXx]", id18):
        return False
    weights = [7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2]
    total = sum(int(c) * w for c, w in zip(id18[:17], weights))
    return "10X98765432"[total % 11] == id18[17].upper()


def find_cards(page):
    """Card candidates on a white page: non-white mask -> close -> external contours -> quads.

    白纸上的卡片候选：非白色掩膜 -> 闭运算 -> 外轮廓 -> 四边形。
    """
    grey = cv2.cvtColor(page, cv2.COLOR_BGR2GRAY)
    mask = (cv2.GaussianBlur(grey, (5, 5), 0) < 245).astype(np.uint8) * 255
    mask = cv2.morphologyEx(mask, cv2.MORPH_CLOSE, np.ones((15, 15), np.uint8))
    contours, _ = cv2.findContours(mask, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    quads = []
    for c in contours:
        if cv2.contourArea(c) < 0.03 * grey.size:
            continue
        rect = cv2.minAreaRect(c)  # rounded corners: fit a rectangle, not a polygon / 圆角：拟合矩形
        q = pl.order_quad(cv2.boxPoints(rect))
        if 1.4 <= pl.quad_aspect(q) <= 1.8:
            quads.append(q)
    return quads


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--source", help="a page with the card on it; default: the repository's demo card")
    args = ap.parse_args()

    pl.fetch_models()
    testdata = os.path.join(os.environ.get("TESTDATA", "/testdata"), "demo-card")
    if args.source is None:
        # The demo card is already an upright crop: the whole image is the card.
        # 演示证件已经是正立的裁剪图：整张图就是卡片。
        args.source = os.path.join(testdata, "front.png")
        page = cv2.imread(args.source)
        if page is None:
            raise SystemExit(f"cannot read {args.source}")
        h0, w0 = page.shape[:2]
        quads = [np.float32([[0, 0], [w0, 0], [w0, h0], [0, h0]])]
        gt_path = os.path.join(pl.EVAL_DIR, "ground_truth.json")
        with open(os.path.join(testdata, "front.json")) as src, open(gt_path, "w") as dst:
            dst.write(src.read())
    else:
        page = cv2.imread(args.source)
        if page is None:
            raise SystemExit(f"cannot read {args.source}")
        quads = find_cards(page)
    print(f"source {page.shape[1]}x{page.shape[0]} px, card candidates: {len(quads)}")

    ocr = pl.PPOCRv5()
    front = None
    for i, q in enumerate(quads):
        w = int(round((np.linalg.norm(q[0] - q[1]) + np.linalg.norm(q[2] - q[3])) / 2))
        h = int(round((np.linalg.norm(q[1] - q[2]) + np.linalg.norm(q[3] - q[0])) / 2))
        M = cv2.getPerspectiveTransform(q, np.float32([[0, 0], [w, 0], [w, h], [0, h]]))
        card = cv2.warpPerspective(page, M, (w, h), flags=cv2.INTER_CUBIC,
                                   borderMode=cv2.BORDER_REPLICATE)
        lines, _ = ocr(card)
        texts = ["".join(t.split()) for _, t, _ in lines]
        is_front = any(ID_LABEL in t for t in texts)
        print(f"candidate {i}: {w}x{h} px, {len(lines)} lines, front={is_front}")
        if is_front and front is None:
            # Normalised box of the longest digit run, used to aim glare at the ID number.
            # 最长数字串的归一化框，用于把眩光对准身份证号。
            id_box = None
            best = 0
            for box, t, _ in lines:
                run = max((len(m) for m in re.findall(r"[0-9Xx]+", t)), default=0)
                if run > best:
                    best, id_box = run, box
            front = dict(card=card, quad=q, size=(w, h), id_box=id_box)
    if front is None:
        raise SystemExit("no candidate contains the ID number label; crop by hand and rerun")

    cv2.imwrite(os.path.join(pl.EVAL_DIR, "front.png"), front["card"])
    w, h = front["size"]
    meta = {"source": os.path.basename(args.source), "quad_on_source": front["quad"].tolist(),
            "width": w, "height": h}
    if front["id_box"] is not None:
        b = np.asarray(front["id_box"], np.float32)
        meta["id_region"] = [float(b[:, 0].min() / w), float(b[:, 1].min() / h),
                             float(b[:, 0].max() / w), float(b[:, 1].max() / h)]
    with open(os.path.join(pl.EVAL_DIR, "front.json"), "w") as f:
        json.dump(meta, f, indent=2)
    dbg = page.copy()
    for q in quads:
        cv2.polylines(dbg, [q.astype(np.int32)], True, (0, 0, 255), 2)
    os.makedirs(os.path.join(pl.EVAL_DIR, "debug"), exist_ok=True)
    cv2.imwrite(os.path.join(pl.EVAL_DIR, "debug", "source_cards.png"), dbg)
    print(f"front.png written: {w}x{h} px ({w / 85.6:.1f} px/mm)")

    gt_path = os.path.join(pl.EVAL_DIR, "ground_truth.json")
    if not os.path.exists(gt_path):
        with open(gt_path, "w") as f:
            json.dump({k: "" for k in FIELDS}, f, indent=2, ensure_ascii=False)
        raise SystemExit(f"{gt_path} created empty: transcribe the front fields by hand, then rerun")
    with open(gt_path) as f:
        gt = json.load(f)
    for k in FIELDS:
        v = "".join(str(gt.get(k, "")).split())
        print(f"ground truth {k}: {len(v)} chars" + ("" if v else "  <-- EMPTY"))
    idn = "".join(gt.get("id_number", "").split())
    print(f"ground truth id_number passes GB 11643 checksum: {gb11643_ok(idn)}")


if __name__ == "__main__":
    main()
