# Contributing

English | [简体中文](CONTRIBUTING.zh-CN.md)

Please open an issue before a large change.

## Personal data

- No ID card images anywhere: repository, issues, pull requests or comments. Real, specimen and
  synthetic cards are all excluded. The only exception is the fictional demo card in
  `testdata/demo-card/` (both sides, SHA-256 in its README) and screenshots of the app scanning it
  in `docs/images/`.
- Test data is fictional text: names such as 张三, and ID numbers with an unassigned region code
  (99xxxx) and a valid checksum.
- Logs record which step ran and how long it took, never what it read.
- Describe recognition problems in words, with fictional text.

Issues and pull requests containing an ID card image are closed and the image is deleted.

## Build

JDK 21 and the Android SDK. Run this before pushing:

```sh
./gradlew check assembleDebug
```

## Required checks

`Test, lint, assemble`, `Analyze (java-kotlin)` and `Dependency review` must pass. Branch
protection and Dependabot auto-merge refer to these job names.

## Dependencies and models

New dependencies come from Google Maven or Maven Central (Gradle plugins may also resolve from
the Gradle Plugin Portal), with the reason in the pull request.
A model change (URL, revision or SHA-256) gets its own pull request naming the source; the
maintainer checks it on a device before merging. Dependabot rules: [AGENTS.md](AGENTS.md#5-dependency-maintenance).

## Commits and pull requests

- Comments and KDoc: English, then Simplified Chinese.
- [Conventional Commits](https://www.conventionalcommits.org/); one change per commit, one topic
  per pull request.
- User-visible changes go in `CHANGELOG.md` under `## [Unreleased]`.
- Contributions are licensed under MIT; no CLA.
- Keystores, passwords, `local.properties`, models and build outputs stay out of git.

## More

Bugs: the issue form. Security and privacy: [SECURITY.md](SECURITY.md). Conduct:
[CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md). Releases are made by the maintainer
([AGENTS.md](AGENTS.md#6-releases)). AI agents: read [AGENTS.md](AGENTS.md) first.
