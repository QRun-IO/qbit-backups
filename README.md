# QBit Backups

> Local candidate `0.1.0-RC.17` uses Java 21, QQQ `4.3.0-RC.1`, QBit parent `3.0.0-RC.1` and Object Storage `0.2.0-RC.2`. Stage these artifacts locally. The pinned Gitea workflow runs verification with publication disabled.

[![License](https://img.shields.io/badge/license-Apache%202.0-green.svg)](https://www.apache.org/licenses/LICENSE-2.0)
[![Java](https://img.shields.io/badge/java-21+-blue.svg)](https://adoptium.net/)

> QQQ QBit: logical backup, restore and verification of QQQ data to S3-compatible storage.

**Status:** design: [QRun-IO/qqq#1091](https://github.com/QRun-IO/qqq/pull/1091); implementation in progress. Nothing is published yet.

## Requirements

- Java 21.
- QQQ `4.3.0-RC.1` for this candidate.

## Install

Not yet published. Once released, add `com.kingsrook.qbits:qbit-backups` and produce the qbit into your `QInstance`:

```java
new BackupsQBitProducer()
   .withQBitConfig(new BackupsQBitConfig().withBackendName("rdbms"))
   .produce(qInstance);
```

## Setup

This qbit ships no DDL and seeds nothing from a changelog: its one setup value, the storage bucket alias, belongs to your application. On a fresh install open Backups, read the Setup card, and run **Create default plan** on Backup plans (it asks only for the alias of a bucket your storage resolver provides). It creates the insert-only "Nightly full" plan: whole instance, data and audit tables, JSONL and gzip, 02:00 UTC, verified Sundays 04:00 UTC. Edit any setting afterwards. Help for every table, including how its rows get created, ships in `help/qbit-backups.yaml`.

## Naming

Tables are `backups_<name>` (lowercase snake_case, backend name equal to the table name). Permissions are `backups.<action>`.

## Adopting in another app

Follow the QQQ [adoption checklist](https://github.com/QRun-IO/qqq/blob/develop/docs/migration/adoption-checklist.adoc) once the first release is published.

## Build

```bash
./mvnw verify
```

See [the RC.6 migration notes](docs/RC6-MIGRATION.md) for fingerprint compatibility,
paging guarantees and restore permissions.

Health checks use the core health API released in QQQ `4.1.0-RC.8`.
The producer registers `backups.sla` and a read-only destination check for each
active plan (`backups.destination.<planId>`). With dependencies cached locally,
run `./mvnw -o verify`; no enforcer skip flags are required.

## In-app help

The producer registers [help/qbit-backups.yaml](src/main/resources/help/qbit-backups.yaml)
as a QBIT bundle. Hosts can register a `layer: HOST` bundle with matching entry keys
and roles to override its text. Core's help startup sync applies the bundle when the
host installs the help content table; registration also works without that table.

`BackupPlanScheduleTest` checks coverage with `HelpBundleAssertions`, including
live references and optional scheduler processes. `BackupsTablesGuardrailTest`
checks empty-state, widget and possible-value-source coverage. Run it with
`./mvnw verify`. Keep the bundle's literal version aligned with the POM version.

Always use the Maven wrapper (Maven 3.9.11); Maven 3.10 cannot read the parent POM.

## Schedules

Give the qbit a scheduler (`BackupsQBitConfig.withSchedulerName`) and it runs by itself:

- **Backups and verifications** run on each plan's cron. In an application with QQQ's scheduled jobs table every plan has a scheduled job of its own, kept in sync as the plan changes. In an application without that table, `backupRunDuePlans` starts what is due, once a minute. Either way a host builds nothing.
- **Pruning** runs once a day (`backupPruneScheduled`): every active plan is pruned to its retention. A plan that cannot be pruned raises `backups.prune.failed`.
- **The SLA check** runs every `slaCheckIntervalSeconds` (`backupCheckSla`).

Without a scheduler nothing is scheduled, and plans run only by hand.


## Encryption

Backup objects are encrypted before they leave the application when a plan's encryption mode is `CLIENT_AES256_GCM` and the host has given the qbit a key provider:

```java
new BackupsQBitProducer().withQBitConfig(config.withKeyProvider(new EnvKeyProvider())).produce(qInstance);
```

- The plan's **encryption key reference** names a key of the provider. For `EnvKeyProvider` it is the name of an environment variable that holds 32 random bytes as base64, which is how a secret manager hands a key to a process. `AwsSecretsManagerKeyProvider` reads the same from AWS Secrets Manager. The key is never in a table, a log, a manifest or a message; a run records the reference and a fingerprint.
- Table parts, the file index and the copies of referenced files are encrypted (Tink streaming AEAD, a fresh data key per object). The manifest and the checksum list stay readable without the key: they hold table names, row counts and checksums (of the stored bytes, and of each part before it was encrypted, which is how a verification knows it read the right content), and no row.
- A plan cannot be saved, and a run does not start, when the provider has no key for the reference. Nothing is written in the clear instead.
- **Rotation** (the convention of the QQQ key providers, for a reference `NAME`): keep the old key as `NAME_V<old version>`, put the new key in `NAME`, set `NAME_VERSION` to the new version. New runs are written under the new version; older runs are read with the version in each object's header for as long as that version is kept.
- **Losing the key loses every backup it wrote.** Keep it where the application's database is not, and keep an old version until every run written under it has been pruned.
- The sensitive field policy `INCLUDE_ENCRYPTED_ONLY` needs this mode.


## Durable jobs and progress

Run backup now, Resume, scheduled backups, both Restore actions, and Verify backup
are always durable jobs. Hosts must configure QQQ durable jobs and its worker.
Review remains a preview; execution runs in the background and reports through
the job page and jobs tray.

Backups report Resolve scope, Back up tables, Copy media files, and Write catalog
and manifest. Separate verification jobs report a single Verify phase.
The job includes table/file counts, stored bytes, per-table
rows and duration, artifact names, warnings and failures. Logs exclude row values,
source file keys, storage credentials and endpoints. Provider errors use controlled
failure messages; detailed exceptions stay in server diagnostics.

These processes use `NONE` idempotency: a worker interruption requires review before
retry because object writes and catalog updates are not atomic. Explicitly retrying
a backup job reuses its run and resumes completed parts; it does not create another
backup. Snapshot runs that cannot resume must be started as a new backup. See
[the progress and retry contract](docs/DESIGN.md#job-progress-implementation) for limits and cancellation.

## License

Apache License 2.0. See [LICENSE](LICENSE) and [NOTICE](NOTICE).

### Alerts integration

Backups binds directly to core QAlerts in QQQ 4.1.0-RC.5 and declares its nine
alert types on each instance. Hosts install an `AlertSinkInterface` through
`AlertsInstanceMetaData.withSink(QCodeReference)`. Without a configured sink,
backup alert calls remain no-ops (they do not use core's logging fallback).
Custom `BackupAlertSink` bindings are preserved. Core handles dispatch failures;
adapter failures are caught and logged once, so alerting cannot fail a backup.
Raise and resolve follow core's transaction-aware dispatch; heartbeats run immediately.
The backup SLA checker still owns expected intervals and grace periods.

RC.5 requires hyphenated alert names: `backups.run.missing-in-storage` and
`backups.plan.owner-invalid` replace the former underscore spellings, including
their deduplication keys. Update host routing rules that used those spellings.

## Health checks

The producer registers these central checks under component `backups`, category `STORAGE`:

| Name | Kind | Interval | Timeout |
| --- | --- | --- | --- |
| `backups.sla` | DEPENDENCY | 900s (15 minutes) | 5000ms |
| `backups.destination.<planId>` | DEPENDENCY | 86400s (24 hours) | 30000ms |

The SLA check reads persisted `slaStatus`: critical active plans that are LATE,
FAILING or MISSING_IN_STORAGE yield DOWN; non-critical failures yield DEGRADED.
Only UNVERIFIED/UNKNOWN plans yield UNKNOWN; no active plans yield UP. Details
contain counts per SLA status. The scheduled `backupCheckSla` still computes SLA state.

Destination checks are supplied for active plans and reuse `DestinationProbe` in
read-only list/head mode, including on unlocked buckets. They never write, delete,
or resolve prune credentials. The Test destination action retains its write tests.
Storage calls are bounded by the central runner, with deadline checks between calls.
Override intervals in `health_check` and disable checks through `health_check.enabled`.

## Build, install and use the QQQ 4.3 candidate

Use Java 21. Make sure Maven can resolve QQQ 4.3.0-RC.1, qbit-build-parent 3.0.0-RC.1 and any required sibling QBits.
Run `bash ./mvnw -B install` from the repository root to test and install the candidate locally.
Add `com.kingsrook.qbits:qbit-backups:0.1.0-RC.17` to a test application. The entry point is `com.kingsrook.qbits.backups.BackupsQBitProducer`.

The release target is the Product tier of KofTwentyTwo standards 1.2.1. Certification is pending.
See [contribution guidelines](CONTRIBUTING.md) and [security reporting and support](SECURITY.md).
