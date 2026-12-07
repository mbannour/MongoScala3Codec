# AGENTS.md — instructions for coding agents and contributors

This file is the canonical engineering instruction set for this repository, for humans and for AI
coding agents alike. `CLAUDE.md` points here. If another instruction file disagrees with this one,
this one wins for repository work; raise the conflict rather than picking silently.

## What this project is

MongoScala3Codec derives MongoDB BSON codecs for Scala 3 case classes, sealed hierarchies and
enums at compile time, on top of the official MongoDB driver interfaces
(`org.bson.codecs.Codec`, `CodecRegistry`). Published as
`"io.github.mbannour" %% "mongoscala3codec"`, Apache-2.0.

Before changing anything, read:

* `README.md` — authoritative user documentation and the supported-type contract.
* `docs/architecture/CURRENT_ARCHITECTURE.md` — how derivation, registries and decoding actually work.
* `docs/architecture/BSON_CONTRACT_AUDIT.md` — which BSON semantics are frozen, implicit or undefined.
* `docs/architecture/TECHNICAL_AUDIT.md` and `IMPLEMENTATION_BACKLOG.md` — known defects and planned work.

Those audit documents describe revision `43aeb95` (v1.0.1). Re-check any line reference against
the current code before relying on it.

## Repository layout

| Path | Content |
|---|---|
| `src/main/scala/io/github/mbannour/mongo/codecs/` | Codec generators, `RegistryBuilder`, `CodecConfig`, `CodecTestKit`, enum provider |
| `src/main/scala/io/github/mbannour/bson/macros/` | Compile-time inspection macros and annotations |
| `src/main/scala/io/github/mbannour/fields/` | `MongoPath`, `MongoFieldMapper` |
| `src/test/scala/.../compatibility/` | **Frozen BSON representations.** Changing an expected document here changes the persisted-data contract |
| `src/test/resources/golden/` | Golden JSON fixtures |
| `integration/` | Testcontainers suite against `mongo:6.0.19` (needs Docker) |
| `benchmarks/` | JMH benchmarks (compile-checked in CI, not run) |
| `examples/` | Runnable examples (not compiled in CI) |
| `docs/` | User deep dives (may lag the README); `docs/architecture/` is maintainer material |

Single published module. Do not reorganize modules without an approved task.

## Local Java environment: JDK 21 only

All local development and verification uses **JDK 21**. This covers compiling, unit and
integration tests, MiMa, JMH benchmarks, and compiling the examples and documentation. It is
mandatory for every task.

* Before running build commands, check the active JDK: `java -version` must report 21, or pass it
  explicitly with `sbt -java-home <JDK 21 home> …`.
* Do not run builds or tests on any other JDK (8, 11, 17, 19, 25, …). Do not install other JDKs,
  and do not run cross-JDK matrices locally.
* Other JDKs are covered by the GitHub Actions matrix only. An untested non-21 JDK is not a blocker
  and is not an unmet acceptance criterion. Do not investigate problems that are specific to
  other JDKs.
* This does not change the bytecode target, the published Java compatibility, or the CI JDK
  matrix. Change the CI JDK matrix only with explicit authorization.
* Scala-version and MongoDB-driver compatibility are separate concerns. Run representative checks
  for them (`++<scala>`, `-Dmongodb.version=…`) under JDK 21 when a task requires them.
* Report every verification result as tested under JDK 21.

### sbt JVM memory (`.jvmopts`)

The repository root holds `.jvmopts` with `-Xmx3g -Xss4m`. The sbt launcher (locally and on CI via
`sbt/setup-sbt`) appends it to `JAVA_OPTS`; once `-Xmx` is given there, the launcher's own default
(`-Xms1024m -Xmx1024m -Xss4M`) is no longer added, so `-Xss4m` keeps the stack size sbt already used.
The heap was raised because compiling the macro-heavy test suite on Scala 3.3.1–3.6.3 exhausted the
1 GB default (TASK-017A). This is build-machine memory only: it does not change the bytecode
target (JVM 11), the published artifact, or what consumers need at runtime.

* Local verification must use the repository's effective settings: do not override them with
  `SBT_OPTS`/`JAVA_OPTS` memory flags or `-mem`, which would hide memory problems CI would hit.
* Do not add unrelated JVM flags to `.jvmopts`. Forked JVMs (integration tests, examples `run`)
  are not affected by it.

## Commands

| Purpose | Command |
|---|---|
| Compile | `sbt compile Test/compile` |
| Unit tests | `sbt test` |
| One spec | `sbt "testOnly io.github.mbannour.mongo.codecs.compatibility.OptionCompatibilitySpec"` |
| Integration tests (Docker) | `sbt integrationTests/test` |
| Format check (CI gate) | `sbt scalafmtCheckAll scalafmtSbtCheck` |
| Binary compatibility | `sbt mimaReportBinaryIssues` |
| CI-strict compile | `CI=true sbt compile` (adds `-Werror`) |
| Other Scala version | `sbt ++3.7.4 test` |
| Other driver version | `sbt -Dmongodb.version=5.7.0 test` |
| Benchmarks compile | `sbt "benchmarks/Jmh/compile"` |

Known local pitfalls: with `git config core.autocrlf=true` the format check reports every file as
unformatted (CRLF); it passes on LF checkouts. `sbt "scalafixAll --check"` currently fails on
`.scalafix.conf` and is not part of CI. See `docs/architecture/BUILD_BASELINE.md`.

## Engineering rules

These rules apply to every change. "Approved" means explicitly approved by a maintainer for the
task at hand.

### Compatibility

1. Preserve existing public APIs unless a breaking change is explicitly approved. MiMa checks
   every 1.x build against 1.0.0 with no filters; never add a MiMa exclusion without naming the
   symbol and the approved reason.
2. Preserve existing persisted BSON representations. The expected documents in
   `src/test/scala/.../compatibility/` and `src/test/resources/golden/` are the contract.
3. Treat serialized data compatibility as a first-class concern: consider documents already
   stored by every released version, not only round trips in the current version.
15. Every serialization behavior change must include a BSON compatibility analysis: which
    documents change, whether old documents still decode, whether old code can read new
    documents, and the CHANGELOG/migration note.
9. Maintain interoperability with official MongoDB interfaces. Generated codecs are
   `org.bson.codecs.Codec[T]`; registries are `CodecRegistry`; query helpers return driver types
   (`String` paths, `Bson`).
23. Maintain compatibility with human- and AI-generated implementations: verification and test
    utilities must accept any `Codec[T]`, not only codecs derived by this library.

### Design

4. Prefer compile-time validation where technically appropriate; compile errors name the model,
   the field, the type and a fix, in the existing "Suggestions" format.
5. Avoid runtime reflection in generated codecs where practical.
6. Avoid unnecessary runtime allocations in encode/decode paths.
7. Do not introduce JSON intermediaries for native BSON codecs.
8. Do not require Cats Effect, ZIO or any other effect system in the core.
11. Avoid unnecessary dependencies and premature abstractions. The core's only runtime
    dependency is `mongo-scala-bson`; adding any runtime dependency needs approval.
12. Reuse existing functionality before adding new implementations. In particular, persisted
    field names must come from the single name-resolution logic, not a new copy (three copies
    already exist and disagree — see TECHNICAL_AUDIT A-01).
25. Avoid unrelated refactoring. Keep diffs scoped to the task.

### Quality and evidence

13. Every bug fix includes regression coverage that fails before the fix.
14. Every new public API includes documentation and tests.
16. Documentation examples use real, supported APIs of the documented version.
17. Planned APIs are never presented as released functionality. Mark illustrative syntax as such.
18. Never claim benchmark improvements without reproducible evidence (command, JMH parameters,
    environment, before/after numbers).
19. Report actual build and test results, including failures, skipped steps and environment
    limitations. Never report a command as passing unless it was run and passed.
22. Prefer deterministic verification (tests, golden BSON, `CodecTestKit`, MiMa) over LLM-based
    correctness judgments.

### Safety and openness

10. Keep all project capabilities open source under Apache 2.0.
24. Do not introduce mandatory cloud services or telemetry.
20. Never commit credentials, production documents or personal data. Test fixtures use synthetic data.
21. Do not commit, push, tag, publish or release without explicit authorization. Releases are made
    only by the manually dispatched `Release` workflow (`.github/workflows/release.yml`) from an
    annotated `v<x.y.z>` tag on `main`: it stages with `publishSigned` on Scala 3.3.9 only and
    uploads with `sonatypeCentralUpload`, after which a maintainer publishes the deployment in the
    Central Portal. Never run publishing tasks locally, never cross-publish (`+publishSigned`), and
    do not use `sbt ci-release` (its defaults cross-publish; see `RELEASE_READINESS_1.0.2.md`).

(Rule numbers match the original numbered list of 25 rules; they are grouped by topic here.)

## Working practices for agents

* Verify claims against code and tests; README, ROADMAP and docs can lag the implementation.
* Before changing `CaseClassBsonWriter`, `CaseClassCodecGenerator`, `CaseClassFactory` or
  `SealedTraitCodecGenerator`: these are inline macro bodies that end up in every user's compiled
  code. Run the full unit suite and the `compatibility` specs; MiMa does not catch behavior changes.
* When behavior is unclear, measure it with `CodecTestKit(registry.get(classOf[T]))` (`encode`,
  `decode`, `assertBson`) rather than inferring from the macro source.
* Negative-compile tests use `scala.compiletime.testing.typeCheckErrors`; diagnostics are frozen by
  `DiagnosticContractSpec` — update those expectations only when the message change is intended.
* The CI matrix covers Scala 3.3.1–3.8.0 and drivers 5.7.0–5.15.0. Code must compile on 3.3.x
  (the published artifact is built with 3.3.9); do not use language features newer than 3.3 LTS in
  `src/main`.
* Record decisions that affect persisted data under `docs/architecture/` and link them from the
  backlog task.
