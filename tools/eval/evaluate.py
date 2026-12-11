"""Run the front ends on every variant, score per-field CER, write results.csv and print a summary.

在每个变体上运行各前端，按字段计算 CER，写出 results.csv 并打印汇总。

results.csv holds metrics only (CER, exact match, ID length and checksum result, timings, sharpness);
recognised text is kept in memory and never written or printed.
results.csv 只包含指标（CER、完全匹配、身份证号长度与校验结果、耗时、清晰度）；
识别文本只保存在内存中，从不写出或打印。
"""

from __future__ import annotations

import argparse
import csv
import itertools
import json
import math
import os
import re
import statistics
import time

import cv2
import numpy as np

import pipeline as pl
from prepare import FIELDS, gb11643_ok

TEXT_FIELDS = ("name", "gender", "ethnicity", "birth", "address")
WINDOW = 3  # consecutive recognised lines that a field may span / 字段可跨越的相邻行数


def levenshtein(a: str, b: str) -> int:
    prev = list(range(len(b) + 1))
    for i, ca in enumerate(a, 1):
        cur = [i]
        for j, cb in enumerate(b, 1):
            cur.append(min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (ca != cb)))
        prev = cur
    return prev[-1]


def substring_distance(pattern: str, text: str) -> int:
    """Smallest edit distance between pattern and any substring of text (Myers 1999, bit-parallel).

    pattern 与 text 任意子串之间的最小编辑距离（Myers 1999 位并行算法）。
    """
    m = len(pattern)
    if m == 0:
        return 0
    peq = {}
    for i, c in enumerate(pattern):
        peq[c] = peq.get(c, 0) | (1 << i)
    mask, high = (1 << m) - 1, 1 << (m - 1)
    pv, mv, score, best = mask, 0, m, m
    for c in text:
        eq = peq.get(c, 0)
        xv = eq | mv
        xh = ((((eq & pv) + pv) & mask) ^ pv) | eq
        ph = mv | (~(xh | pv) & mask)
        mh = pv & xh
        if ph & high:
            score += 1
        elif mh & high:
            score -= 1
        ph = (ph << 1) & mask
        mh = (mh << 1) & mask
        pv = mh | (~(xv | ph) & mask)
        mv = ph & xv
        best = min(best, score)
    return best


def _brute_substring_distance(p, t):
    return min([len(p)] + [levenshtein(p, t[i:j]) for i in range(len(t) + 1)
                           for j in range(i, len(t) + 1)])


def selftest():
    rng = np.random.default_rng(0)
    for _ in range(300):
        p = "".join(rng.choice(list("abc"), rng.integers(1, 8)))
        t = "".join(rng.choice(list("abcd"), rng.integers(0, 12)))
        assert substring_distance(p, t) == _brute_substring_distance(p, t), (p, t)
    assert gb11643_ok("11010519491231002X")
    print("selftest ok")


def score_lines(lines, gt):
    """Per-field CER against the best-matching line or window of adjacent lines.

    Text fields: smallest edit distance to any substring of a window of up to WINDOW
    consecutive lines (labels such as 姓名 may share the value's box). ID number: Levenshtein to
    the closest run of [0-9Xx] in such a window. CER = distance / len(gt), capped at 1.
    与最匹配的行或相邻行窗口比较得到各字段 CER。文本字段：与最多 WINDOW 个相邻行拼接后任意子串的
    最小编辑距离（姓名等标签可能与值在同一框内）。身份证号：与窗口中最接近的 [0-9Xx] 连续串的
    Levenshtein 距离。CER = 距离 / 标注长度，上限为 1。
    """
    lines = ["".join(t.split()) for t in lines]
    windows = ["".join(lines[i:i + WINDOW]) for i in range(len(lines))] or [""]
    out = {}
    for f in TEXT_FIELDS:
        g = gt[f]
        d = min(substring_distance(g, w) for w in windows)
        out[f] = min(1.0, d / len(g))
    g = gt["id_number"]
    runs = {r for w in windows for r in re.findall(r"[0-9Xx]+", w)}
    best, best_d = "", len(g)
    for r in runs:
        d = levenshtein(g, r)
        if d < best_d or (d == best_d and len(r) == len(g)):
            best, best_d = r, d
    out["id_number"] = min(1.0, best_d / len(g))
    out["id_len"] = len(best)
    out["id_checksum"] = ("pass" if gb11643_ok(best) else "fail") if len(best) == 18 else "na"
    return out


def quad_error(found, truth):
    """Max corner distance divided by the true card diagonal. / 最大角点误差除以真实卡片对角线长度。"""
    if found is None:
        return float("nan")
    diag = np.linalg.norm(truth[0] - truth[2])
    return float(np.max(np.linalg.norm(found - truth, axis=1)) / diag)


RECT_OK = 0.03


def run(args):
    with open(os.path.join(pl.EVAL_DIR, "ground_truth.json")) as f:
        gt = {k: "".join(str(v).split()) for k, v in json.load(f).items() if k in FIELDS}
    var_dir = os.path.join(pl.EVAL_DIR, "variants")
    with open(os.path.join(var_dir, "variants.csv")) as f:
        variants = list(csv.DictReader(f))
    if args.limit:
        variants = variants[: args.limit]
    pl.fetch_models()
    ocr = pl.PPOCRv5(threads=args.threads, det_limit_side_len=args.det_limit_side_len,
                     det_limit_type=args.det_limit_type)
    rows = []
    t_start = time.time()
    for n, v in enumerate(variants):
        frame = cv2.imread(os.path.join(var_dir, v["variant"]))
        truth = np.array([float(x) for x in v["quad"].split()], np.float32).reshape(4, 2)
        res, quad, sharp, lum = pl.run_front_ends(frame, ocr)
        err = quad_error(quad, truth)
        for fe in pl.FRONT_ENDS:
            s = score_lines(res[fe]["lines"], gt)
            tm = res[fe]["timings"]
            row = {"variant": v["variant"], "factor": v["factor"], "levels": v["levels"],
                   "severity": int(v["severity"]), "frame_w": v["frame_w"],
                   "card_w_px": v["card_w_px"], "bg": v["bg"], "bg_mean": v["bg_mean"],
                   "glare_on_id": v["glare_on_id"], "gain": v["gain"],
                   "front_end": fe, "rect_found": quad is not None,
                   "rect_err": round(err, 4) if not math.isnan(err) else "",
                   "rect_ok": bool(err < RECT_OK) if not math.isnan(err) else False,
                   "lap_var": round(sharp, 1) if not math.isnan(sharp) else "",
                   "mean_lum": round(lum, 1), "n_lines": len(res[fe]["lines"]),
                   "n_rec": tm["n_rec"]}
            for f in FIELDS:
                row[f"cer_{f}"] = round(s[f], 4)
                row[f"exact_{f}"] = s[f] == 0
            row["id_len"], row["id_checksum"] = s["id_len"], s["id_checksum"]
            for k in ("rect_ms", "legacy_ms", "det_ms", "rec_ms"):
                row[k] = round(tm[k], 1)
            row["total_ms"] = round(sum(tm[k] for k in ("rect_ms", "legacy_ms", "det_ms", "rec_ms")), 1)
            rows.append(row)
        if (n + 1) % 25 == 0:
            print(f"{n + 1}/{len(variants)} variants, {time.time() - t_start:.0f} s")
    path = os.path.join(pl.EVAL_DIR, "results.csv")
    with open(path, "w", newline="") as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
        w.writeheader()
        w.writerows(rows)
    print(f"wrote {path}")


# ---------------------------------------------------------------------------------------------
# Summary / 汇总
# ---------------------------------------------------------------------------------------------

def _f(x):
    return float(x) if x not in ("", None) else float("nan")


def _b(x):
    return str(x) == "True"


def _mean(xs):
    xs = [x for x in xs if not math.isnan(x)]
    return sum(xs) / len(xs) if xs else float("nan")


SHORT = {"name": "name", "gender": "sex", "ethnicity": "eth", "birth": "birth",
         "address": "addr", "id_number": "id"}


def summary(args):
    with open(os.path.join(pl.EVAL_DIR, "results.csv")) as f:
        rows = list(csv.DictReader(f))
    fes = [fe for fe in pl.FRONT_ENDS if any(r["front_end"] == fe for r in rows)]
    n_var = len({r["variant"] for r in rows})
    print(f"\n{n_var} variants x {len(fes)} front ends. Cells: mean CER / exact-match %.")
    hdr = f"{'front end':<19}{'sev':>4}{'n':>5}{'rect%':>7}" + "".join(
        f"{SHORT[f]:>13}" for f in FIELDS) + f"{'id fail%':>9}{'ms med':>8}"
    print(hdr)
    print("-" * len(hdr))
    for fe in fes:
        for sev in ("0", "1", "2", "3", "all"):
            g = [r for r in rows if r["front_end"] == fe and (sev == "all" or r["severity"] == sev)]
            if not g:
                continue
            line = f"{fe:<19}{sev:>4}{len(g):>5}"
            line += f"{100 * _mean([_b(r['rect_ok']) for r in g]):>6.0f}%" if fe != "A_raw" else f"{'-':>7}"
            for fl in FIELDS:
                c = _mean([_f(r[f"cer_{fl}"]) for r in g])
                e = 100 * _mean([_b(r[f"exact_{fl}"]) for r in g])
                line += f"{c:>8.3f}/{e:>3.0f}%"
            # ID read as 18 characters and checksum fails (expected for this card)
            # 身份证号读出 18 位且校验失败（此卡的预期结果）
            line += f"{100 * _mean([r['id_checksum'] == 'fail' for r in g]):>8.0f}%"
            line += f"{statistics.median(_f(r['total_ms']) for r in g):>8.0f}"
            print(line)
        print()
    g = [r for r in rows if r["front_end"] == "B_rectified"]
    print("Rectification success (B) by background:")
    for kind in ("plain", "noisy"):
        cells = []
        for name, lo, hi in (("dark", 0, 100), ("mid", 100, 170), ("light", 170, 256)):
            s = [r for r in g if r["bg"] == kind and lo <= _f(r["bg_mean"]) < hi]
            cells.append(f"{name} {100 * _mean([_b(r['rect_ok']) for r in s]):.0f}% (n={len(s)})")
        print(f"  {kind:<6}" + "   ".join(cells))
    fv = [r for r in rows if r["id_checksum"] == "pass"]
    print(f"ID strings of 18 chars that PASS the checksum (misreads that look valid): {len(fv)}")

    # Per factor at severity 3, mean CER over fields / 严重度 3 下各因素的平均 CER
    print("\nSingle-factor variants, mean CER over all six fields, by level 1/2/3:")
    factors = sorted({r["factor"] for r in rows} - {"clean", "combo"})
    print(f"{'factor':<13}" + "".join(f"{fe:>26}" for fe in fes))
    for fac in factors:
        line = f"{fac:<13}"
        for fe in fes:
            cells = []
            for lvl in ("1", "2", "3"):
                g = [r for r in rows if r["front_end"] == fe and r["factor"] == fac and r["severity"] == lvl]
                cells.append(_mean([_mean([_f(r[f"cer_{x}"]) for x in FIELDS]) for r in g]))
            line += f"{'  '.join(f'{c:.3f}' for c in cells):>26}"
        print(line)

    g = [r for r in rows if r["front_end"] == "B_rectified" and r["factor"] == "glare"]
    if g:
        on = [r for r in g if r["glare_on_id"] == "True"]
        off = [r for r in g if r["glare_on_id"] != "True"]
        print(f"\nB, glare variants: ID exact {100 * _mean([_b(r['exact_id_number']) for r in on]):.0f}% "
              f"with glare on the ID (n={len(on)}) vs {100 * _mean([_b(r['exact_id_number']) for r in off]):.0f}% "
              f"elsewhere (n={len(off)})")

    # Card size in the frame / 卡片在画面中的尺寸
    print("\nBy card width in the frame (px), mean CER over fields / ID exact %:")
    bins = [(0, 300), (300, 420), (420, 600), (600, 900), (900, 2000)]
    print(f"{'card px':<12}" + "".join(f"{fe:>22}" for fe in fes))
    for lo, hi in bins:
        line = f"{lo}-{hi:<8}"
        for fe in fes:
            g = [r for r in rows if r["front_end"] == fe and lo <= _f(r["card_w_px"]) < hi]
            c = _mean([_mean([_f(r[f"cer_{x}"]) for x in FIELDS]) for r in g])
            e = 100 * _mean([_b(r["exact_id_number"]) for r in g])
            line += f"{f'{c:.3f} / {e:.0f}% (n={len(g)})':>22}"
        print(line)

    # Laplacian sharpness of the rectified card vs errors / 矫正卡片的拉普拉斯清晰度与错误率
    g = [r for r in rows if r["front_end"] == "B_rectified" and _b(r["rect_ok"])]
    if g:
        g.sort(key=lambda r: _f(r["lap_var"]))
        good = lambda r: all(_b(r[f"exact_{x}"]) for x in ("name", "id_number"))  # noqa: E731
        print("\nB, correctly rectified frames, by variance of Laplacian (856x540 grey card):")
        print(f"{'lap_var range':<20}{'n':>4}{'mean CER':>10}{'name+ID exact':>15}")
        k = 5
        for i in range(k):
            part = g[i * len(g) // k:(i + 1) * len(g) // k]
            if not part:
                continue
            lo, hi = _f(part[0]["lap_var"]), _f(part[-1]["lap_var"])
            c = _mean([_mean([_f(r[f"cer_{x}"]) for x in FIELDS]) for r in part])
            print(f"{f'{lo:.0f}-{hi:.0f}':<20}{len(part):>4}{c:>10.3f}{100 * _mean([good(r) for r in part]):>14.0f}%")
        print("\nGate 'accept if lap_var >= t' (noise and glare raise lap_var; see README):")
        print(f"{'t':>8}{'accepted':>10}{'good|acc':>10}{'good|rej':>10}")
        for q in (0.1, 0.2, 0.3, 0.4, 0.5):
            t = _f(g[int(q * len(g))]["lap_var"])
            acc = [r for r in g if _f(r["lap_var"]) >= t]
            rej = [r for r in g if _f(r["lap_var"]) < t]
            print(f"{t:>8.0f}{100 * len(acc) / len(g):>9.0f}%{100 * _mean([good(r) for r in acc]):>9.0f}%"
                  f"{100 * _mean([good(r) for r in rej]):>9.0f}%")
        no_noise = [r for r in g if "noise" not in r["levels"] and "glare" not in r["levels"]]
        if no_noise:
            print(f"(without noise/glare variants, n={len(no_noise)}: lap_var of name+ID-exact frames "
                  f"median {statistics.median(_f(r['lap_var']) for r in no_noise if good(r)) if any(good(r) for r in no_noise) else float('nan'):.0f}, "
                  f"of failing frames median "
                  f"{statistics.median(_f(r['lap_var']) for r in no_noise if not good(r)) if any(not good(r) for r in no_noise) else float('nan'):.0f})")

    compare_summary(rows)

    print("\nMedian ms per stage (this host CPU, indicative only; D's CLAHE is in legacy):")
    for fe in fes:
        g = [r for r in rows if r["front_end"] == fe]
        print(f"  {fe:<19}" + "  ".join(
            f"{k[:-3]} {statistics.median(_f(r[k]) for r in g):.0f}"
            for k in ("rect_ms", "legacy_ms", "det_ms", "rec_ms", "total_ms")))


def _exact_all(r):
    return _mean([float(_b(r[f"exact_{x}"])) for x in FIELDS])


def _cer_all(r):
    return _mean([_f(r[f"cer_{x}"]) for x in FIELDS])


def _cells(g):
    """'exact % over the six fields / mean CER / ID exact %' for rows g. / 六字段完全匹配率 / 平均 CER / 身份证号完全匹配率。"""
    if not g:
        return f"{'-':>20}"
    return (f"{100 * _mean([_exact_all(r) for r in g]):>5.1f} /{_mean([_cer_all(r) for r in g]):>6.3f} /"
            f"{100 * _mean([float(_b(r['exact_id_number'])) for r in g]):>4.0f}")


def compare_summary(rows):
    """B vs B_layout vs D (CLAHE): overall, by exposure and by measured brightness, and D applied
    only below a brightness threshold.

    B、B_layout 与 D（CLAHE）的比较：总体、按曝光与按实测亮度分组，以及仅在亮度低于阈值时使用 D。
    """
    by = {}
    for r in rows:
        by.setdefault(r["front_end"], {})[r["variant"]] = r
    fes = [fe for fe in ("B_rectified", "B_layout", "D_clahe") if fe in by]
    if len(fes) < 2:
        return
    variants = list(by["B_rectified"])
    print("\nExact match per field, % of variants (B vs B_layout vs D):")
    print(f"{'front end':<14}" + "".join(f"{SHORT[f]:>7}" for f in FIELDS) +
          f"{'all%':>7}{'CER':>7}{'lines':>7}{'rec in':>7}{'rec ms':>8}")
    for fe in fes:
        g = [by[fe][v] for v in variants]
        print(f"{fe:<14}" + "".join(f"{100 * _mean([float(_b(r[f'exact_{x}'])) for r in g]):>7.1f}" for x in FIELDS)
              + f"{100 * _mean([_exact_all(r) for r in g]):>7.1f}{_mean([_cer_all(r) for r in g]):>7.3f}"
              + f"{_mean([_f(r['n_lines']) for r in g]):>7.1f}{_mean([_f(r['n_rec']) for r in g]):>7.1f}"
              + f"{statistics.median(_f(r['rec_ms']) for r in g):>8.0f}")
    if "B_layout" in by:
        rect = [v for v in variants if _b(by["B_rectified"][v]["rect_found"])]
        dropped = [_f(by["B_rectified"][v]["n_lines"]) - _f(by["B_layout"][v]["n_lines"]) for v in rect]
        worse = [v for v in rect if any(_f(by["B_layout"][v][f"cer_{x}"]) > _f(by["B_rectified"][v][f"cer_{x}"]) for x in FIELDS)]
        better = [v for v in rect if any(_f(by["B_layout"][v][f"cer_{x}"]) < _f(by["B_rectified"][v][f"cer_{x}"]) for x in FIELDS)]
        print(f"B_layout on {len(rect)} rectified variants: {_mean(dropped):.2f} lines dropped on average "
              f"(max {max(dropped, default=0):.0f}); a field got worse on {len(worse)}, better on {len(better)}; "
              f"of those worse, {sum(_b(by['B_rectified'][v]['rect_ok']) for v in worse)} had a correct quad")

    if "D_clahe" not in by:
        return
    print("\nB vs D by exposure. Cells: exact % over six fields / mean CER / ID exact %")

    def bucket(r):
        gain = _f(r["gain"])
        lvl = next((x.split(":")[1] for x in r["levels"].split(";") if x.startswith("exposure:")), None)
        if lvl is None:
            return "no exposure change" if gain == 1.0 else "other"
        return f"{'dark' if gain < 1 else 'bright'} level {lvl}"

    names = ["no exposure change"] + [f"dark level {k}" for k in "123"] + [f"bright level {k}" for k in "123"]
    print(f"{'bucket':<20}{'n':>4}{'B':>22}{'D':>22}")
    for name in names:
        vs = [v for v in variants if bucket(by["B_rectified"][v]) == name]
        print(f"{name:<20}{len(vs):>4}{_cells([by['B_rectified'][v] for v in vs]):>22}"
              f"{_cells([by['D_clahe'][v] for v in vs]):>22}")
    print(f"{'all':<20}{len(variants):>4}{_cells([by['B_rectified'][v] for v in variants]):>22}"
          f"{_cells([by['D_clahe'][v] for v in variants]):>22}")

    print("\nB vs D by mean grey level of the image read (the gate rejects below 50):")
    print(f"{'mean grey':<20}{'n':>4}{'B':>22}{'D':>22}")
    for lo, hi in ((0, 50), (50, 80), (80, 110), (110, 140), (140, 170), (170, 256)):
        vs = [v for v in variants if lo <= _f(by["B_rectified"][v]["mean_lum"]) < hi]
        print(f"{f'{lo}-{hi}':<20}{len(vs):>4}{_cells([by['B_rectified'][v] for v in vs]):>22}"
              f"{_cells([by['D_clahe'][v] for v in vs]):>22}")

    print("\nD only when the mean grey level is below t, else B (variants the gate accepts, grey >= 50):")
    accepted = [v for v in variants if _f(by["B_rectified"][v]["mean_lum"]) >= 50]
    print(f"{'t':>5}{'n<t':>5}{'all':>22}{'below t':>22}{'B below t':>22}")
    for t in (70, 90, 110, 130):
        pick = {v: by["D_clahe"][v] if _f(by["B_rectified"][v]["mean_lum"]) < t else by["B_rectified"][v]
                for v in accepted}
        low = [v for v in accepted if _f(by["B_rectified"][v]["mean_lum"]) < t]
        print(f"{t:>5}{len(low):>5}{_cells(list(pick.values())):>22}{_cells([pick[v] for v in low]):>22}"
              f"{_cells([by['B_rectified'][v] for v in low]):>22}")
    print(f"{'B':>5}{'':>5}{_cells([by['B_rectified'][v] for v in accepted]):>22}")


def rectifier_sweep(args):
    """Rectification success only (no OCR) for a small grid of rectifier parameters.

    只评估矫正成功率（不跑 OCR），在一个小参数网格上扫描。
    """
    var_dir = os.path.join(pl.EVAL_DIR, "variants")
    with open(os.path.join(var_dir, "variants.csv")) as f:
        variants = list(csv.DictReader(f))
    frames = [(cv2.imread(os.path.join(var_dir, v["variant"])),
               np.array([float(x) for x in v["quad"].split()], np.float32).reshape(4, 2), v)
              for v in variants]
    grid = dict(hull=(False, True), work_long_side=(480, 640, 960),
                canny=((30, 90), (50, 150), (75, 200)), dilate_iter=(1, 2), approx_eps=(0.02, 0.04))
    print(f"{'hull':>5}{'work':>5}{'canny':>10}{'dil':>4}{'eps':>6}{'ok%':>6}{'found%':>7}"
          f"{'plain':>7}{'noisy':>7}{'tilt3':>7}{'ms':>6}")
    for hull, ws, (lo, hi), di, eps in itertools.product(*grid.values()):
        p = dict(hull=hull, work_long_side=ws, canny_lo=lo, canny_hi=hi, dilate_iter=di,
                 approx_eps=eps)
        ok, t, found = [], 0.0, 0
        for frame, truth, v in frames:
            t0 = time.perf_counter()
            q = pl.find_card_quad(frame, p)
            t += time.perf_counter() - t0
            ok.append((quad_error(q, truth) < RECT_OK if q is not None else False, v))
            found += q is not None
        pct = lambda sel: 100 * _mean([o for o, v in ok if sel(v)])  # noqa: E731
        print(f"{'y' if hull else 'n':>5}{ws:>5}{f'{lo}/{hi}':>10}{di:>4}{eps:>6}{pct(lambda v: True):>6.0f}"
              f"{100 * found / len(frames):>7.0f}"
              f"{pct(lambda v: v['bg'] == 'plain'):>7.0f}{pct(lambda v: v['bg'] == 'noisy'):>7.0f}"
              f"{pct(lambda v: 'tilt:3' in v['levels']):>7.0f}{1e3 * t / len(frames):>6.1f}")


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--summary-only", action="store_true", help="print the summary of results.csv")
    ap.add_argument("--rectifier-sweep", action="store_true", help="rectifier parameter grid, no OCR")
    ap.add_argument("--selftest", action="store_true")
    ap.add_argument("--limit", type=int, default=0, help="only the first N variants")
    ap.add_argument("--threads", type=int, default=4, help="ONNX Runtime intra-op threads")
    ap.add_argument("--det-limit-side-len", type=float, default=960)
    ap.add_argument("--det-limit-type", default="max")
    args = ap.parse_args()
    if args.selftest:
        selftest()
    elif args.rectifier_sweep:
        rectifier_sweep(args)
    else:
        if not args.summary_only:
            run(args)
        summary(args)


if __name__ == "__main__":
    main()
