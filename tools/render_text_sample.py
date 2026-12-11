# Copyright (c) 2026 996Worker
# SPDX-License-Identifier: MIT
"""Renders plain text lines, black on white, for the end-to-end OCR smoke test.

The image contains only the lines below in an ordinary sans-serif font. It is not, and must not
resemble, an identity document.

Usage (in a throwaway container with Pillow, a CJK font such as Noto Sans CJK SC mounted at FONT):

    python -I tools/render_text_sample.py FONT idcard-ppocr/src/test/resources/text-lines.png

渲染白底黑字的普通文本行，供端到端 OCR 冒烟测试使用。图像只包含下列文本行，使用普通无衬线字体；
它不是、也不得类似任何身份证件。
"""

import sys

from PIL import Image, ImageDraw, ImageFont

# Kept in sync with PpOcrPipelineTest. / 与 PpOcrPipelineTest 保持一致。
LINES = ["测试文字 ABC 123", "离线识别 2026", "Hello OCR 7890"]


def main(font_path, out_path):
    # Index 2 of NotoSansCJK-Regular.ttc is Noto Sans CJK SC. / 下标 2 为 Noto Sans CJK SC。
    font = ImageFont.truetype(font_path, 36, index=2)
    image = Image.new("RGB", (640, 260), "white")
    draw = ImageDraw.Draw(image)
    y = 30
    for line in LINES:
        draw.text((40, y), line, fill="black", font=font)
        y += 75
    image.save(out_path, optimize=True)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
