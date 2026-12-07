# MongoScala3Codec 1.0.2 — release readiness (TASK-008)

> Maintainer material. Local review of the uncommitted working tree on top of `v1.0.1`
> (`43aeb95`), 2026-12-07, JDK 21 only. Nothing has been committed, pushed, tagged or published.
> GitHub CI has not run on this content.

## Decision

**CONDITIONAL GO**: locally verified and ready for a maintainer-approved commit, push and CI run.
Publication additionally depends on the conditions in [§ Conditions](#conditions-before-publication).

| Concern | Status | Evidence |
|---|---|---|
| R-A — lookup failure taken as "no `float` codec" | **Resolved** (option B: absence only from the `CodecProvider` contract) | `FloatLookupFailureSpec`; [spec-before-after.txt](decisions/evidence/task-008/spec-before-after.txt) |
| R-B — negative-result cache | **Resolved by removal**; lookup scoped to one field write | [float-probe-benchmark.txt](decisions/evidence/task-008/float-probe-benchmark.txt) |
| Historical BSON | Unchanged for every representation that encoded in 1.0.1 | [consumer-matrix-output.txt](decisions/evidence/task-008/consumer-matrix-output.txt); `compatibility` specs |
| Binary / macro compatibility | MiMa clean vs 1.0.0; generated code references no new library symbol | § Compatibility |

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

Not executed locally: other JDKs (CI only, by policy); Scala 3.4.2, 3.6.3, 3.7.1, 3.7.4 and 3.3.9
cross-runs other than the default build (CI matrix); drivers 5.9.2 and 5.12.0 (CI);
`sbt "scalafixAll --check"` (known broken, not a CI gate); coverage; the official `skills-ref`
validator (running its remote code was refused in this environment; a local check of the
published frontmatter rules passed).

## Conditions before publication

1. **Maintainer review and approval** of the cumulative diff and of the R-A/R-B conclusions
   (production code in `CaseClassBsonWriter` and `CaseClassCodecGenerator` is generated into every
   user's code).
2. **GitHub CI green** on the pushed commit, including the new `Documentation Checks` job and the
   full JDK × Scala and driver matrices.
3. **Release mechanism decided.** `main` has no tag-triggered release workflow. `release.yml`
   exists only on the unmerged branch `reposition-post-driver-5.7`, AGENTS.md states that releases
   are made by `sbt-ci-release` from tags, and `build.sbt` also reads
   `~/.sbt/sonatype_credentials`. Whatever is used, the release build **must not cross-publish**:
   with `ThisBuild / crossScalaVersions` holding seven Scala versions, `sbt ci-release`'s default
   `+publishSigned` builds the same `_3` artifact seven times (3.8.0 targets JVM 17). Publish from
   the default `scalaVersion` (3.3.9) only, for example with `CI_RELEASE=publishSigned`, and verify
   the published jar (step 9 of the runbook).
4. All seven ADRs stay PROPOSED; nothing in 1.0.2 depends on them.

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
* Evidence folders total about 490 KB. Recommendation, not done: in `evidence/task-006`, keep
  `out-published101.txt`, `out-fixed.txt`, `spec-by-revision.txt`, `T6.scala` and the build file, and
  drop `out-v101.txt`, `out-pre004.txt` and `out-task004.txt` (equal to or superseded by the others,
  as `BUILD_BASELINE.md` records), or move all evidence out of the published tree. Context7 already
  excludes `docs/architecture`.
* `AGENTS.md` and `CLAUDE.md` are new and untracked; committing them is a maintainer decision.

## Publication runbook

Each **[APPROVAL]** step needs an explicit maintainer decision. Commands are those of this
repository. Never paste secrets into commands or logs.

1. **Review** — `git status`, `git diff --stat v1.0.1`, `git diff v1.0.1 -- src/main`, and the
   untracked list (`git status --untracked-files=all`). Read this file and
   `RELEASE_NOTES_1.0.2_DRAFT.md`.
2. **Organize commits** **[APPROVAL]** — on a branch such as `release/1.0.2` (the 1.0.1 release
   came through PR #91), for example: (a) F-04 map decoding + `MapValueDecodingSpec`; (b) F-01
   `Float` containers, TASK-006/TASK-008 lookup + `FloatContainerSpec`,
   `FloatCustomCodecCompatibilitySpec`, `FloatLookupFailureSpec`; (c) regression suites and the
   integration spec; (d) Scaladoc and user-documentation corrections; (e) AI material (`llms.txt`,
   `llms-full.txt`, script, `skills/`, `context7.json`, `QuickStartExample`) and the CI
   `docs-check` job; (f) `docs/architecture/` and evidence; (g) `AGENTS.md`/`CLAUDE.md` if wanted.
   Before committing (b): `sbt "testOnly io.github.mbannour.mongo.codecs.regression.*"`.
3. **Push** **[APPROVAL]** — `git push -u origin release/1.0.2`, then open a PR to `main`. Do not
   push to `main` directly.
4. **CI** — the `Test Scala Library` workflow runs on the PR.
5. **Verify CI** — `gh pr checks <PR>`. All jobs, including `All Tests Passed` and
   `Documentation Checks`, must succeed. Merge **[APPROVAL]**.
6. **Prepare the version** — the version comes from the git tag (sbt-dynver via `sbt-ci-release`);
   no version file changes. In a release commit on `main` (or in the PR): rename `## [Unreleased]`
   to `## [1.0.2] - <date>` in `CHANGELOG.md`, and keep README installation snippets and the
   release badge at 1.0.1 until step 9 succeeds.
7. **Tag** **[APPROVAL]** — on the merged commit: `git tag -a v1.0.2 -m "Release 1.0.2"` and
   `git push origin v1.0.2`.
8. **Publish** **[APPROVAL]** — by the mechanism chosen for condition 3. With `sbt-ci-release` on a
   tag checkout: `CI_RELEASE=publishSigned sbt ci-release`, with `PGP_PASSPHRASE`, `PGP_SECRET`,
   `SONATYPE_USERNAME` and `SONATYPE_PASSWORD` from secrets. Not `+publishSigned`. Not run in TASK-008.
9. **Verify availability** — `https://repo1.maven.org/maven2/io/github/mbannour/mongoscala3codec_3/maven-metadata.xml`
   lists 1.0.2. Download the jar and check: classes major version 55 (`javap -v … | grep "major version"`),
   POM dependencies `scala3-library_3` 3.3.9 and `mongo-scala-bson_3`, and that a Scala 3.3.1
   consumer compiles against it.
10. **Update version-specific docs** **[APPROVAL]** — README badge and install snippets, `llms.txt`,
    `skills/mongodb-scala3/SKILL.md` (`latest-release`, coordinates), `docs/QUICKSTART.md`; turn
    "unreleased (1.0.2)" wording into "since 1.0.2"; run `scripts/generate-llms-full.sh` (CI checks it).
11. **GitHub release** **[APPROVAL]** — create it from tag `v1.0.2` with the text of
    `RELEASE_NOTES_1.0.2_DRAFT.md` minus the draft banner.
12. **Context7** **[APPROVAL]**, after `context7.json` is on the default branch: open
    `https://context7.com/add-library`, GitHub tab, submit `https://github.com/mbannour/MongoScala3Codec`.
    Optionally claim ownership: `https://context7.com/mbannour/MongoScala3Codec/admin` → "Claim to
    manage". That adds `url` and `public_key` to `context7.json` through a normal reviewed commit,
    then "Claim Library". Refresh from the library page after the docs update in step 10. Confirm in
    the Context7 UI that `docs/architecture/` is absent. Until then, describe it as "configured, not
    indexed".
13. **Clean consumer** — a new sbt project with `scalaVersion := "3.3.1"` (and one with 3.8.0) and
    `"io.github.mbannour" %% "mongoscala3codec" % "1.0.2"` from Maven Central: compile and run
    `QuickStartExample.scala` (it needs no database); expect
    `QuickStartExample: all BSON assertions passed`.
