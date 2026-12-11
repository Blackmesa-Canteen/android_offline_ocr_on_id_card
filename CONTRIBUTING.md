# Contributing

English | [简体中文](CONTRIBUTING.zh-CN.md)

Thanks for your interest. This is a small proof of concept maintained by one person, so please
open an issue before a large change.

## Personal data: the one hard rule

This app reads identity documents. To keep personal data out of the repository:

- **Never add an image of an ID card** to the repository, an issue, a pull request, a comment or
  a discussion: not a real card, not your own, not a specimen ("样本") card from the web, and not
  a synthetic or generated one. Synthetic cards look real to everyone else and are copied around.
- **Test data is text only.** Tests use hand-written, clearly fictional values (names such as 张三
  or 李四, ID numbers you built with a valid checksum). Do not use the name, address or ID number
  of a real person.
- **No recognised text in logs.** Never log, print or write a frame, recognised text or a parsed
  field to storage, in any build type. Debug logging may say *that* a step ran and how long it
  took, never *what* it read.
- To report a recognition problem, describe it in words ("the 5th character of the address is
  read as 土 instead of 士"), with fictional text.

Issues and pull requests that contain an ID card image are closed without review, and the image
is deleted as far as GitHub allows.

## Setup

Requirements: JDK 21 and the Android SDK. The first build downloads the OCR models (see
[docs/development.md](docs/development.md)).

```sh
./gradlew check assembleDebug
```

Run that before pushing. Unit tests run on the JVM and never use a camera, a network or an image.

## Checks on pull requests

| Workflow                | Job name                | What it does                                                            |
| ----------------------- | ----------------------- | ----------------------------------------------------------------------- |
| `ci.yml`                | Test, lint, assemble    | `./gradlew check assembleDebug`; required to merge                   |
| `codeql.yml`            | Analyze (java-kotlin)   | CodeQL `security-extended` queries; required to merge                   |
| `dependency-review.yml` | Dependency review       | Fails on new dependencies with known moderate or worse vulnerabilities, or GPL/AGPL licences; required to merge |

Do not rename these three jobs: branch protection and `dependabot-auto-merge.yml` refer to them by
name.

## Dependencies and models

Explain any new dependency in the pull request; it must come from Google Maven or Maven Central.
A model change (URL, revision or SHA-256) goes in its own pull request with the source and the
reason, and the maintainer checks recognition on a real device before merging. Dependabot proposes
Gradle and GitHub Actions updates weekly; patch and minor updates merge automatically once the
required checks pass, except those listed in [AGENTS.md](AGENTS.md#5-dependency-maintenance).
GitHub Actions are pinned to commit SHAs.

## Commits and pull requests

- Code comments and KDoc are bilingual: English first, then Simplified Chinese with the same
  meaning. Identifiers, log messages and commit messages stay in English.
- Commit messages follow [Conventional Commits](https://www.conventionalcommits.org/): `feat:`,
  `fix:`, `docs:`, `test:`, `build:`, `ci:`, `chore:`, `refactor:` (Dependabot uses `deps:`).
  Explain why in the body when it is not obvious.
- One logical change per commit, one topic per pull request.
- Add user-visible changes to `CHANGELOG.md` under `## [Unreleased]`.
- No DCO or CLA: by contributing you agree that your work is released under the MIT licence.
- Never commit keystores, passwords, `local.properties`, model files or build outputs.

## Bugs and security issues

Bugs: open an issue with the form. Security and privacy issues: report privately as described in
[SECURITY.md](SECURITY.md). By taking part you agree to follow the
[Code of Conduct](CODE_OF_CONDUCT.md).

## Releases (maintainer)

Releases are cut by the maintainer only. The procedure is in
[AGENTS.md, section 6](AGENTS.md#6-releases); downloads are verified as in
[docs/verifying-releases.md](docs/verifying-releases.md).

## AI agents

Point an AI coding agent at [AGENTS.md](AGENTS.md) first.
