# Models

The OCR engine in `:idcard-ppocr` runs two small PaddleOCR models with ONNX Runtime and decodes
the recognition output with a character dictionary. None of the three files is committed to git:
the build downloads each one from a URL pinned to a commit or tag and checks its SHA-256.

## What each file is

| File in the APK (`assets/ppocr/`) | What it is | Input → output |
| --------------------------------- | ---------- | -------------- |
| `PP-OCRv5_mobile_det.onnx` (4.8 MB) | PP-OCRv5 mobile text detection, a DBNet-style segmentation network (Liao et al., AAAI 2020) | BGR image, normalised with ImageNet mean/std, NCHW, sides multiples of 32 → per-pixel text probability map of the same size |
| `PP-OCRv5_mobile_rec.onnx` (16.5 MB) | PP-OCRv5 mobile text recognition with a CTC head | BGR line image, height 48, `(x / 255 − 0.5) / 0.5`, NCHW, batch padded to a common width → per time step, probabilities over 18,385 classes |
| `ppocrv5_dict.txt` (18,383 lines) | The recognition model's character dictionary | Class *i* (1 ≤ *i* ≤ 18,383) is line *i*; class 0 is the CTC blank and class 18,384 a space |

Both models are task-specific networks: the detector outputs a probability per pixel, the
recogniser a probability per character class. Neither generates text beyond transcribing what is
printed. Pre- and post-processing follow PaddleOCR v3.8.0; see
[architecture.md](architecture.md#ocr-engine) for the parameters.

Not used: the text-line orientation classifier (`PP-LCNet_x0_25_textline_ori`). A rectified card
is upright, so upside-down lines do not occur.

## Sources and checksums

| File | Source (pinned) | SHA-256 | Licence |
| ---- | --------------- | ------- | ------- |
| det | <https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_det_onnx/resolve/e6f4fa85f00e168c862bc462aebca69eef9b3d3d/inference.onnx> | `a431985659dc921974177a95adcfbb90fd9e51989a5e04d70d0b75f597b6e61d` | Apache-2.0 |
| rec | <https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_rec_onnx/resolve/ed152b8b495f84de93cda5709d768548a9127622/inference.onnx> | `da72dc72ca4dc220df0dfde68c1dedc31c58d3e76a25871122e5056227d50092` | Apache-2.0 |
| dict | <https://raw.githubusercontent.com/PaddlePaddle/PaddleOCR/v3.8.0/ppocr/utils/dict/ppocrv5_dict.txt> | `d1979e9f794c464c0d2e0b70a7fe14dd978e9dc644c0e71f14158cdf8342af1b` | Apache-2.0 |

The two model hashes are also the Git LFS object IDs that Hugging Face lists for these files at
the pinned revisions (`https://huggingface.co/api/models/<repo>/tree/<revision>`). The model
cards (`README.md` in each repository) state `license: apache-2.0`.

The dictionary was checked once against the `character_dict` list embedded in the recognition
model's `inference.yml` at the same revision (`ed152b8`): both have the same 18,383 entries in the
same order. Some entries are more than one code point (for example flag emoji), so the decoder
treats entries as strings, not characters.

The licence texts are in the APK (`assets/ppocr/licenses/`) and shown on the app's
"Open-source licences" screen.

## How the build gets them

`./gradlew :idcard-ppocr:fetchOcrModels` (run automatically before anything that needs the assets:
assemble, unit tests, lint):

1. For each file, look for a verified copy in the Gradle user home,
   `~/.gradle/caches/idcard-ocr-models/<sha256>`, and check its SHA-256 again. A mismatch deletes
   the copy and downloads again.
2. Otherwise download it from the pinned URL and check its SHA-256. A mismatch fails the build
   and the file is not used.
3. Copy it to `idcard-ppocr/build/generated/ocr-models/ppocr/`, which is registered as a generated
   assets directory of the library, and check the copy.

Gradle's up-to-date check skips the task when nothing changed, the cache in the Gradle user home
survives `clean`, and `--offline` fails with a clear message if a file is not cached. The task is
compatible with the configuration cache.

## Updating a model

1. Pick the new revision on Hugging Face (or the new PaddleOCR tag for the dictionary) and read
   what changed. Check that the model card's licence is still Apache-2.0.
2. Get its SHA-256: the LFS `oid` from the Hugging Face API above, and independently
   `curl -L <url> | sha256sum` on a machine you trust. Both must match.
3. Change the URL and the SHA-256 in `idcard-ppocr/build.gradle.kts` (`fetchOcrModels`), and the
   revision in the licence text (`idcard-ppocr/src/main/assets/ppocr/licenses/paddleocr.txt`),
   in this file, and the same values in `docs/development.md`, `docs/third-party-notices.md` and
   `tools/eval/pipeline.py`.
4. For a new recognition model, compare its dictionary with the `character_dict` in its
   `inference.yml`, and check that the output has dictionary size + 2 classes
   (`PpOcrPipelineTest` fails otherwise). For a new detection model, check that its
   `inference.yml` still uses the same normalisation and DB parameters.
5. Run `./gradlew check`, then compare the results on the maintainer's local images (not in the
   repository) before and after.
6. Commit the change on its own, so the review shows exactly which file and hash changed.

Never change a hash only to make a failing build pass: a mismatch means the file at the pinned URL
is not the reviewed one.
