# MongoScala3Codec 1.0.2 — release readiness (TASK-008 to TASK-011)

> Maintainer material, 2026-12-07, JDK 21 only. TASK-008 reviewed the code on top of `v1.0.1`
> (`43aeb95`). TASK-001–008 are six commits on branch `release/1.0.2`; TASK-009 added the release
> workflow (`5fb341d`) and its documentation (`086fc05`); TASK-010 finalized the CHANGELOG heading
> and this runbook (PR #95); TASK-011 fixed the Code Coverage CI failure that PR #95 exposed
> ([§ Coverage instrumentation](#coverage-instrumentation-regression-task-011)). Nothing has been
> tagged or published.

## Decision

**CONDITIONAL GO**: locally verified and ready for a maintainer-approved commit, push and CI run.
Publication additionally depends on the conditions in [§ Conditions](#conditions-before-publication).

| Concern | Status | Evidence |
|---|---|---|
| R-A — lookup failure taken as "no `float` codec" | **Resolved** (option B: absence only from the `CodecProvider` contract) | `FloatLookupFailureSpec`; [spec-before-after.txt](decisions/evidence/task-008/spec-before-after.txt) |
| R-B — negative-result cache | **Resolved by removal**; lookup scoped to one field write | [float-probe-benchmark.txt](decisions/evidence/task-008/float-probe-benchmark.txt) |
| Historical BSON | Unchanged for every representation that encoded in 1.0.1 | [consumer-matrix-output.txt](decisions/evidence/task-008/consumer-matrix-output.txt); `compatibility` specs |
| Binary / macro compatibility | MiMa clean vs 1.0.0; generated code references no new library symbol | § Compatibility |
| Release mechanism | **Prepared** (TASK-009, reviewed in TASK-010): manual `Release` workflow, Scala 3.3.9 only, upload held for manual publication. sbt-sonatype's internal upload retries are **accepted for 1.0.2** (maintainer decision, TASK-011) with manual Central Portal inspection ([§ Upload retries](#upload-retries-inside-sbt-sonatype)) | [§ Release mechanism](#release-mechanism-task-009) |
| Coverage instrumentation (CI `Code Coverage`) | **Resolved** (TASK-011): the macro method that grew past the instrumenter's limit was split at macro-expansion level; generated code unchanged; gates untouched | [§ Coverage instrumentation](#coverage-instrumentation-regression-task-011) |

## R-A — registry lookup failures

**Question.** TASK-006 wrote a BSON double when looking up the primitive `float` codec threw
`CodecConfigurationException`. Can the public API tell "no codec" from "lookup failed"?

**Driver source (bson 5.7.0 and 5.15.0, `org.bson.internal.ProvidersCodecRegistry`, identical).**

* `CodecRegistry.get(Class)` throws `CodecConfigurationException("Can't find a codec for …")` on
  absence. A provider may throw the same type for any other reason. **Not distinguishable** by
  type; parsing messages is excluded.
* `CodecProvider.get(Class, CodecRegistry)` (which `CodecRegistry` extends) returns `null` when it
  "is unable to provide" a codec, per its Javadoc. `ProvidersCodecRegistry` implements it by asking
  the same providers in the same order as `get(Class)`, and returns `null` if none answers.
  **Distinguishable through the public contract.**
* The registry a generated codec uses is always `CachedCodecRegistry(fromRegistries(base, this))`,
  a `ProvidersCodecRegistry`. In v1.0.1 the user's base registry was therefore consulted only through
  its provider method, so the probe sees the same answers v1.0.1's lookup did.

| Condition | Distinguishable? | Behavior now | v1.0.1 |
|---|---|---|---|
| 1. No `float` codec | yes (`null`) | BSON double (F-01) | failed |
| 2. Invalid configuration, provider throws CCE | yes (exception, not `null`) | fails: `IAE("No codec found for type: float")`, cause kept | same |
| 3. Provider resolution failure, any exception | yes | CCE wrapped as above; others propagate unwrapped | same |
| 4. Unsupported UUID representation | not a `float` lookup; raised by the UUID codec during encode | unchanged | same |
| 5. Custom provider throws | yes | as 2/3 | same |
| 6. Custom codec throws during encode | n/a (after lookup) | its exception; CCE wrapped | same |

Among themselves, cases 2, 3 and 5 are **not** distinguishable, and need not be: all keep the v1.0.1
failure.

**Implementation** (`CaseClassBsonWriter`; only public driver methods):
`registry.get(classOf[Float], registry) == null` → `writeDouble`; otherwise
`registry.get(classOf[Float]).encode(…)`. Lookup and encode are inside v1.0.1's `try`/`catch`. The
decision is taken before the value is written, nothing is retried, and no message is inspected.

**Remaining limitation.** A custom `CodecRegistry` that breaks the provider contract by returning
`null` from `get(Class, CodecRegistry)` while its `get(Class)` would succeed is read as "no
codec". v1.0.1 resolved a user registry through the same provider method, so it would not have found
that codec either.

**Reproduction.** On the TASK-006 tree, 8 of 13 `FloatLookupFailureSpec` tests fail. Example: a
provider throwing for `float` produced `{"f": [1.5]}` where v1.0.1 throws. On the final tree all 16
pass. Consumer probe, published 1.0.1 vs candidate: the custom-codec and failing-provider rows are
identical.

## R-B — negative-result caching

* **Removed.** `CachedCodecRegistry.scala` is byte-identical to v1.0.1 (no `absent` set, no
  `getOrNull`, no `lookupOrNull`). The driver's own registry never caches absence either.
* **Without a cache, a per-element probe is expensive.** About 340 ns per `Float` element with
  `MongoClient.DEFAULT_CODEC_REGISTRY` (19 providers): 354.7 ± 56.3 µs vs 11.8 ± 0.5 µs for 1000
  elements of `List[Double]`.
* **Chosen scope: one field write.** `List`/`Seq`/`Vector`/`Set`/`Map[String, Float]` fields probe
  at their first element; `Option[Float]` probes once. State lives in local variables of one
  `encode` call, so there is no shared, stale or cross-registry state. Measured after the change:
  13.8 ± 1.8 µs (`List[Float]`) vs 18.1 ± 6.3 µs (`List[Double]`), the same range. No performance
  claim is made.
* An empty collection or map looks nothing up, and a failing lookup fails at the first element, as
  in v1.0.1.
* **Thread safety.** The only shared state is the pre-existing positive cache
  (`ConcurrentHashMap.computeIfAbsent`). This was tested deterministically: 8 threads released by a
  `CountDownLatch` each perform 50 writes through one codec, for absent, present and failing
  providers, and every outcome is identical. This shows outcome consistency; it is not a proof of
  thread safety. The argument is structural: the change added no shared mutable state.
* **Providers whose answer changes over time.** Each write sees the current answer, as with the
  driver. A found codec is cached as in v1.0.1.

## Compatibility

* **MiMa** vs 1.0.0: no issues (see the verification table).
* **Generated code.** The F-01 and F-04 fixes are generated into user code by
  `CaseClassBsonWriter` and `CaseClassCodecGenerator` (inline macros). Measured with a two-module
  consumer (models and derivation in different modules), compiled against each jar and run on each
  jar:

  | compiled against | run on 1.0.1 | run on candidate |
  |---|---|---|
  | 1.0.1 | 1.0.1 behavior | **1.0.1 behavior** (fixes absent) |
  | candidate | candidate behavior | candidate behavior |

  Consequences: (1) users must **recompile** to get the fixes, and a dependency that derived codecs
  against 1.0.1 keeps 1.0.1 behavior; (2) code compiled against 1.0.2 does not require a 1.0.2
  runtime (it runs on the 1.0.1 jar), although only `1.0.2 ≥ compiled version` is a supported
  combination.
* **Artifact.** Same 114 entries as the published 1.0.1 jar; all classes major version 55
  (JVM 11); POM identical to 1.0.1's except the version; Apache-2.0; runtime dependencies
  `scala3-library_3` 3.3.9 and `mongo-scala-bson_3` 5.15.0.

## Verification (JDK 21.0.11 Corretto, local)

Default build: Scala 3.3.9, MongoDB driver 5.15.0. Log summary:
[verification-summary.txt](decisions/evidence/task-008/verification-summary.txt).

| # | Command | Exit | Result |
|---|---|---|---|
| 1 | `sbt clean compile Test/compile` | 0 | compiled |
| 2 | `sbt test` | 0 | 962 passed, 0 failed, 49 pending |
| 3 | `CI=true sbt clean compile` (`-Werror`) | 0 | no warnings |
| 4 | `sbt mimaReportBinaryIssues doc examples/compile "examples/runMain …QuickStartExample" benchmarks/Jmh/compile` | 0 | MiMa vs 1.0.0 clean (`mimaFailOnNoPrevious` on); Scaladoc generated; `QuickStartExample: all BSON assertions passed`; benchmarks compile |
| 5 | `sbt integrationTests/test` (Docker 29.5.0, `mongo:6.0.19`) | 0 | 143 passed, 0 failed, 1 pending |
| 6 | `scripts/generate-llms-full.sh --check` | 0 | up to date |
| 7 | `sbt ++3.3.1 test` | 0 | 962 passed, 49 pending |
| 8 | `sbt ++3.8.0 test` | 0 | 962 passed, 49 pending |
| 9 | `sbt -Dmongodb.version=5.7.0 clean test` | 0 | 962 passed, 49 pending |
| 10 | `sbt -Dmongodb.version=5.7.0 integrationTests/test` | 0 | 143 passed, 1 pending |
| — | `sbt scalafmtCheckAll scalafmtSbtCheck` on an LF copy of the tree (`core.autocrlf=true` makes the in-place check report every file) | 0 | formatted |
| — | `sbt package packageSrc packageDoc makePom` | 0 | candidate inspected (§ Compatibility) |
| — | `sbt "testOnly …regression.*"` | 0 | 370 passed, 49 pending |
| — | consumer probe and JMH characterization (scratch projects) | 0 | see evidence links above |

Not executed locally: other JDKs (CI only, by policy); Scala 3.4.3, 3.6.3, 3.7.1, 3.7.4 and 3.3.9
cross-runs other than the default build (CI matrix); drivers 5.9.2 and 5.12.0 (CI);
`sbt "scalafixAll --check"` (known broken, not a CI gate); coverage; the official `skills-ref`
validator (running its remote code was refused in this environment; a local check of the
published frontmatter rules passed).

## Conditions before publication

1. **Maintainer review and approval** of the cumulative diff and of the R-A/R-B conclusions
   (production code in `CaseClassBsonWriter` and `CaseClassCodecGenerator` is generated into every
   user's code).
2. **GitHub CI green on the exact commit that will be tagged**, including the `Documentation
   Checks` job and the full JDK × Scala and driver matrices: the PR head first, then the `push` run
   of the merge commit on `main`. Any later commit, documentation included, needs its own green run
   before it can be tagged.
3. **Release workflow approved and its environment prepared.** Review
   `.github/workflows/release.yml` ([§ Release mechanism](#release-mechanism-task-009)). Before its
   first run, create the `maven-central` environment with required reviewers and the four secrets.
   **This is a manual prerequisite the workflow cannot check**: if the environment does not exist,
   GitHub creates it on first use without reviewers, branch restriction or secrets, and the run
   then fails at key import with nothing uploaded. The workflow has never run; its first real run is
   the 1.0.2 release.
4. **Upload retries inside sbt-sonatype: accepted for 1.0.2** (maintainer decision, TASK-011),
   on condition that every Central Portal deployment is inspected before a failed upload is
   retried ([§ Upload retries](#upload-retries-inside-sbt-sonatype)).
5. All seven ADRs stay PROPOSED; nothing in 1.0.2 depends on them.

## Coverage instrumentation regression (TASK-011)

**Failure.** The first CI run of PR #95 (head `04c7d4c`, run 47790673399) passed 38 jobs and
failed `Code Coverage` (and therefore `All Tests Passed`). Reproduced locally under JDK 21 with the
job's command, `CI=true sbt clean coverage test coverageReport`:

```
CaseClassBsonWriter.scala:23:24  Skipping coverage instrumentation for large method body
`writeCaseClassDataImpl` (3170 tree nodes exceeds threshold 3000); compilation will continue but
no coverage data will be recorded for it.
```

`CI=true` adds `-Werror`, so the warning fails compilation. v1.0.1 passed this job: TASK-008 added
the `Map[String, Float]` and `Iterable[Float]` branches (F-01) inside `writeCaseClassDataImpl`, and
the coverage job had not been run locally (it was listed under "Not executed locally").

**Correction.** Those two branches, which TASK-008 added and which form one responsibility (the
F-01 per-field-write `Float` container encoding), were moved unchanged into two private
macro-expansion-time helpers, `writeFloatMapField` and `writeFloatIterableField`, in the same
object. `writeCaseClassDataImpl` now calls them where the quotes used to be. The quoted code is
textually identical apart from indentation; the helpers run inside the compiler during expansion
and generated code never calls them. No setting changed: `-Werror`, the coverage thresholds
(`coverageMinimumStmtTotal := 50`, `coverageFailOnMinimum := true`), the absence of coverage
exclusions and the CI jobs are as before.

**Evidence** ([task-011](decisions/evidence/task-011/)):

| Check | Result |
|---|---|
| CI coverage command after the change | 0 "Skipping coverage" diagnostics; 962 passed, 0 failed, 49 pending; statement 84.87 %, branch 80.04 %; reports written. `writeCaseClassDataImpl`, its lambdas and both helpers carry instrumented statements in `scoverage.xml` (the compiler reports a node count only above the limit, so none is recorded) |
| Generated code: whole build disassembled (`javap -c -p`), before vs after, with a before-vs-before control build | Control identical (deterministic build). After: examples and benchmarks identical; in the library only `CaseClassBsonWriter$` differs (two new private methods; public methods unchanged). 11 of 4,074 test classes differ, all by compiler ordering only: 4 by the choice between two equivalent `CanEqual` givens in test assertions, 7 sealed-trait codecs by a permutation of their subtype list (built with `children.toSet`; it feeds a map keyed by discriminator, so encoding and decoding are unchanged). No class with code generated by `CaseClassBsonWriter` differs |
| Two-module consumer probe (TASK-008 sources), compiled against published 1.0.1 / pre-change / post-change, run on 1.0.1 and post-change | Post-change output identical to the pre-change candidate and to the TASK-008 record; 1.0.1-compiled code keeps 1.0.1 behavior on the new jar; code compiled against the new jar runs on 1.0.1 (no new runtime linkage) |
| Full JDK 21 baseline | see [verification-summary.txt](decisions/evidence/task-011/verification-summary.txt): unit 962 / 49 pending on Scala 3.3.9, 3.3.1, 3.8.0 and driver 5.7.0; integration 143 / 1 pending on drivers 5.15.0 and 5.7.0; MiMa vs 1.0.0 clean; `-Werror` clean; Scaladoc; formatting; examples and `QuickStartExample`; JMH compile; `llms-full.txt` up to date |

**Performance.** No runtime change: the generated runtime code is identical (above), so no
benchmark was rerun and no performance claim is made. The extra cost is two method calls inside
the compiler per `Float` container field, during macro expansion.

## Remaining known defects (unchanged in 1.0.2)

UUID representation by position (ADR-001); `List[Option[T]]`/`Map[String, Option[T]]` fail on
encode (ADR-003); `Byte`/`Short`/`Char` truncation on read (ADR-002); non-`List`/`Seq`/`Vector`/
`Set` collection kinds (ADR-004); `Option` constructor defaults not applied on read (ADR-005);
`@BsonEnum` has no effect (ADR-006); `BsonCodec.derived` resolves no registry codecs (ADR-007); a
nested type sharing the root's simple name; named-argument `@BsonProperty(key = …)` crashes the
macro; `MongoFieldMapper` ignores `@BsonId`; whether a `java.lang.Float`-only codec should govern
`Float` container positions (undefined, MSC-P0-03). The 49 pending regression tests stay linked to
their finding IDs through `KnownDefects.knownDefect`.

## Repository hygiene

* No credentials, tokens, personal e-mail addresses or absolute local paths in the changes (scanned);
  no build output among the untracked files.
* Evidence folders total about 430 KB. `evidence/task-006/out-v101.txt` was byte-identical to
  `out-published101.txt` (reconfirmed with `cmp` in TASK-010) and was removed in TASK-010 by a
  normal commit; it stays in history at `75d5c06`. `out-pre004.txt` and `out-task004.txt` differ
  from the others (62 and 152 lines) and back the "18 cells" comparison in `TECHNICAL_AUDIT.md`:
  kept. Context7 already excludes `docs/architecture`.
* `AGENTS.md` and `CLAUDE.md` are committed in `f9f9066`.

## Release mechanism (TASK-009)

### What happened before

* **1.0.0 and 1.0.1 were published from a local machine.** `main` and both tags have never
  contained a release workflow, and GitHub records no tag-triggered run. In both cases the artifacts
  reached Maven Central 6–10 minutes after the annotated tag was created (1.0.0: tag 13:49 UTC, files
  13:55; 1.0.1: tag 23:15 UTC, files 23:25). The published 1.0.1 sources are identical to the
  `v1.0.1` tag. The exact command used is not recorded anywhere in the repository. `build.sbt`
  stages through sbt-sonatype (`publishTo := sonatypePublishToBundle`) and reads
  `~/.sbt/sonatype_credentials`, which fits `publishSigned` plus an sbt-sonatype upload.
* **1.0.0 publication problems** (commits `4f5709c`, `8e85352`): a build compiled with Scala 3.7.4
  produced TASTy that 3.3.x consumers cannot read. The published 1.0.0 jar is the corrected one
  (TASTy "Scala 3.3.8", class major version 55); the 3.7.4 build never reached Central. Separately,
  the passphrase of the old signing key `268599B76CCD8B4C` was lost, and releases since 1.0.0 are
  signed with `BFB521DFD5035C54`.
* **The workflow on `reposition-post-driver-5.7`** (`13e51a8`, never merged) runs `sbt ci-release` on
  any `v*` tag push with JDK 17. Useful parts: full-history checkout and the four secret names.
  Unsafe parts: cross-publishing by default, publication on a mere tag push, and no CI or version
  checks.

### Why not `sbt ci-release`

Read from the sources of sbt-ci-release 1.12.1 (`CiReleasePlugin.scala`) and confirmed in this build:

* On a tag it runs `; clean`, then `$CI_RELEASE` (default **`+publishSigned`**; here
  `print ThisBuild/cireleasePublishCommand` prints `+publishSigned`), then `$CI_SONATYPE_RELEASE`
  (default **`sonaRelease`**).
* `+publishSigned` builds root once for each of the 7 `crossScalaVersions` (3.3.1 … 3.8.0) into the
  same `mongoscala3codec_3` coordinates, and the plugin sets `withOverwrite(true)`, so the last build
  (3.8.0, JVM 17 bytecode, newer TASTy) is what remains staged.
* `sonaRelease` (sbt's built-in Central support) uploads `target/sona-staging`, but this build stages
  to `target/sonatype-staging/<version>` (sbt-sonatype), because the plugin keeps a `publishTo` the
  build sets.
* Without a tag ref it treats the build as a snapshot, and with a snapshot version this build's
  `root/publishTo` becomes `central-snapshots` (printed: `https://central.sonatype.com/repository/maven-snapshots/`).
  Without secrets it prints "doing nothing" and succeeds.

`CI_RELEASE=publishSigned` alone would remove the cross-build, but the staging mismatch and the
implicit tag/snapshot logic would remain. The workflow therefore calls the underlying tasks
explicitly.

### The workflow (`.github/workflows/release.yml`)

| Concern | How it is handled |
|---|---|
| Trigger | `workflow_dispatch` only, with a `tag` input; the job runs only when dispatched from `main` |
| Approval | job environment `maven-central` (required reviewers, configured by the maintainer) **and** manual "Publish" in the Central Portal (upload is `USER_MANAGED`) |
| Tag / commit / version agreement | tag matches `v<x.y.z>`, is annotated, HEAD is the tagged commit and is on `origin/main`, the tree is clean, `print version` equals the tag without `v` |
| CI for the exact commit | a successful `Test Scala Library` push run for that SHA (GitHub API, `actions: read`) |
| Snapshots | a non-tag or dirty version contains `+…-SNAPSHOT`, so the version check fails; `root/publishTo` must be the local bundle for that version |
| One Scala version | `scalaVersion` must be 3.3.9; `publishSigned` without `+`; the bundle check requires TASTy "Scala 3.3.9" and the POM's `scala3-library_3` 3.3.9 |
| JVM 11 target | unchanged build (`-Xtarget:11` for Scala < 3.8); the bundle check requires class major version 55 only |
| Modules | only `root` publishes (`integrationTests`, `examples`, `benchmarks` have `publish / skip := true`; root aggregates nothing); the bundle check rejects any other module |
| Sources / docs | `-sources.jar` and `-javadoc.jar` required, every artifact signed (`.asc`) |
| Duplicates | refuses a version whose POM is already on `repo1.maven.org` (it cannot see deployments pending in the Central Portal: checked by hand, runbook step 9); `concurrency` group `release-maven-central`, never cancelled; the workflow never re-runs the upload step, but sbt-sonatype retries a failed upload request internally ([§ Upload retries](#upload-retries-inside-sbt-sonatype)) |
| Signing | existing sbt-pgp key `BFB521DFD5035C54`; the key is imported from `PGP_SECRET` the same way sbt-ci-release does it; the passphrase is read from `PGP_PASSPHRASE` by sbt-pgp |
| Upload | existing sbt-sonatype 3.12.2 with `sonatypeCentralHost`: `sonatypeCentralUpload` |
| Permissions | `contents: read`, `actions: read` |
| JDK | 21 (Temurin) |

**Secrets** (environment `maven-central`; names only, never their values):

| Secret | Purpose |
|---|---|
| `PGP_SECRET` | base64 of the ASCII-armoured private key `BFB521DFD5035C54` (`gpg --armor --export-secret-keys BFB521DFD5035C54 \| base64 -w0`) |
| `PGP_PASSPHRASE` | that key's passphrase |
| `SONATYPE_USERNAME` | Central Portal user token, name part |
| `SONATYPE_PASSWORD` | Central Portal user token, password part |

`GITHUB_TOKEN` is provided automatically. The secret names could not be listed with the available
token (HTTP 403), so their presence is unverified.

**Failed or partial runs.** Before the upload step nothing has left the runner: fix the cause and
dispatch again. If the upload step started, whatever the outcome (failed, cancelled or timed out),
do not re-run or re-dispatch before inspecting
https://central.sonatype.com/publishing/deployments. Every deployment of the version must be
accounted for: wait for one in PENDING, VALIDATING or PUBLISHING to settle; drop one in FAILED, or
one in VALIDATED that you do not want. Re-dispatch only when no deployment for the version remains.
A version published to Maven Central is permanent. Fix it with a new patch version, never by
re-uploading.

### Upload retries inside sbt-sonatype

Read from the sbt-sonatype 3.12.2 sources (TASK-010). `sonatypeCentralUpload` uploads with
publishing type `USER_MANAGED` (confirmed: nothing is published without the Portal's **Publish**
button) and reads the token from `SONATYPE_USERNAME`/`SONATYPE_PASSWORD`. But
`SonatypeCentralClient.uploadBundle` wraps the upload POST in `retryRequest(…, 60)`: any failure
other than HTTP 400, 401 or 403 (a 5xx, a connection reset or a read timeout) is retried up to 60
times with a back-off capped at 30 s. The requirement "no automatic upload retries" therefore holds
for the workflow, not for the plugin.

Consequence: if the Portal accepts an upload but the response is lost, a retry creates a **second
deployment of the same bundle**. Both stay held (`USER_MANAGED`) and carry identical files, so no
wrong or unapproved artifact can reach Maven Central; the maintainer must drop the extras and
publish one.

**Decision (maintainer, TASK-011): accepted for 1.0.2.** The publication mechanism stays
`sonatypeCentralUpload`; no custom uploader. Condition: before any failed or interrupted release
run is retried, every Central Portal deployment of the version is inspected and accounted for
([Failed or partial runs](#the-workflow-githubworkflowsreleaseyml)), and at publication exactly one
deployment is published (runbook step 12).

**Not verifiable without publishing:** gpg import and signing with the real key, Central Portal
authentication, and the upload and validation itself. The workflow has never run. The first run is
the real release, which is held for manual publication.

### Local verification (TASK-009, JDK 21.0.11, no publishing command run)

| Command | Exit | Result |
|---|---|---|
| `sbt "print version" "print scalaVersion" "print root/crossScalaVersions" "print ThisBuild/publishTo" "print root/publishTo" …` | 0 | snapshot version → `publishTo` = central snapshots; scalaVersion 3.3.9; 7 cross versions; `integrationTests`/`examples`/`benchmarks` `publish/skip` = true; signing key `BFB521DFD5035C54` |
| `sbt projects "print ThisBuild/cireleasePublishCommand" 'set ThisBuild / version := "1.0.2"' "print ThisBuild/publishTo" "print root/sonatypeBundleDirectory" "show root/packagedArtifacts"` (`CI_RELEASE` unset) | 0 | `+publishSigned`; `publishTo` = `sonatype-local-bundle` → `target/sonatype-staging/1.0.2`; artifacts: pom, jar, sources, javadoc of `mongoscala3codec_3` 1.0.2 only |
| `sbt 'set ThisBuild / version := "1.0.2"' package packageSrc packageDoc makePom` then `scripts/check-release-artifacts.sh target/scala-3.3.9 1.0.2` | 0 / 0 | `OK: … Apache-2.0, Scala 3.3.9, class major version 55, 75 classes` |
| `scripts/check-release-artifacts.sh` negative cases | 1 each | rejects: unsigned bundle, extra module, second version, jar built by Scala 3.3.8 (published 1.0.0), POM with `scala3-library_3` 3.8.0, SNAPSHOT version, stray file |
| workflow version guard, run locally against `set ThisBuild / version := …` | — | `1.0.2` accepted; `1.0.2+1-abcdef12-SNAPSHOT` rejected (version and `publishTo`) |
| YAML parse of all workflows (PyYAML) | 0 | valid; `release.yml` triggers: `workflow_dispatch` only |
| `bash -n scripts/check-release-artifacts.sh` | 0 | syntax OK (shellcheck not installed) |

Not run on purpose: `publish`, `publishSigned`, `publishLocal`, `ci-release`, and any Central Portal
command. No production source, test or build setting changed in TASK-009, so the TASK-008 test
baseline stands.

### TASK-010 review and verification (JDK 21.0.13 Temurin, in a container; no publishing command run)

No production source, test or build setting changed, so the TASK-008 test baseline stands.

| Check | Result |
|---|---|
| `release.yml` read against the TASK-010 list | `workflow_dispatch` only, job gated on `refs/heads/main`; tag input validated before use and passed to shell only through `env`; annotated tag, on `main`, clean tree, successful `push` run of `test.yml` for the exact SHA; sbt version must equal the tag (a SNAPSHOT fails); Scala 3.3.9; `publishSigned` without `+`; one module; JVM 11 bytecode; `permissions: contents: read, actions: read`; secrets only in `env` of the steps that need them, nothing echoes them; environment `maven-central`; `USER_MANAGED` upload. Open point: [§ Upload retries](#upload-retries-inside-sbt-sonatype) |
| sbt-sonatype 3.12.2 sources | `sonatypeCentralUpload` = `USER_MANAGED`; credentials from `SONATYPE_USERNAME`/`SONATYPE_PASSWORD`; upload request retried up to 60 times on non-4xx failures |
| `actionlint` 1.7.7 (with shellcheck) on `release.yml` and `test.yml` | 0 findings |
| `shellcheck` 0.10.0 on `scripts/check-release-artifacts.sh` | 0 findings |
| `sbt "print version" "print scalaVersion" "print ThisBuild/cireleasePublishCommand"` on a dirty copy | `1.0.1+8-…-SNAPSHOT`, `3.3.9`, `+publishSigned` (why `ci-release` is not used) |
| `set ThisBuild / version := "1.0.2"`, `print root/publishTo`, `package packageSrc packageDoc makePom` | `sonatype-local-bundle` → `target/sonatype-staging/1.0.2`; four artifacts of `mongoscala3codec_3` only |
| `check-release-artifacts.sh` on the candidate, plain and as a signed bundle | `OK: … Apache-2.0, Scala 3.3.9, class major version 55, 75 classes` |
| `check-release-artifacts.sh` negative cases | exit 1 for each: unsigned jar, extra module, stray file, second version, SNAPSHOT version, POM `scala3-library_3` 3.8.0, non-Apache licence, missing javadoc jar, a class of major version 61 |
| `scripts/generate-llms-full.sh --check` | up to date (the generator now keeps a prepared, unpublished version such as `[1.0.2]`) |
| relative links and anchors in the changed Markdown files | 0 broken |
| `git diff --check` | clean |

## Publication runbook

Each **[APPROVAL]** step needs an explicit maintainer decision. Never paste secrets into commands,
issues or logs.

**Ordering rule.** The tag must point at a commit whose own CI run passed. Therefore everything
that belongs in the release, the final CHANGELOG heading included, is committed **before** the last
CI run, and nothing is changed between that run and the tag. A change found after CI, even in
documentation, goes in a new commit that must pass CI again (on the PR, then on `main`) before it
can be tagged. Only stable installation docs (step 17) change after publication.

Steps 1–5 were completed in TASK-009/TASK-010; TASK-011 returned to step 6 with a new commit.

1. **Review** — `git log --oneline v1.0.1..origin/release/1.0.2` (TASK-001–008 in six commits,
   then the TASK-009 and TASK-010 commits) and `git diff v1.0.1..origin/release/1.0.2 --stat`.
   Read this file and `RELEASE_NOTES_1.0.2_DRAFT.md`.
2. **Approve the release automation** **[APPROVAL]** — `.github/workflows/release.yml` and
   `scripts/check-release-artifacts.sh`. The upload retries were accepted in TASK-011
   ([§ Upload retries](#upload-retries-inside-sbt-sonatype)).
3. **Finalize the release content on `release/1.0.2`** — `CHANGELOG.md` heading `## [1.0.2]`
   (no date: the publication date is not known when CI runs; Maven Central and the GitHub release
   record it), `scripts/generate-llms-full.sh` run. README badge, install snippets, `llms.txt`
   coordinates and the Agent Skill stay at 1.0.1.
4. **Push** **[APPROVAL]** — `git push origin release/1.0.2`.
5. **Pull request** **[APPROVAL]** — `release/1.0.2` → `main`. CI (`Test Scala Library`) runs on
   pull requests and on pushes to `main`.
6. **CI green on the PR head** — every job, including `All Tests Passed` and `Documentation
   Checks`; do not rely on a green aggregate alone if a job was skipped. Any fix is a new commit on
   the branch and this step repeats.
7. **Merge** **[APPROVAL]** — merge the PR into `main` without editing files in the merge. Wait for
   the `Test Scala Library` **push** run on the resulting commit of `main` to succeed: the release
   workflow refuses a tag whose commit lacks it. Note that SHA:
   `git fetch origin && git rev-parse origin/main` right after the merge, and confirm it under
   Actions → Test Scala Library (event `push`, status success).
8. **No changes after CI** — if anything still has to change, return to step 3 with a new PR; the
   tag goes on the commit of that PR's merge once its own push run passes.
9. **Prepare the environment, once** **[APPROVAL]** — see
   [§ Manual prerequisites](#manual-prerequisites-maven-central-environment). Check in
   https://central.sonatype.com/publishing/deployments that no deployment for 1.0.2 exists.
10. **Tag** **[APPROVAL]** — `git fetch origin`, then
    `git tag -a v1.0.2 -m "Release 1.0.2" <SHA from step 7>` and `git push origin v1.0.2`. Tag
    that SHA even if `main` has moved on since. Pushing the tag publishes nothing.
11. **Run the workflow** **[APPROVAL]** — Actions → Release → Run workflow → branch `main`, tag
    `v1.0.2` (or `gh workflow run release.yml --ref main -f tag=v1.0.2`). Approve the
    `maven-central` environment when asked. The run ends with the deployment uploaded and
    validated, **not published**. If it fails after the upload step started, follow
    [Failed or partial runs](#the-workflow-githubworkflowsreleaseyml) before anything else.
12. **Publish** **[APPROVAL]** — in https://central.sonatype.com/publishing/deployments, check that
    exactly one deployment for 1.0.2 exists (drop any duplicate first), that
    `io.github.mbannour.MongoScala3Codec-1.0.2` lists exactly
    `mongoscala3codec_3-1.0.2{.jar,-sources.jar,-javadoc.jar,.pom}` with signatures, then press
    **Publish**. This is irreversible.
13. **Confirm availability** — wait until
    `https://repo1.maven.org/maven2/io/github/mbannour/mongoscala3codec_3/1.0.2/mongoscala3codec_3-1.0.2.pom`
    returns 200 (typically minutes, sometimes longer).
14. **Inspect the published artifact** — download the jar, sources, javadoc and POM into one
    directory, then run `scripts/check-release-artifacts.sh <dir> 1.0.2`. Expect
    `OK: … Scala 3.3.9, class major version 55`.
15. **Clean consumer** — new sbt projects with `scalaVersion := "3.3.1"` and `"3.8.0"`, depending
    on `"io.github.mbannour" %% "mongoscala3codec" % "1.0.2"` and
    `"org.mongodb.scala" %% "mongo-scala-driver" % "5.15.0"`. Copy `QuickStartExample.scala` in and
    `sbt run`. Expect `QuickStartExample: all BSON assertions passed`.
16. **GitHub release** **[APPROVAL]** — `gh release create v1.0.2 --title "1.0.2" --notes-file <notes>`,
    where the notes are `RELEASE_NOTES_1.0.2_DRAFT.md` without the draft banner.
17. **Stable installation docs** **[APPROVAL]**, only after step 13 — README badge and install
    snippets, `llms.txt`, `skills/mongodb-scala3/SKILL.md` (`latest-release` and coordinates),
    `docs/QUICKSTART.md`, and "unreleased (1.0.2)" changed to "since 1.0.2". Run
    `scripts/generate-llms-full.sh` (CI checks it), via a PR.
18. **Context7** **[APPROVAL]**, after `context7.json` is on `main` — https://context7.com/add-library
    → GitHub → `https://github.com/mbannour/MongoScala3Codec`. Optionally claim the library at
    `https://context7.com/mbannour/MongoScala3Codec/admin` ("Claim to manage" adds `url` and
    `public_key` to `context7.json` in a reviewed commit). Refresh after step 17. Validate by
    querying the library in Context7 and checking that no `docs/architecture` page appears. Until
    then, call it "configured, not indexed".

## Manual prerequisites: `maven-central` environment

Done by a repository admin in the GitHub web UI; the workflow cannot create, check or repair any
of it. Never paste a secret value into an issue, PR, commit, log or chat.

1. **Settings → Environments → New environment** → name exactly `maven-central`.
2. **Required reviewers**: enable and add at least one maintainer (available for public
   repositories on every plan; private repositories need a paid plan). Optionally enable
   *Prevent self-review*.
3. **Deployment branches and tags** → *Selected branches and tags* → add the branch rule `main`
   (the workflow runs from `main`; the tag is only an input).
4. **Environment secrets** → *Add secret*, one per name:
   * `PGP_SECRET` — output of `gpg --armor --export-secret-keys BFB521DFD5035C54 | base64 -w0`,
     run on the maintainer's machine and pasted directly into the form.
   * `PGP_PASSPHRASE` — that key's passphrase.
   * `SONATYPE_USERNAME`, `SONATYPE_PASSWORD` — a Central Portal user token
     (https://central.sonatype.com → *View Account* → *Generate User Token*), not the account
     login.
5. Do not also define these four as repository secrets, so that only the protected environment
   can read them.
6. Verify in the UI that the environment lists the reviewers, the `main` rule and four secrets.
