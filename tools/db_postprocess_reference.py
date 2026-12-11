# Copyright (c) 2020 PaddlePaddle Authors. All Rights Reserved.
# Copyright (c) 2026 996Worker
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#     http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
"""Reference output of PaddleOCR's DB post-processing on synthetic probability maps.

The class DBPostProcess below is copied from PaddleOCR v3.8.0
ppocr/postprocess/db_postprocess.py
(https://github.com/PaddlePaddle/PaddleOCR/blob/v3.8.0/ppocr/postprocess/db_postprocess.py),
which credits https://github.com/WenmuZhou/DBNet.pytorch. Changes: only the methods used for
box_type="quad" and score_mode="fast" are kept, the paddle import is removed, and __call__ takes a
NumPy map directly. The method bodies are unchanged.

The maps are synthetic: rotated rectangles and ellipses with soft edges and noise, drawn with a
fixed random seed. No image of any kind is involved. The output, written to
idcard-ppocr/src/test/resources/db-postprocess/, is what DbPostProcessEquivalenceTest compares the
Kotlin port against.

Run it in a throwaway container (it needs numpy, opencv-python-headless 4.x, pyclipper, shapely):

    podman run --rm -v "$PWD":/repo:Z -w /repo docker.io/library/python:3.13-slim sh -c \
      'pip install -q numpy "opencv-python-headless<5" pyclipper shapely && \
       python -I tools/db_postprocess_reference.py idcard-ppocr/src/test/resources/db-postprocess'

在合成概率图上运行 PaddleOCR 的 DB 后处理，生成参考输出。

下面的 DBPostProcess 类复制自 PaddleOCR v3.8.0 ppocr/postprocess/db_postprocess.py（该文件注明参考了
https://github.com/WenmuZhou/DBNet.pytorch）。改动：只保留 box_type="quad"、score_mode="fast" 所用的
方法，删除 paddle 导入，__call__ 直接接收 NumPy 概率图。各方法的实现未改动。

概率图是合成的：用固定随机种子绘制的带柔和边缘和噪声的旋转矩形与椭圆，不涉及任何图像。输出写入
idcard-ppocr/src/test/resources/db-postprocess/，DbPostProcessEquivalenceTest 用它检验 Kotlin 移植。
"""

import json
import os
import sys

import cv2
import numpy as np
import pyclipper
from shapely.geometry import Polygon


class DBPostProcess(object):
    """
    The post process for Differentiable Binarization (DB).
    """

    def __init__(
        self,
        thresh=0.3,
        box_thresh=0.7,
        max_candidates=1000,
        unclip_ratio=2.0,
        use_dilation=False,
        score_mode="fast",
        box_type="quad",
        **kwargs,
    ):
        self.thresh = thresh
        self.box_thresh = box_thresh
        self.max_candidates = max_candidates
        self.unclip_ratio = unclip_ratio
        self.min_size = 3
        self.score_mode = score_mode
        self.box_type = box_type
        assert score_mode in [
            "slow",
            "fast",
        ], "Score mode must be in [slow, fast] but got: {}".format(score_mode)

        self.dilation_kernel = None if not use_dilation else np.array([[1, 1], [1, 1]])

    def boxes_from_bitmap(self, pred, _bitmap, dest_width, dest_height):
        """
        _bitmap: single map with shape (1, H, W),
                whose values are binarized as {0, 1}
        """

        bitmap = _bitmap
        height, width = bitmap.shape

        outs = cv2.findContours(
            (bitmap * 255).astype(np.uint8), cv2.RETR_LIST, cv2.CHAIN_APPROX_SIMPLE
        )
        if len(outs) == 3:
            img, contours, _ = outs[0], outs[1], outs[2]
        elif len(outs) == 2:
            contours, _ = outs[0], outs[1]

        num_contours = min(len(contours), self.max_candidates)

        boxes = []
        scores = []
        for index in range(num_contours):
            contour = contours[index]
            points, sside = self.get_mini_boxes(contour)
            if sside < self.min_size:
                continue
            points = np.array(points)
            if self.score_mode == "fast":
                score = self.box_score_fast(pred, points.reshape(-1, 2))
            else:
                score = self.box_score_slow(pred, contour)
            if self.box_thresh > score:
                continue

            box = self.unclip(points, self.unclip_ratio)
            if len(box) > 1:
                continue
            box = np.array(box).reshape(-1, 1, 2)
            box, sside = self.get_mini_boxes(box)
            if sside < self.min_size + 2:
                continue
            box = np.array(box)

            box[:, 0] = np.clip(np.round(box[:, 0] / width * dest_width), 0, dest_width)
            box[:, 1] = np.clip(
                np.round(box[:, 1] / height * dest_height), 0, dest_height
            )
            boxes.append(box.astype("int32"))
            scores.append(score)
        return np.array(boxes, dtype="int32"), scores

    def unclip(self, box, unclip_ratio):
        poly = Polygon(box)
        distance = poly.area * unclip_ratio / poly.length
        offset = pyclipper.PyclipperOffset()
        offset.AddPath(box, pyclipper.JT_ROUND, pyclipper.ET_CLOSEDPOLYGON)
        expanded = offset.Execute(distance)
        return expanded

    def get_mini_boxes(self, contour):
        bounding_box = cv2.minAreaRect(contour)
        points = sorted(list(cv2.boxPoints(bounding_box)), key=lambda x: x[0])

        index_1, index_2, index_3, index_4 = 0, 1, 2, 3
        if points[1][1] > points[0][1]:
            index_1 = 0
            index_4 = 1
        else:
            index_1 = 1
            index_4 = 0
        if points[3][1] > points[2][1]:
            index_2 = 2
            index_3 = 3
        else:
            index_2 = 3
            index_3 = 2

        box = [points[index_1], points[index_2], points[index_3], points[index_4]]
        return box, min(bounding_box[1])

    def box_score_fast(self, bitmap, _box):
        """
        box_score_fast: use bbox mean score as the mean score
        """
        h, w = bitmap.shape[:2]
        box = _box.copy()
        xmin = np.clip(np.floor(box[:, 0].min()).astype("int32"), 0, w - 1)
        xmax = np.clip(np.ceil(box[:, 0].max()).astype("int32"), 0, w - 1)
        ymin = np.clip(np.floor(box[:, 1].min()).astype("int32"), 0, h - 1)
        ymax = np.clip(np.ceil(box[:, 1].max()).astype("int32"), 0, h - 1)

        mask = np.zeros((ymax - ymin + 1, xmax - xmin + 1), dtype=np.uint8)
        box[:, 0] = box[:, 0] - xmin
        box[:, 1] = box[:, 1] - ymin
        cv2.fillPoly(mask, box.reshape(1, -1, 2).astype("int32"), 1)
        return cv2.mean(bitmap[ymin : ymax + 1, xmin : xmax + 1], mask)[0]

    def __call__(self, pred, src_h, src_w):
        # Changed: one H x W map instead of outs_dict["maps"] and shape_list.
        # 改动：直接接收一张 H x W 概率图，而不是 outs_dict["maps"] 和 shape_list。
        segmentation = pred > self.thresh
        return self.boxes_from_bitmap(pred, segmentation, src_w, src_h)


# --- Synthetic maps (not from PaddleOCR) ------------------------------------------------------
# --- 合成概率图（并非来自 PaddleOCR）-------------------------------------------------------------


def draw_map(rng, height, width, shapes):
    """Draws soft-edged shapes with noise; returns uint8 levels (probability = level / 255).

    The noise is added only around the shapes, so the background stays 0 and the PNG small.

    绘制带噪声的柔和边缘图形；返回 uint8 灰度级（概率 = 灰度级 / 255）。噪声只加在图形周围，
    因此背景保持为 0，PNG 也较小。
    """
    canvas = np.zeros((height, width), np.float32)
    for kind, cx, cy, w, h, angle, peak in shapes:
        layer = np.zeros_like(canvas)
        if kind == "rect":
            corners = cv2.boxPoints(((cx, cy), (w, h), angle))
            cv2.fillPoly(layer, [np.round(corners).astype(np.int32)], float(peak))
        else:
            cv2.ellipse(layer, ((cx, cy), (w, h), angle), float(peak), -1)
        canvas = np.maximum(canvas, layer)
    canvas = cv2.GaussianBlur(canvas, (5, 5), 0)
    near = cv2.dilate((canvas > 0.02).astype(np.uint8), np.ones((5, 5), np.uint8)) > 0
    noise = rng.normal(0.0, 0.04, canvas.shape).astype(np.float32)
    canvas[near] += noise[near]
    return np.clip(np.round(canvas * 255.0), 0, 255).astype(np.uint8)


def text_rows(rng, height, width, pitch, max_angle, min_h, max_h):
    """Non-overlapping, text-line-like rectangles: one to three per row.

    互不重叠、类似文本行的矩形：每行一到三个。
    """
    shapes = []
    y = pitch / 2.0
    while y < height:
        x = float(rng.uniform(-30, 40))
        while x < width:
            w = float(rng.uniform(50, 380))
            h = float(rng.uniform(min_h, max_h))
            angle = float(rng.uniform(-max_angle, max_angle))
            peak = float(rng.uniform(0.75, 0.97))
            shapes.append(("rect", x + w / 2.0, y, w, h, angle, peak))
            x += w + float(rng.uniform(40, 200))
        y += pitch
    return shapes


def rotated_cells(rng, height, width, cell):
    """One shape per cell, rotated by up to 60 degrees; some are ellipses.

    每个格子一个图形，最多旋转 60 度；部分为椭圆。
    """
    shapes = []
    for cy in np.arange(cell / 2.0, height, cell):
        for cx in np.arange(cell / 2.0, width, cell):
            kind = "ellipse" if rng.uniform() < 0.25 else "rect"
            w = float(rng.uniform(cell * 0.35, cell * 0.65))
            h = float(rng.uniform(14, 34))
            angle = float(rng.uniform(-60, 60))
            peak = float(rng.uniform(0.7, 0.97))
            shapes.append((kind, float(cx), float(cy), w, h, angle, peak))
    return shapes


def main(out_dir):
    os.makedirs(out_dir, exist_ok=True)
    rng = np.random.default_rng(20261211)
    cases = []
    # (name, map height, map width, destination height, destination width, shapes)
    # （名称，概率图高，概率图宽，目标高，目标宽，图形）
    # Card-like: the detector input of a rectified 856 x 540 card, near-horizontal lines; some
    # lines run over the left or right border.
    # 类似卡片：矫正后 856 x 540 卡片对应的检测输入，近似水平的行；部分行越过左右边界。
    shapes_a = text_rows(rng, 544, 864, 60, 3, 18, 40)
    shapes_a += [
        ("rect", 430.0, 530.0, 300.0, 22.0, 0.0, 0.5),  # below box_thresh / 低于 box_thresh
        ("rect", 20.0, 6.0, 2.0, 2.0, 0.0, 0.9),  # below min_size / 小于 min_size
    ]
    cases.append(("card_like", 544, 864, 540, 856, shapes_a))
    # Rotated lines and blobs, scaled up 2x to the destination.
    # 旋转的行和团块，放大 2 倍到目标尺寸。
    cases.append(("rotated_blobs", 640, 640, 1280, 1280, rotated_cells(rng, 640, 640, 160)))
    # Thinner lines on a map scaled down to the destination.
    # 较细的行，概率图缩小到目标尺寸。
    cases.append(("small_lines", 320, 480, 300, 450, text_rows(rng, 320, 480, 40, 8, 14, 22)))

    post = DBPostProcess(thresh=0.3, box_thresh=0.6, max_candidates=1000, unclip_ratio=1.5)
    index = []
    for name, h, w, dest_h, dest_w, shapes in cases:
        levels = draw_map(rng, h, w, shapes)
        cv2.imwrite(os.path.join(out_dir, name + ".png"), levels)
        pred = levels.astype(np.float32) / np.float32(255.0)
        boxes, scores = post(pred, dest_h, dest_w)
        index.append(
            {
                "map": name + ".png",
                "destWidth": dest_w,
                "destHeight": dest_h,
                "boxes": [b.tolist() for b in boxes],
                "scores": [float(s) for s in scores],
            }
        )
    meta = {
        "generator": "tools/db_postprocess_reference.py",
        "opencv": cv2.__version__,
        "numpy": np.__version__,
        "pyclipper": pyclipper.__version__,
        "cases": index,
    }
    with open(os.path.join(out_dir, "expected.json"), "w", encoding="utf-8") as f:
        json.dump(meta, f, indent=1)
        f.write("\n")


if __name__ == "__main__":
    main(sys.argv[1])
