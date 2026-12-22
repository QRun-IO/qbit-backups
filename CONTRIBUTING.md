# Contributing to QBit Backups

* See Project [Contributing](https://github.com/QRun-IO/qqq/blob/develop/CONTRIBUTING.md)
* Branches follow GitFlow: `feature/*` from `develop`, pull requests to `develop`, `release/*` for release candidates, `v*` tags for releases.
* Commits are signed and follow Conventional Commits.
* Build and test locally with `./mvnw verify` (Java 21).

## Submitting changes for QQQ 4.3

Use Java 21 and the [candidate dependencies](README.md). Run `bash ./mvnw -B verify` from the repository root.
Include the test results and any skipped checks in your Gitea pull request.
Use Conventional Commits. Sign your commits and add a Developer Certificate of Origin (DCO)
sign-off with `git commit -S -s` if you can [certify your contribution](https://developercertificate.org/).
