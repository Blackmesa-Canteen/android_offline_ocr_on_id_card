# Security policy

English | [简体中文](SECURITY.zh-CN.md)

## Reporting a vulnerability

Report privately via **Security → Report a vulnerability**
(https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card/security/advisories/new),
not in a public issue. Include what you found, how to reproduce it and the affected version.
Use fictional data only; no ID card images.

Confirmed issues are fixed in a new release and published as a GitHub security advisory. This is
a one-person project, so there is no fixed response time.

## Supported versions

| Version       | Supported                                                  |
| ------------- | ---------------------------------------------------------- |
| Latest 1.x    | yes (not released yet)                                     |
| 0.x           | no; withdrawn, see [Legacy versions](#legacy-versions-0x)  |
| `main`        | best effort                                                |

## Threat model

The main risk is personal data leaving the phone's memory. The app has no `INTERNET` or storage
permission, writes and logs nothing it reads (the only thing it stores is one UI setting, whether
"Debug info" is on), disables backup, sets `FLAG_SECURE` on every
screen, and clears the result when it leaves the foreground. Models are checked by SHA-256 at
build time. Details: [docs/architecture.md](docs/architecture.md).

Outside the app's control: a rooted or compromised phone, malware with screen-capture or
accessibility access, and modified APKs ([verify releases](docs/verifying-releases.md)).

## Scope

In scope: recognised data reaching storage, logs, the clipboard, backups, screenshots or the
network; data kept after "Scan again" or leaving the app; bypassing model checksums; this
repository's workflows, signing and dependencies.

Out of scope: upstream bugs in ONNX Runtime, OpenCV, CameraX or the PaddleOCR models (report them
upstream); recognition mistakes (open an issue); attacks needing an already compromised or
unlocked phone.

## Legacy versions (0.x)

The 0.x Paddle-Lite demo saved each processed frame to `DCIM/result.jpg` on shared storage and
logged recognised text. Its v0.2.0-alpha release was withdrawn on 2026-12-11, and a sample ID card
image was removed from the git history.

If you installed 0.x, uninstall it and delete `DCIM/result.jpg`. If you cloned the repository
before the history rewrite, clone it again.
