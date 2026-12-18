# AGENTS.md

This file provides guidance to Codex when working with code in this repository.

## Project Overview

**QBit Backups**: QQQ QBit: logical backup, restore and verification of QQQ data to S3-compatible storage. Design: [QRun-IO/qqq#1091](https://github.com/QRun-IO/qqq/pull/1091). Implementation in progress.

## Build Commands

```bash
./mvnw compile          # Compile (always use the wrapper: Maven 3.10 cannot read the parent POM)
./mvnw test             # Unit tests
./mvnw verify           # Unit tests + JaCoCo gate (70% instructions, 90% classes)
```

## Architecture

**Entry point:** `BackupsQBitProducer implements QBitMetaDataProducer<BackupsQBitConfig>` in `com.kingsrook.qbits.backups`. Component producers in this package (and below) are found by package scanning.

## Naming (owner rule)

- Tables are lowercase snake_case prefixed with the full qbit name: `backups_<name>`. The QQQ table name and the backend (SQL) name are identical; possible-value sources take the table name.
- Permissions use the full qbit name: `backups.<action>` (for example `backups.view`, `backups.admin`).
- Qbit data lives in standard, visible QQQ tables, secured by permissions and record security locks, never hidden.
- Processes run as table or record actions, never in the nav.

## Code Style

- 3-space indentation, opening braces on the next line, `return (x);`.
- Javadoc flower-box comments (`/*****` with `**` lines) on every class and method.
- Fluent setters (`withX()`).
- Wrapper types (`Integer`, `Boolean`) in config and entities.

## Dependencies

- Java 21.
- The shared parent `com.kingsrook:qbit-build-parent:3.0.0-RC.1` supplies QQQ `4.3.0-RC.1` and Checkstyle. Use the staged Object Storage `0.2.0-RC.2` API.
- Tests: JUnit 5, AssertJ.

## Local verification

Use the Maven wrapper on Java 21. The pinned Gitea workflow verifies the candidate with publication disabled. Never publish manually.
