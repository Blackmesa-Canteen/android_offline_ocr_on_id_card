"""Reference PP-OCRv5 pipeline, card rectifier, legacy preprocessing, CLAHE and the front ends.

参考 PP-OCRv5 流水线、卡片矫正、旧版预处理、CLAHE 以及各前端。

The OCR part follows PaddleOCR v3.8.0 (tools/infer + ppocr/) call by call; each function names
its source. Nothing here writes recognised text anywhere.
OCR 部分逐个调用地遵循 PaddleOCR v3.8.0（tools/infer 与 ppocr/）；每个函数都注明来源。
这里的代码不会把识别出的文字写到任何地方。
"""

from __future__ import annotations

import hashlib
import math
import os
import time
import urllib.request

import cv2
import numpy as np
import onnxruntime as ort

# Pinned model files: same URLs and SHA-256 as docs/development.md.
# 固定版本的模型文件：URL 与 SHA-256 与 docs/development.md 一致。
MODELS = {
    "det.onnx": (
        "https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_det_onnx/resolve/"
        "e6f4fa85f00e168c862bc462aebca69eef9b3d3d/inference.onnx",
        "a431985659dc921974177a95adcfbb90fd9e51989a5e04d70d0b75f597b6e61d",
    ),
    "rec.onnx": (
        "https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_rec_onnx/resolve/"
        "ed152b8b495f84de93cda5709d768548a9127622/inference.onnx",
        "da72dc72ca4dc220df0dfde68c1dedc31c58d3e76a25871122e5056227d50092",
    ),
    "ppocrv5_dict.txt": (
        "https://raw.githubusercontent.com/PaddlePaddle/PaddleOCR/v3.8.0/"
        "ppocr/utils/dict/ppocrv5_dict.txt",
        "d1979e9f794c464c0d2e0b70a7fe14dd978e9dc644c0e71f14158cdf8342af1b",
    ),
}

EVAL_DIR = os.environ.get("EVAL_DIR", "/data")
MODEL_DIR = os.path.join(EVAL_DIR, "models")

# ID-1 card (ISO/IEC 7810) rectified to 10 px/mm.
# ID-1 卡（ISO/IEC 7810）按 10 像素/毫米矫正。
CARD_W, CARD_H = 856, 540


def _sha256(path: str) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def fetch_models(model_dir: str = MODEL_DIR) -> None:
    """Download missing model files and verify every file's SHA-256; stop on any mismatch.

    下载缺失的模型文件并校验每个文件的 SHA-256；任何不一致都立即停止。
    """
    os.makedirs(model_dir, exist_ok=True)
    for name, (url, want) in MODELS.items():
        path = os.path.join(model_dir, name)
        if not os.path.exists(path):
            tmp = path + ".part"
            print(f"downloading {name}")
            with urllib.request.urlopen(url, timeout=120) as r, open(tmp, "wb") as f:
                while chunk := r.read(1 << 20):
                    f.write(chunk)
            got = _sha256(tmp)
            if got != want:
                os.remove(tmp)
                raise SystemExit(f"SHA-256 mismatch for {name}: got {got}, want {want}. Stopping.")
            os.replace(tmp, path)
        got = _sha256(path)
        if got != want:
            raise SystemExit(f"SHA-256 mismatch for {name}: got {got}, want {want}. Stopping.")
    print("models verified (SHA-256 ok)")


def _session(path: str, threads: int) -> ort.InferenceSession:
    so = ort.SessionOptions()
    so.intra_op_num_threads = threads
    so.inter_op_num_threads = 1
    so.log_severity_level = 3
    return ort.InferenceSession(path, so, providers=["CPUExecutionProvider"])


# ---------------------------------------------------------------------------------------------
# Detection / 检测
# ---------------------------------------------------------------------------------------------

def det_resize(img, limit_side_len=960, limit_type="max", max_side_limit=4000):
    """ppocr/data/imaug/operators.py DetResizeForTest.resize_image_type0 (with image_padding).

    对应 DetResizeForTest.resize_image_type0（含 image_padding）。
    """
    src_h, src_w = img.shape[:2]
    if src_h + src_w < 64:
        pad = np.zeros((max(32, src_h), max(32, src_w), 3), np.uint8)
        pad[:src_h, :src_w] = img
        img = pad
    h, w = img.shape[:2]
    if limit_type == "max":
        ratio = float(limit_side_len) / max(h, w) if max(h, w) > limit_side_len else 1.0
    elif limit_type == "min":
        ratio = float(limit_side_len) / min(h, w) if min(h, w) < limit_side_len else 1.0
    elif limit_type == "resize_long":
        ratio = float(limit_side_len) / max(h, w)
    else:
        raise ValueError(limit_type)
    resize_h, resize_w = int(h * ratio), int(w * ratio)
    if max(resize_h, resize_w) > max_side_limit:
        ratio = float(max_side_limit) / max(resize_h, resize_w)
        resize_h, resize_w = int(resize_h * ratio), int(resize_w * ratio)
    resize_h = max(int(round(resize_h / 32) * 32), 32)
    resize_w = max(int(round(resize_w / 32) * 32), 32)
    img = cv2.resize(img, (int(resize_w), int(resize_h)))
    # shape_list = [src_h, src_w, ratio_h, ratio_w] as in DetResizeForTest.__call__
    # 与 DetResizeForTest.__call__ 相同的 shape_list
    return img, (src_h, src_w)


_DET_SCALE = np.float32(1.0 / 255.0)
_DET_MEAN = np.array([0.485, 0.456, 0.406], np.float32).reshape(1, 1, 3)
_DET_STD = np.array([0.229, 0.224, 0.225], np.float32).reshape(1, 1, 3)


def det_normalize(img):
    """operators.py NormalizeImage(order='hwc') + ToCHWImage, applied to the BGR image as PaddleOCR does.

    operators.py 中的 NormalizeImage(order='hwc') 与 ToCHWImage；与 PaddleOCR 一样直接作用于 BGR 图像。
    """
    x = (img.astype("float32") * _DET_SCALE - _DET_MEAN) / _DET_STD
    return x.transpose((2, 0, 1))[np.newaxis].copy()


def get_mini_boxes(contour):
    """ppocr/postprocess/db_postprocess.py DBPostProcess.get_mini_boxes."""
    bounding_box = cv2.minAreaRect(contour)
    points = sorted(list(cv2.boxPoints(bounding_box)), key=lambda x: x[0])
    if points[1][1] > points[0][1]:
        index_1, index_4 = 0, 1
    else:
        index_1, index_4 = 1, 0
    if points[3][1] > points[2][1]:
        index_2, index_3 = 2, 3
    else:
        index_2, index_3 = 3, 2
    box = [points[index_1], points[index_2], points[index_3], points[index_4]]
    return box, min(bounding_box[1])


def box_score_fast(bitmap, _box):
    """db_postprocess.py DBPostProcess.box_score_fast."""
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


def unclip_rect(box, unclip_ratio):
    """db_postprocess.py DBPostProcess.unclip for a 4-point min-area box, without pyclipper.

    PaddleOCR offsets the box by D = area * r / perimeter (DBNet eq. 10) with a round join and
    then takes the min-area rectangle again. For a rectangle that equals the rectangle grown by
    D on every side; pyclipper's integer coordinates are mirrored by truncating the input. This
    is the same shortcut the Android port uses (docs/architecture.md).
    对最小外接矩形框执行 unclip，不依赖 pyclipper。PaddleOCR 以 D = 面积 * r / 周长（DBNet 式 10）
    做圆角外扩，然后再取最小外接矩形；对矩形而言，这等于四边各向外扩 D。输入截断为整数以模拟
    pyclipper 的整数坐标。Android 移植使用同样的简化（docs/architecture.md）。
    """
    pts = np.trunc(np.asarray(box, np.float64)).astype(np.float32)
    area = abs(cv2.contourArea(pts))
    length = cv2.arcLength(pts, True)
    if length == 0:
        return None
    distance = area * unclip_ratio / length
    (cx, cy), (w, h), angle = cv2.minAreaRect(pts)
    return cv2.boxPoints(((cx, cy), (w + 2 * distance, h + 2 * distance), angle))


def boxes_from_bitmap(pred, bitmap, dest_width, dest_height, box_thresh=0.6,
                      unclip_ratio=1.5, max_candidates=1000, min_size=3):
    """db_postprocess.py DBPostProcess.boxes_from_bitmap (box_type='quad', score_mode='fast').

    对应 DBPostProcess.boxes_from_bitmap（box_type='quad'，score_mode='fast'）。
    """
    height, width = bitmap.shape
    contours, _ = cv2.findContours((bitmap * 255).astype(np.uint8), cv2.RETR_LIST,
                                   cv2.CHAIN_APPROX_SIMPLE)
    boxes, scores = [], []
    for contour in contours[:max_candidates]:
        points, sside = get_mini_boxes(contour)
        if sside < min_size:
            continue
        points = np.array(points)
        score = box_score_fast(pred, points.reshape(-1, 2))
        if box_thresh > score:
            continue
        box = unclip_rect(points, unclip_ratio)
        if box is None:
            continue
        box, sside = get_mini_boxes(box.reshape(-1, 1, 2))
        if sside < min_size + 2:
            continue
        box = np.array(box)
        box[:, 0] = np.clip(np.round(box[:, 0] / width * dest_width), 0, dest_width)
        box[:, 1] = np.clip(np.round(box[:, 1] / height * dest_height), 0, dest_height)
        boxes.append(box.astype("int32"))
        scores.append(score)
    return boxes, scores


def order_points_clockwise(pts):
    """tools/infer/predict_det.py TextDetector.order_points_clockwise."""
    rect = np.zeros((4, 2), dtype="float32")
    s = pts.sum(axis=1)
    rect[0] = pts[np.argmin(s)]
    rect[2] = pts[np.argmax(s)]
    tmp = np.delete(pts, (np.argmin(s), np.argmax(s)), axis=0)
    diff = np.diff(np.array(tmp), axis=1)
    rect[1] = tmp[np.argmin(diff)]
    rect[3] = tmp[np.argmax(diff)]
    return rect


def filter_tag_det_res(dt_boxes, image_shape):
    """predict_det.py TextDetector.filter_tag_det_res (+ clip_det_res)."""
    img_height, img_width = image_shape[0:2]
    out = []
    for box in dt_boxes:
        box = order_points_clockwise(np.array(box))
        for p in range(box.shape[0]):
            box[p, 0] = int(min(max(box[p, 0], 0), img_width - 1))
            box[p, 1] = int(min(max(box[p, 1], 0), img_height - 1))
        rect_width = int(np.linalg.norm(box[0] - box[1]))
        rect_height = int(np.linalg.norm(box[0] - box[3]))
        if rect_width <= 3 or rect_height <= 3:
            continue
        out.append(box)
    return out


def sorted_boxes(dt_boxes):
    """tools/infer/predict_system.py sorted_boxes: top to bottom, then left to right.

    自上而下、再自左向右排序。
    """
    _boxes = list(sorted(dt_boxes, key=lambda x: (x[0][1], x[0][0])))
    for i in range(len(_boxes) - 1):
        for j in range(i, -1, -1):
            if abs(_boxes[j + 1][0][1] - _boxes[j][0][1]) < 10 and (
                _boxes[j + 1][0][0] < _boxes[j][0][0]
            ):
                _boxes[j], _boxes[j + 1] = _boxes[j + 1], _boxes[j]
            else:
                break
    return _boxes


def get_rotate_crop_image(img, points):
    """tools/infer/utility.py get_rotate_crop_image (INTER_CUBIC, BORDER_REPLICATE)."""
    assert len(points) == 4, "shape of points must be 4*2"
    img_crop_width = int(max(np.linalg.norm(points[0] - points[1]),
                             np.linalg.norm(points[2] - points[3])))
    img_crop_height = int(max(np.linalg.norm(points[0] - points[3]),
                              np.linalg.norm(points[1] - points[2])))
    pts_std = np.float32([[0, 0], [img_crop_width, 0], [img_crop_width, img_crop_height],
                          [0, img_crop_height]])
    M = cv2.getPerspectiveTransform(points, pts_std)
    dst_img = cv2.warpPerspective(img, M, (img_crop_width, img_crop_height),
                                  borderMode=cv2.BORDER_REPLICATE, flags=cv2.INTER_CUBIC)
    if dst_img.shape[0] * 1.0 / dst_img.shape[1] >= 1.5:
        dst_img = np.rot90(dst_img)
    return dst_img


# ---------------------------------------------------------------------------------------------
# Recognition / 识别
# ---------------------------------------------------------------------------------------------

def load_dict(path):
    """ppocr/postprocess/rec_postprocess.py BaseRecLabelDecode + CTCLabelDecode.add_special_char:
    'blank' at index 0, the dictionary, then ' ' (use_space_char=True).

    索引 0 为 'blank'，随后是字典，最后追加 ' '（use_space_char=True）。
    """
    chars = []
    with open(path, "rb") as fin:
        for line in fin.readlines():
            chars.append(line.decode("utf-8").strip("\n").strip("\r\n"))
    chars.append(" ")
    return ["blank"] + chars


def rec_resize_norm(img, max_wh_ratio, img_h=48):
    """tools/infer/predict_rec.py TextRecognizer.resize_norm_img (SVTR_LCNet branch, dynamic width).

    动态宽度：高 48，宽 = 48 * 批次内最大宽高比，右侧补零。
    """
    img_w = int(img_h * max_wh_ratio)
    h, w = img.shape[:2]
    ratio = w / float(h)
    resized_w = img_w if math.ceil(img_h * ratio) > img_w else int(math.ceil(img_h * ratio))
    resized = cv2.resize(img, (resized_w, img_h)).astype("float32")
    resized = resized.transpose((2, 0, 1)) / 255
    resized -= 0.5
    resized /= 0.5
    padding_im = np.zeros((3, img_h, img_w), dtype=np.float32)
    padding_im[:, :, 0:resized_w] = resized
    return padding_im


def ctc_decode(preds, character):
    """rec_postprocess.py CTCLabelDecode.__call__ + BaseRecLabelDecode.decode:
    greedy argmax, remove repeats, drop blank (0), score = mean max-probability.

    贪心 argmax，去重，去掉 blank（0），置信度为最大概率的均值。
    """
    preds_idx = preds.argmax(axis=2)
    preds_prob = preds.max(axis=2)
    out = []
    for b in range(len(preds_idx)):
        idx = preds_idx[b]
        selection = np.ones(len(idx), dtype=bool)
        selection[1:] = idx[1:] != idx[:-1]
        selection &= idx != 0
        text = "".join(character[i] for i in idx[selection])
        conf = preds_prob[b][selection]
        out.append((text, float(np.mean(conf)) if len(conf) else 0.0))
    return out


class PPOCRv5:
    """TextSystem from tools/infer/predict_system.py without the angle classifier.

    tools/infer/predict_system.py 中的 TextSystem，不含方向分类器。
    """

    def __init__(self, model_dir=MODEL_DIR, threads=4, det_limit_side_len=960,
                 det_limit_type="max", det_db_thresh=0.3, det_db_box_thresh=0.6,
                 det_db_unclip_ratio=1.5, rec_batch_num=6, drop_score=0.5):
        # Defaults are tools/infer/utility.py init_args() in v3.8.0.
        # 默认值取自 v3.8.0 的 tools/infer/utility.py init_args()。
        self.det = _session(os.path.join(model_dir, "det.onnx"), threads)
        self.rec = _session(os.path.join(model_dir, "rec.onnx"), threads)
        self.det_in = self.det.get_inputs()[0].name
        self.rec_in = self.rec.get_inputs()[0].name
        self.character = load_dict(os.path.join(model_dir, "ppocrv5_dict.txt"))
        self.limit_side_len, self.limit_type = det_limit_side_len, det_limit_type
        self.thresh, self.box_thresh = det_db_thresh, det_db_box_thresh
        self.unclip_ratio = det_db_unclip_ratio
        self.rec_batch_num, self.drop_score = rec_batch_num, drop_score

    def detect(self, img):
        """predict_det.py TextDetector.predict + DBPostProcess.__call__ (use_dilation=False)."""
        resized, (src_h, src_w) = det_resize(img, self.limit_side_len, self.limit_type)
        pred = self.det.run(None, {self.det_in: det_normalize(resized)})[0][:, 0, :, :]
        bitmap = pred[0] > self.thresh
        boxes, _ = boxes_from_bitmap(pred[0], bitmap, src_w, src_h, self.box_thresh,
                                     self.unclip_ratio)
        return filter_tag_det_res(boxes, img.shape)

    def recognize(self, img_list):
        """predict_rec.py TextRecognizer.__call__: sort by aspect ratio, batches of rec_batch_num."""
        n = len(img_list)
        width_list = [im.shape[1] / float(im.shape[0]) for im in img_list]
        indices = np.argsort(np.array(width_list))
        rec_res = [("", 0.0)] * n
        for beg in range(0, n, self.rec_batch_num):
            end = min(n, beg + self.rec_batch_num)
            max_wh_ratio = 320 / 48
            for ino in range(beg, end):
                h, w = img_list[indices[ino]].shape[0:2]
                max_wh_ratio = max(max_wh_ratio, w * 1.0 / h)
            batch = np.stack([rec_resize_norm(img_list[indices[ino]], max_wh_ratio)
                              for ino in range(beg, end)])
            preds = self.rec.run(None, {self.rec_in: batch})[0]
            for k, res in enumerate(ctc_decode(preds, self.character)):
                rec_res[indices[beg + k]] = res
        return rec_res

    def __call__(self, img, box_filter=None):
        """Returns ([(box, text, score)], {'det_ms', 'rec_ms', 'n_rec'}) after drop_score filtering.

        With box_filter, only the detected boxes it accepts are recognised; n_rec counts the
        boxes that went to the recogniser.
        返回经过 drop_score 过滤后的 ([(框, 文本, 分数)], 计时)。给定 box_filter 时，只识别它接受的
        检测框；n_rec 为送入识别器的框数。
        """
        t0 = time.perf_counter()
        boxes = sorted_boxes(self.detect(img))
        if box_filter is not None:
            boxes = [b for b in boxes if box_filter(b)]
        t1 = time.perf_counter()
        crops = [get_rotate_crop_image(img, b.copy()) for b in boxes]
        res = self.recognize(crops) if crops else []
        t2 = time.perf_counter()
        lines = [(b, t, s) for b, (t, s) in zip(boxes, res) if s >= self.drop_score]
        return lines, {"det_ms": (t1 - t0) * 1e3, "rec_ms": (t2 - t1) * 1e3, "n_rec": len(boxes)}


# ---------------------------------------------------------------------------------------------
# Card rectifier (front end B) / 卡片矫正（前端 B）
# ---------------------------------------------------------------------------------------------

RECT_DEFAULTS = dict(work_long_side=960, blur=5, canny_lo=50, canny_hi=150, dilate_iter=1,
                     approx_eps=0.02, min_area_frac=0.05, aspect_min=1.25, aspect_max=2.0,
                     hull=True)


def order_quad(pts):
    """Order 4 points as tl, tr, br, bl with the long side as the width.

    将 4 个点排为 左上、右上、右下、左下，长边作为宽。
    """
    pts = np.asarray(pts, np.float32).reshape(4, 2)
    c = pts.mean(axis=0)
    ang = np.arctan2(pts[:, 1] - c[1], pts[:, 0] - c[0])
    pts = pts[np.argsort(ang)]  # clockwise in image coordinates / 图像坐标系下顺时针
    start = int(np.argmin(pts.sum(axis=1)))
    pts = np.roll(pts, -start, axis=0)
    w = np.linalg.norm(pts[0] - pts[1]) + np.linalg.norm(pts[2] - pts[3])
    h = np.linalg.norm(pts[1] - pts[2]) + np.linalg.norm(pts[3] - pts[0])
    if h > w:
        pts = np.roll(pts, -1, axis=0)
    return pts


def quad_aspect(q):
    w = np.linalg.norm(q[0] - q[1]) + np.linalg.norm(q[2] - q[3])
    h = np.linalg.norm(q[1] - q[2]) + np.linalg.norm(q[3] - q[0])
    return w / max(h, 1e-6)


def find_card_quad(img, p=None):
    """grey -> blur -> Canny -> dilate -> findContours -> largest convex quad with ID-1 aspect.

    With hull=True the polygon is fitted to the contour's convex hull, so an outline with a gap
    (light card on a light table) still gives a quad.
    灰度 -> 模糊 -> Canny -> 膨胀 -> 轮廓 -> 符合 ID-1 宽高比的最大凸四边形。
    hull=True 时对轮廓的凸包做多边形拟合，因此有缺口的边缘（浅色卡片放在浅色桌面上）也能得到四边形。
    """
    p = {**RECT_DEFAULTS, **(p or {})}
    h, w = img.shape[:2]
    s = p["work_long_side"] / max(h, w) if p["work_long_side"] else 1.0
    small = cv2.resize(img, (round(w * s), round(h * s)), interpolation=cv2.INTER_AREA) if s < 1 else img
    s = small.shape[1] / w
    grey = cv2.cvtColor(small, cv2.COLOR_BGR2GRAY)
    grey = cv2.GaussianBlur(grey, (p["blur"], p["blur"]), 0)
    edges = cv2.Canny(grey, p["canny_lo"], p["canny_hi"])
    edges = cv2.dilate(edges, cv2.getStructuringElement(cv2.MORPH_RECT, (3, 3)),
                       iterations=p["dilate_iter"])
    contours, _ = cv2.findContours(edges, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    min_area = p["min_area_frac"] * small.shape[0] * small.shape[1]
    # An outline with a gap has a tiny contour area, so rank by hull area when hull=True.
    # 有缺口的边缘轮廓面积很小，因此 hull=True 时按凸包面积排序。
    if p["hull"]:
        contours = [cv2.convexHull(c) for c in contours]
    for c in sorted(contours, key=cv2.contourArea, reverse=True)[:5]:
        if cv2.contourArea(c) < min_area:
            break
        approx = cv2.approxPolyDP(c, p["approx_eps"] * cv2.arcLength(c, True), True)
        if len(approx) != 4 or not cv2.isContourConvex(approx):
            continue
        q = order_quad(approx)
        if p["aspect_min"] <= quad_aspect(q) <= p["aspect_max"]:
            return q / s
    return None


def warp_card(img, quad):
    dst = np.float32([[0, 0], [CARD_W, 0], [CARD_W, CARD_H], [0, CARD_H]])
    M = cv2.getPerspectiveTransform(np.float32(quad), dst)
    return cv2.warpPerspective(img, M, (CARD_W, CARD_H), flags=cv2.INTER_LINEAR,
                               borderMode=cv2.BORDER_REPLICATE)


def laplacian_var(img):
    """Variance of the Laplacian (Pech-Pacheco et al., ICPR 2000) on the grey image.

    灰度图上拉普拉斯算子响应的方差（Pech-Pacheco 等，ICPR 2000）。
    """
    grey = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY) if img.ndim == 3 else img
    return float(cv2.Laplacian(grey, cv2.CV_64F).var())


# ---------------------------------------------------------------------------------------------
# Legacy 0.x preprocessing (front end C) / 0.x 旧版预处理（前端 C）
# ---------------------------------------------------------------------------------------------

def legacy_preprocess(bgr):
    """Port of git a976165:app/src/main/cpp/pipeline.cc, Pipeline::Process_val, lines 254-315.

    The 0.x app first squashed the frame to 420x420 (line 249); that resize is a resolution
    choice, not background removal, so it is not applied here: the input is the rectified card.
    The no-op kernels (GaussianBlur 1x1, medianBlur 1) and the unused bin_and_res are kept so
    the port can be compared line by line.
    移植自 git a976165:app/src/main/cpp/pipeline.cc 的 Pipeline::Process_val 第 254-315 行。
    0.x 应用先把画面压缩到 420x420（第 249 行）；该缩放属于分辨率选择而非去除底纹，因此这里不做，
    输入是矫正后的卡片。保留了无效果的核（GaussianBlur 1x1、medianBlur 1）和未使用的 bin_and_res，
    便于逐行对照。
    """
    grey = cv2.split(bgr)[1].copy()  # green channel / 绿色通道
    grey = cv2.GaussianBlur(grey, (1, 1), 0)
    _, bin_total = cv2.threshold(grey, 0, 255, cv2.THRESH_BINARY | cv2.THRESH_OTSU)
    median_grey = cv2.medianBlur(grey, 1)
    _, bin_img = cv2.threshold(median_grey, 0, 255, cv2.THRESH_BINARY_INV | cv2.THRESH_OTSU)
    blurred = cv2.medianBlur(bin_img, 3)
    opened = cv2.morphologyEx(blurred, cv2.MORPH_OPEN,
                              cv2.getStructuringElement(cv2.MORPH_RECT, (2, 2)))
    text_zone = cv2.dilate(opened, cv2.getStructuringElement(cv2.MORPH_RECT, (5, 5)),
                           iterations=6)
    bin_and_res = cv2.bitwise_not(cv2.bitwise_and(cv2.bitwise_not(bin_total), text_zone))
    del bin_and_res  # computed but unused in the original / 原代码中计算后未使用
    out = cv2.bitwise_and(grey, grey, mask=text_zone)
    _, out = cv2.threshold(out, 100, 255, cv2.THRESH_BINARY)
    out = cv2.bitwise_and(out, text_zone)
    out = cv2.bitwise_xor(out, cv2.bitwise_not(text_zone))
    return cv2.cvtColor(out, cv2.COLOR_GRAY2BGR)


# ---------------------------------------------------------------------------------------------
# Low-light contrast (front end D) / 低光对比度增强（前端 D）
# ---------------------------------------------------------------------------------------------

CLAHE_CLIP, CLAHE_TILES = 2.0, 8


def clahe(bgr, clip=CLAHE_CLIP, tiles=CLAHE_TILES):
    """CLAHE (Zuiderveld, Graphics Gems IV, 1994) on the L channel of CIELAB; a and b unchanged.

    在 CIELAB 的 L 通道上做 CLAHE（Zuiderveld，Graphics Gems IV，1994）；a、b 通道不变。
    """
    lab = cv2.cvtColor(bgr, cv2.COLOR_BGR2LAB)
    l, a, b = cv2.split(lab)
    l = cv2.createCLAHE(clipLimit=clip, tileGridSize=(tiles, tiles)).apply(l)
    return cv2.cvtColor(cv2.merge((l, a, b)), cv2.COLOR_LAB2BGR)


def mean_luminance(img):
    """Mean grey level, as OpenCvQualityGate measures it. / 平均灰度，与 OpenCvQualityGate 的测量一致。"""
    return float(cv2.cvtColor(img, cv2.COLOR_BGR2GRAY).mean())


# ---------------------------------------------------------------------------------------------
# Front ends / 前端
# ---------------------------------------------------------------------------------------------

FRONT_ENDS = ("A_raw", "B_rectified", "C_rectified_legacy", "B_layout", "D_clahe")


def run_front_ends(frame, ocr, rect_params=None):
    """Run A, B, C, B_layout and D on one frame. Rectification is shared by B, C, B_layout and D.

    B_layout: B's lines whose centre lies outside every field area of the front are dropped
    (layout.py, the app's filter after recognition). Its timings come from a second run that
    recognises only the boxes inside a field area of either side, i.e. what filtering before
    recognition would cost. Without a card it equals B (the app filters rectified cards only).
    D: CLAHE on whatever B reads (the card, or the raw frame without a card).
    Returns {front_end: {'lines': [text], 'timings': {...}}}, the quad, the sharpness and the
    mean grey level of the image B reads.
    对一帧运行 A、B、C、B_layout、D；B、C、B_layout、D 共用矫正结果。
    B_layout：丢弃 B 中中心落在正面所有字段区域之外的行（layout.py，即应用在识别后的过滤）。其耗时
    来自第二次运行，只识别中心落在任一面字段区域内的框，即在识别前过滤的成本。没有找到卡片时与 B
    相同（应用只过滤矫正后的卡片）。D：对 B 读取的图像（卡片，或找不到卡片时的原始画面）做 CLAHE。
    """
    import layout

    out = {}
    lines, t = ocr(frame)
    out["A_raw"] = {"lines": [x[1] for x in lines], "timings": {**t, "rect_ms": 0.0, "legacy_ms": 0.0}}

    t0 = time.perf_counter()
    quad = find_card_quad(frame, rect_params)
    card = warp_card(frame, quad) if quad is not None else None
    rect_ms = (time.perf_counter() - t0) * 1e3
    sharp = laplacian_var(card) if card is not None else float("nan")
    read = card if card is not None else frame

    if card is None:
        # Fall back to the raw frame / 回退到原始画面
        b_lines = lines
        out["B_rectified"] = {"lines": out["A_raw"]["lines"],
                              "timings": {**t, "rect_ms": rect_ms, "legacy_ms": 0.0}}
        out["B_layout"] = out["B_rectified"]
    else:
        b_lines, t = ocr(card)
        out["B_rectified"] = {"lines": [x[1] for x in b_lines],
                              "timings": {**t, "rect_ms": rect_ms, "legacy_ms": 0.0}}
        _, t_pre = ocr(card, box_filter=lambda b: layout.in_any_area(b, CARD_W, CARD_H))
        kept = layout.filter_lines(b_lines, "front", CARD_W, CARD_H)
        out["B_layout"] = {"lines": [x[1] for x in kept],
                           "timings": {**t_pre, "rect_ms": rect_ms, "legacy_ms": 0.0}}
    t0 = time.perf_counter()
    leg = legacy_preprocess(read)
    leg_ms = (time.perf_counter() - t0) * 1e3
    lines, t = ocr(leg)
    out["C_rectified_legacy"] = {"lines": [x[1] for x in lines],
                                 "timings": {**t, "rect_ms": rect_ms, "legacy_ms": leg_ms}}
    t0 = time.perf_counter()
    enhanced = clahe(read)
    clahe_ms = (time.perf_counter() - t0) * 1e3
    lines, t = ocr(enhanced)
    # The CLAHE time is reported in the legacy_ms column (preprocessing).
    # CLAHE 耗时记在 legacy_ms 列（预处理）中。
    out["D_clahe"] = {"lines": [x[1] for x in lines],
                      "timings": {**t, "rect_ms": rect_ms, "legacy_ms": clahe_ms}}
    return out, quad, sharp, mean_luminance(read)
