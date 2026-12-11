# Security policy

English | [简体中文](SECURITY.zh-CN.md)

## Reporting a vulnerability

Report vulnerabilities privately through GitHub's private vulnerability reporting: open the
repository's **Security** tab and choose **Report a vulnerability**
(https://github.com/Blackmesa-Canteen/android_offline_ocr_on_id_card/security/advisories/new).
This is the only reporting channel. Do not open a public issue, pull request or discussion for a
suspected vulnerability.

Include what you found, how to reproduce it, the affected version or commit, and the impact you
expect. **Never include a photo, screenshot or scan of an ID card, or a real name, address or ID
number**, not even your own. Describe the data instead, or use obviously fictional text (for
example 张三 and an ID number you made up).

This project is maintained by one person in their spare time. Every report is read, but there is
no fixed response or fix time. A confirmed vulnerability is fixed in a new release and published
as a GitHub security advisory, crediting the reporter unless they prefer otherwise.

## Supported versions

| Version            | Supported                                      |
| ------------------ | ---------------------------------------------- |
| Latest 1.x release | yes (none published yet)                       |
| 0.x                | no; withdrawn, see [Legacy versions](#legacy-versions-0x) |
| `main` branch      | best effort; fixes land here first             |

## Threat model

The app reads identity documents, so the main risk is personal data leaving the phone's memory.
By design ([docs/architecture.md](docs/architecture.md)) the app has no `INTERNET` permission
and no storage permission, writes no frames, text or results to files or preferences, never logs
recognised text (including in debug builds), disables Android backup, sets `FLAG_SECURE`
on every screen, and clears the result when the app leaves the foreground. The OCR models are downloaded at build time from revision-pinned URLs
and checked by SHA-256, so a changed model fails the build.

Out of the app's hands: a compromised or rooted phone, malware with accessibility or screen
capture access, and someone looking over the user's shoulder. The camera preview itself is
handled by Android and CameraX. A modified APK can do anything; install only a release you have
verified ([docs/verifying-releases.md](docs/verifying-releases.md)).

## Scope

In scope, for example:

- **Privacy bugs:** a frame, recognised text or a parsed field written to storage, the clipboard
  without the user asking, logcat, a backup, a screenshot or the recents screen, or sent off the
  device; any new permission or network access.
- Data kept in memory longer than needed (for example after "Scan again" or leaving the app).
- Bypassing the model checksum checks, or the build accepting a model or dependency it should
  reject.
- This repository's release workflow, signing setup, dependencies and GitHub workflows (supply
  chain).

Out of scope:

- Vulnerabilities in ONNX Runtime, OpenCV, CameraX or the PaddleOCR models that do not affect this
  app: report them upstream.
- Recognition mistakes (a wrong character or field). These are bugs: open an issue, with
  fictional text only.
- Attacks that need a phone that is already compromised, or physical access to an unlocked phone.
- How someone else uses or deploys a modified version of this code.

## Legacy versions (0.x)

The 0.x app was a Paddle-Lite demo. It wrote every processed camera frame, with the recognition
boxes drawn on it, to `DCIM/result.jpg` on shared storage, where other apps with storage access
could read it, and it logged the recognised text to logcat. Its v0.2.0-alpha release was
withdrawn on 2026-12-11. A sample ID card image that earlier commits contained has been removed
from the git history.

If you installed a 0.x version: uninstall it, and delete `DCIM/result.jpg` from the phone's
shared storage (with a file manager, or `adb shell rm /sdcard/DCIM/result.jpg`). If you cloned or
forked this repository before its history was rewritten, delete that copy and clone it again.
1.0 does neither of these things and has no 0.x code.
