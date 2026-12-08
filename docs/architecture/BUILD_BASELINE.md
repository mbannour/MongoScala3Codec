# Build and test baseline

> **Audited revision:** `43aeb95a288c4bec11fd7ef8ed17cfab6f13d0ac` (tag `v1.0.1`), clean working
> tree, executed 2026-12-06. Results are from that run only; re-run before relying on them.

## Environment

| Item | Value |
|---|---|
| OS | Linux 6.18 (WSL2) |
| JDK | Amazon Corretto 21.0.11 |
| sbt | launcher from `/usr/bin/sbt`, project `sbt.version=1.12.15` |
| Docker | 29.5.0 (used by Testcontainers) |
| MongoDB server (integration) | `mongo:6.0.19`, pinned in the integration specs |
| Git | `core.autocrlf=true` in this checkout (see note on formatting) |
| `CI` env var | unset for the main run (so no `-Werror`), set for the CI-mode compile |

Only the JDK 21 / Scala 3.3.9 / driver 5.15.0 cell was run locally. The Scala × JDK and driver
matrices were **not** re-run; they are defined in `.github/workflows/test.yml` and their CI
results were not inspected by this audit.

## Commands and results

All commands run from the repository root with `sbt -batch`. No dependencies were added and no
files in the repository were changed to run them.

| # | Command | Exit | Time | Result |
|---|---|---|---|---|
| 1 | `sbt scalafmtCheckAll scalafmtSbtCheck` | **1** | 29 s | 21 main + 36 test files reported unformatted — **environment artifact**, see #10 |
| 2 | `sbt clean compile Test/compile` | 0 | 115 s | Compiles. Warnings: malformed `-Wconf` (B-02); one unused private member in `ModelEvolutionCompatibilitySpec.scala:75` |
| 3 | `sbt test` | 0 | 10 s | **592 tests, 592 succeeded, 0 failed, 0 canceled, 0 ignored, 0 pending** |
| 4 | `sbt examples/compile` | 0 | 25 s | Compiles (not part of CI) |
| 5 | `sbt "benchmarks/Jmh/compile"` | 0 | 19 s | Compiles. Benchmarks were **not run** |
| 6 | `sbt doc` | 0 | 18 s | Scaladoc generated (doc warnings are suppressed by `build.sbt:135-138`) |
| 7 | `sbt mimaReportBinaryIssues` | 0 | 14 s | No binary issues against 1.0.0 |
| 8 | `sbt "scalafixAll --check"` | **1** | 19 s | `.scalafix.conf:9-10`: options `useScala3ImportSyntax` and `wildcardSymbol` rejected (B-01). Pre-existing; scalafix is not in CI |
| 9 | `sbt integrationTests/test` | 0 | 124 s | **135 tests, 135 succeeded, 0 failed, 0 canceled, 0 ignored, 0 pending**; 5 deprecation warnings in integration test sources |
| 10 | `sbt scalafmtCheckAll scalafmtSbtCheck` in a fresh clone with `core.autocrlf=false` | 0 | — | Formatting passes on LF line endings: #1 is caused by CRLF conversion in this checkout (B-03) |
| 11 | `CI=true sbt compile` in the same LF clone | 0 | 26 s | Main sources compile under `-Werror` |

Not executed:

* Cross-Scala (`+test`) and the driver matrix (`-Dmongodb.version=…`) — too expensive for an audit,
  and already defined in CI.
* `sbt clean coverage test coverageReport` — coverage percentage was not measured.
* JMH benchmark runs, including `scripts/verify_benchmarks.sh` (it runs a short benchmark).

## Existing warnings and failures summary

| Item | Kind | Pre-existing | Notes |
|---|---|---|---|
| scalafix config invalid | failure (local only) | yes | B-01 |
| `-Wconf` parse failure | warning | yes | B-02 |
| CRLF format failures | failure (environment) | yes | B-03; passes on LF |
| Unused private `codecFor` in a test | warning | yes | Test sources do not use `-Werror` |
| 5 deprecations in integration tests | warning | yes | Not investigated |

No test failed. No baseline failure was fixed.

## Behavior probes

To check suspected defects without touching the repository, a throwaway sbt project was built in
a scratch directory outside the repository. It compiled the **unchanged** `src/main/scala` of the
audited revision (Scala 3.3.9, `-Yretain-trees -Xcheck-macros`, `mongo-scala-bson` 5.17.0) and ran
small programs against `org.mongodb.scala.MongoClient.DEFAULT_CODEC_REGISTRY` (driver 5.15.0),
using the library's own `RegistryBuilder` and `CodecTestKit`. The probe code is not committed;
each probe should become a regression test in the task that fixes it (see
[IMPLEMENTATION_BACKLOG.md](IMPLEMENTATION_BACKLOG.md)).

| Probe | Model / input | Observed | Finding |
|---|---|---|---|
| uuid-plain-encode | `PlainUuid(u: UUID)` | `{"u": "00000000-0000-0000-0000-000000000001"}` | F-02 |
| uuid-option-encode | `OptUuid(u: Option[UUID])` | `IllegalArgumentException: No codec found for type: java.util.UUID` | F-02 |
| uuid-list-encode | `ListUuid(us: List[UUID])` | same | F-02 |
| uuid-option-decode-string | `{"u": "<uuid>"}` → `OptUuid` | `OptUuid(Some(…))` | F-02 |
| float-option / -list / -map round trip | `Option[Float]`, `List[Float]`, `Map[String, Float]` | `IllegalArgumentException: No codec found for type: float` | F-01 |
| short-option, char-option, byte-list round trip | `Option[Short]`, `Option[Char]`, `List[Byte]` | OK | — |
| map-key-equals-sibling-field | `MapKeyClash(count: String, m: Map[String, Int])` | `BsonInvalidOperationException: readString can only be called when CurrentBSONType is STRING, not when CurrentBSONType is INT32` (decode and round trip) | F-04 |
| byte-out-of-range-decode | `{"b": 300}` → `ByteField(b: Byte)` | `ByteField(44)` | F-05 |
| short-out-of-range-decode | `{"s": 70000}` → `ShortField(s: Short)` | `ShortField(4464)` | F-05 |
| null-string-encode | `StrField(null)` | `IllegalArgumentException: value can not be null` | F-13 |
| option-with-some-default-missing | `{}` → `OptDefault(o: Option[Int] = Some(5))` | `OptDefault(None)` | F-12 |
| indexedseq round trip | `IdxSeq(xs: IndexedSeq[Int])` | `RuntimeException: Error casting field xs. Expected: …IndexedSeq[scala.Int], Actual: …$colon$colon` | F-11 |
| java-bigdecimal round trip | `JBig(d: java.math.BigDecimal)` | OK | — |
| bytes decode | `Bytes(b: Array[Byte])` | OK, `List(1, 2)` | — |
| instant round trip | `WithInstant(i: Instant)` | OK | — |
| map-of-option-encode | `MapOpt(m: Map[String, Option[Int]])` | `IllegalArgumentException: No codec found for sealed trait: scala.Option` | F-03 |
| list-of-option-encode | `ListOpt(xs: List[Option[Int]])` | same | F-03 |
| bsonenum-encode | `EnumAnnot(@BsonEnum(nameField = "code") level: Level)`, `forStringEnum[Level]` | `{"level": "Hi"}` (name, not `"H"`) | F-07 |
| bsonenum-decode-custom-field | `{"level": "H"}` | `RuntimeException: No enum value found for: H` | F-07 |
| same-simple-name-nested | `Item(name: String, inner: Other.Item)` | `RuntimeException: Missing field: name` | F-06 |
| opaque encode | `WithOpaque(e: Email)`, `opaque type Email = String` | `{"e": "a@b"}` | — |
| mongopath-bsonid | `MongoPath.of[WithId](_.id)` | `_id` | — |
| codec-bsonid | `WithId(@BsonId id, @BsonProperty("n") name)` | `{"_id": "1", "n": "x"}` | — |
| fieldmapper-bsonid | `MongoFieldMapper.asMap[WithId]` | `Map(id -> id, n -> n)` | F-08 |
| fieldmapper-cache | `asMap[A.Dup]` then `asMap[B.Dup]` (`B.Dup` renames `x`) | both `Map(x -> x)`; `MongoPath.of[B.Dup](_.x)` = `renamed` | F-08 |
| bsoncodec-derived-objectid | `BsonCodec.derived[WithOid]` | `No codec found for type: org.bson.types.ObjectId` | F-10 |
| bsoncodec-derived-nested | `BsonCodec.derived[Outer]` | `No codec found for type: probe.Inner` | F-10 |
| named-bsonproperty (compile) | `case class N(@BsonProperty(key = "n") name: String)` + `register[N]` | compile error: `Exception occurred while executing macro expansion. scala.MatchError: Unexpected annotation expression …` at `AnnotationName.scala:95` | F-09 |
| cross-module, no `-Yretain-trees` | model in module `models`, derived in a module without the flag | encode/decode with defaults OK | sound |

## TASK-003 verification (F-04 fix)

Added 2026-12-06 for MSC-P0-02. The baseline above is unchanged. The tree is `43aeb95` plus the
uncommitted F-04 fix (`CaseClassCodecGenerator.scala`), `CHANGELOG.md` and the TASK-002/003 test
code. Environment: WSL2 Linux, 16 cores, Docker available. JDKs: Temurin/Adopt 11.0.20,
OpenJDK 17.0.19, Corretto 21.0.11. Each command was run sequentially with `sbt -batch -java-home <JDK>`.
**No CI run was performed.**

| Command | JDK | Exit | Tests |
|---|---|---|---|
| `clean compile Test/compile` | 21 | 0 | — |
| `CI=true … compile Test/compile` (`-Werror`) | 21 | 0 | — |
| `test` (Scala 3.3.9, driver 5.15.0) | 21 | 0 | 891 passed, 0 failed, 59 pending |
| `integrationTests/test` (mongo:6.0.19) | 21 | 0 | 140 passed, 0 failed, 2 pending |
| `mimaReportBinaryIssues` | 21 | 0 | no issues |
| `benchmarks/Jmh/compile` | 21 | 0 | — |
| `examples/compile` | 21 | 0 | — |
| `++3.3.1 test`, `++3.4.2 test`, `++3.6.3 test`, `++3.7.1 test`, `++3.7.4 test`, `++3.8.0 test` | 21 | 0 each | 891 passed, 59 pending each |
| `++3.3.1 test`, `++3.3.9 test` | 11 | 0 each | 891 passed, 59 pending each |
| `++3.8.0 test` | 17 | 0 | 891 passed, 59 pending |
| `-Dmongodb.version=5.7.0 clean test` / `integrationTests/test` | 17 | 0 / 0 | 891 + 59 pending / 140 + 2 pending |
| `-Dmongodb.version=5.9.2 clean test` / `integrationTests/test` | 17 | 0 / 0 | 891 + 59 pending / 140 + 2 pending |
| `-Dmongodb.version=5.12.0 clean test` / `integrationTests/test` | 17 | 0 / 0 | 891 + 59 pending / 140 + 2 pending |
| default driver `clean test` / `integrationTests/test` | 17 | 0 / 0 | 891 + 59 pending / 140 + 2 pending |
| `scalafmtCheckAll scalafmtSbtCheck` (CI gate, LF clone) | 21 | 0 | — |

Compared with TASK-002 (862 + 62 pending unit tests, 138 + 3 pending integration tests): +3 unit
and +1 integration former F-04 markers now pass, +26 new unit tests (`MapValueDecodingSpec`) and
+1 new integration test. No other count changed.

Not covered: the JDK 19 column of the CI Scala matrix (JDK 19 is not installed). The `++` runs
apply to the root project only, as in CI; the integration module is pinned to 3.3.9.

Pre-existing issues seen again; none was introduced or fixed by this task:

* `integrationTests/scalafmtCheckAll`, which is not part of the CI gate, fails on
  `SealedTraitIntegrationSpec.scala`.
* `Test/compile` warns about an unused private `codecFor` in `ModelEvolutionCompatibilitySpec.scala:75`.
* `benchmarks/Jmh/run` cannot run: sbt-jmh generates the JMH Java sources under `src_managed/jmh`,
  but they are never compiled ("Benchmark does not match a class … ClassNotFoundException …_jmhTest").

**Map benchmark (before/after the F-04 fix).** The generated JMH sources were compiled by hand
(`javac -proc:none` against `export benchmarks/Jmh/fullClasspath`) in a scratch directory and run
with `org.openjdk.jmh.Main`. Nothing in the repository was changed for this. The benchmark was
`CodecRoundTripBench.roundTripLargeCollections`, an encode plus decode round trip of a model with
`List[String]`, `Vector[Int]` and `Map[String, String]` of n elements, whose keys do not collide
with field names. Settings: JMH 1.37, JDK 21.0.11, `-wi 3 -w 2s -i 5 -r 2s -f 2 -t 1 -tu s`.

| n | before (ops/s) | after (ops/s) |
|---|---|---|
| 0 | 1,076,977 ± 53,422 | 1,063,313 ± 29,062 |
| 10 | 250,416 ± 3,503 | 270,589 ± 4,882 |
| 1000 | 2,559 ± 126 | 2,591 ± 89 |

For n = 0 and n = 1000 the error intervals overlap. For n = 10 the gap is outside the error bars,
but this is a single run pair on a shared WSL host, so it is not claimed as an improvement. The
conclusion is limited to this: no regression was observed on this benchmark.

## TASK-004 verification (F-01 fix)

Added 2026-12-06 for MSC-P0-03. The earlier sections are unchanged. The tree is `43aeb95` plus the
uncommitted F-04 and F-01 fixes, `CHANGELOG.md` and the regression tests. Each step was run with
`sbt -batch -java-home <JDK>` on the same host as TASK-003. **No CI run was performed.** The run
was **stopped by the user** after 19 of 24 steps; the rest did not run.

| Command | JDK | Exit | Tests |
|---|---|---|---|
| `clean compile Test/compile` | 21 | 0 | — |
| `CI=true … compile Test/compile` (`-Werror`) | 21 | 0 | — |
| `test` (Scala 3.3.9, driver 5.15.0) | 21 | 0 | 926 passed, 0 failed, 49 pending |
| `integrationTests/test` (mongo:6.0.19) | 21 | 0 | 142 passed, 0 failed, 1 pending |
| `mimaReportBinaryIssues` | 21 | 0 | no issues |
| `benchmarks/Jmh/compile`, `examples/compile` | 21 | 0, 0 | — |
| `++3.3.1`, `++3.4.2`, `++3.6.3`, `++3.7.1`, `++3.7.4`, `++3.8.0` `test` | 21 | 0 each | 926 passed, 49 pending each |
| `++3.3.1 test`, `++3.3.9 test` | 11 | 0 each | 926 passed, 49 pending each |
| `++3.8.0 test` | 17 | 0 | 926 passed, 49 pending |
| `-Dmongodb.version=5.7.0 clean test` / `integrationTests/test` | 17 | 0 / 0 | 926 + 49 pending / 142 + 1 pending |
| `scalafmtCheckAll scalafmtSbtCheck` (CI gate, LF clone) | 21 | 0 | — |

The JDK 11 and JDK 17 rows were run before the JDK 21-only rule was adopted (AGENTS.md, "Local
Java environment"). They are kept as a historical record. Under that rule, other JDKs are
covered by CI only, and an untested non-21 JDK is not an open item.

The stopped driver runs (5.9.2 and 5.12.0) were rerun afterwards on **JDK 21**:

### TASK-004 driver reruns on JDK 21 (completed during TASK-005)

Run with `sbt -batch -java-home <Corretto 21.0.11> -Dmongodb.version=<v> clean test` and
`... integrationTests/test` on the final TASK-004 tree. `java -version` was recorded as
`openjdk version "21.0.11" 2026-04-21 LTS`.

| Driver | Unit | Integration (Docker, mongo:6.0.19) | Wall time |
|---|---|---|---|
| 5.9.2 | 926 passed, 0 failed, 49 pending | 142 passed, 0 failed, 1 pending | 155 s / 124 s |
| 5.12.0 | 926 passed, 0 failed, 49 pending | 142 passed, 0 failed, 1 pending | 155 s / 122 s |
| 5.7.0 | 926 passed, 0 failed, 49 pending | 142 passed, 0 failed, 1 pending | 151 s / 127 s |

These match the default-driver (5.15.0) counts. The earlier 5.7.0 result on another JDK is
superseded by this JDK 21 run. After the reruns the build was recompiled at the default driver
(`sbt clean compile`, success) so the working tree's `target/` is not left at 5.7.0.

Two runs were much slower than usual with no visible cause: `++3.4.2 test` took 2,282 s and
`++3.8.0 test` on JDK 17 took 3,716 s (other runs: 120–180 s). The time went into compilation; the
tests themselves ran in about 2 s. The log has no timestamps, and the slowdown was not investigated
further. A host pause is possible.

Pre-fix evidence came from a clone with every change except `CaseClassBsonWriter.scala`, which was
at its `43aeb95` version. There, 21 unit tests failed: the 10 F-01 matrix cells and 11
`FloatContainerSpec` tests (20 with `No codec found for type: float`, and 1 showing that a
user-registered primitive-`float` codec was used). The 2 F-01 integration tests failed as well. No
benchmark measures Float containers, and the pre-fix code threw in these positions, so no
performance measurement was made.

## TASK-005 verification (documentation and decision records)

All commands on JDK 21 (`java -version`: `openjdk version "21.0.11" 2026-04-21 LTS`, Corretto, passed
as `sbt -java-home <JDK 21>`). No production or test source was changed in TASK-005.

| Check | Command | Result |
|---|---|---|
| Default unit suite (driver 5.15.0, Scala 3.3.9) | `sbt -batch test` | 926 passed, 0 failed, 49 pending, 128 s |
| TASK-004/003 regression specs (from the same run) | — | `FloatContainerSpec` 25/0 pending; `MapValueDecodingSpec` 26/0; `FindingRegressionSpec` 19 + 35 pending; `BsonPositionMatrixSpec` 259 + 14 pending; `KnownDefectsSpec` 5 |
| Driver matrix reruns of the TASK-004 tree | see "TASK-004 driver reruns on JDK 21" above | 5.7.0, 5.9.2, 5.12.0: unit 926/49 pending, integration 142/1 pending |
| Behavior probes D-01…D-07 | scratch sbt project compiling this working tree's `src/main` (see `decisions/evidence/task-005/probe-build.sbt.txt`): `sbt -batch "t5/run"` and `sbt -batch "t5/runMain t5.T5Kinds"` | ran; 455 result lines in `decisions/evidence/task-005/probe-output.txt` |
| Official specifications | `gh api repos/mongodb/specifications/contents/source/bson-binary-uuid/uuid.md` (commit `0a7a8b5`); web fetch of bsonspec.org, the MongoDB comparison-order page, the Extended JSON spec, Java driver codec pages | retrieved; `source/uuid.md` (old path) returns 404; the Java driver codec pages contain no UUID statement |

Not run, with reason: integration tests at the default driver (no source change since the
TASK-004 runs, which passed at 5.7.0, 5.9.2, 5.12.0 and 5.15.0); MiMa, the Scala matrix and the format
gate (no `.scala` source under `src/` or `integration/` changed; Markdown is not format-checked).
The probe sources copied under `docs/architecture/decisions/evidence/task-005/` are evidence only.
They are not part of any sbt project, and no build compiles them.

## TASK-006 verification (Float custom codec repair)

Added 2026-12-06. The tree is `43aeb95` plus the uncommitted F-04, F-01 and TASK-006 changes,
documentation and regression tests. Every command ran on **JDK 21** (`openjdk version "21.0.11"
2026-04-21 LTS`, Corretto, passed as `sbt -batch -java-home <JDK 21>`), Scala 3.3.9. **No CI run
was performed.**

| Command | Exit | Result |
|---|---|---|
| `clean compile Test/compile` | 0 | — |
| `test` (driver 5.15.0) | 0 | 946 passed, 0 failed, 49 pending (926 + 19 `FloatCustomCodecCompatibilitySpec` + 1 net in `FloatContainerSpec`) |
| `integrationTests/test` (mongo:6.0.19) | 0 | 143 passed, 0 failed, 1 pending (+1 custom-Float scenario) |
| `mimaReportBinaryIssues` (against 1.0.0, `mimaFailOnNoPrevious := true`) | 0 | no issues |
| `CI=true … compile Test/compile` (`-Werror`) | 0 | — |
| `examples/compile benchmarks/Jmh/compile` | 0 | — |
| `scalafmtCheckAll scalafmtSbtCheck` (CI gate, LF copy of the working tree) | 1, then 0 | first run: the 2 new test files were unformatted; reformatted (whitespace only), rerun exit 0 |
| `-Dmongodb.version=5.7.0 clean test` | 0 | 946 passed, 0 failed, 49 pending |
| `-Dmongodb.version=5.7.0 integrationTests/test` | 0 | 143 passed, 0 failed, 1 pending |
| `clean compile Test/compile` (restore default build) | 0 | — |
| `testOnly …FloatCustomCodecCompatibilitySpec …FloatContainerSpec` (after the reformat) | 0 | 45 passed |

`integrationTests/scalafmtCheckAll`, which the CI gate does not run, reports
`integration/.../SealedTraitIntegrationSpec.scala` as unformatted. That file is unchanged since
`1a3062f` and was left alone.

**Historical comparison** (scratch sbt build, `decisions/evidence/task-006/probe-build.sbt.txt`;
JDK 21, Scala 3.3.9, bson 5.15.0). The probe `T6.scala` ran against the published
`mongoscala3codec_3:1.0.1`, the `v1.0.1` tag sources, v1.0.1 + F-04, the TASK-004 tree, and the
repaired tree. The published jar and the tag sources produce identical output (0 differing lines),
and the repaired tree differs from v1.0.1 + F-04 only in the 18 cells that failed there.
`FloatCustomCodecCompatibilitySpec` compiled against v1.0.1: 15/19; against TASK-004: 12/19;
against the repaired tree: 19/19 (`spec-by-revision.txt`). Not run: the Scala-version matrix
(no language-level change; CI covers it), and drivers other than 5.15.0 and 5.7.0.

## TASK-007 verification (documentation and agent material)

Added 2026-12-07. TASK-007 changed documentation, one example, one script and agent-facing files.
No file under `src/main`, `src/test`, `integration/`, `build.sbt`, `project/` or `.github/` was
changed (`git diff --stat` of those paths is identical to the TASK-006 state). All commands ran
on **JDK 21** (`openjdk version "21.0.11" 2026-04-21 LTS`, `sbt -batch -java-home <JDK 21>`).
**No CI run was performed.**

| Check | Command | Result |
|---|---|---|
| Build and the new example | `compile Test/compile examples/compile "examples/runMain io.github.mbannour.examples.QuickStartExample"` | exit 0; `QuickStartExample: all BSON assertions passed` |
| Behavior the docs rely on | `testOnly io.github.mbannour.mongo.codecs.regression.* io.github.mbannour.mongo.codecs.compatibility.*` | exit 0; 473 passed, 0 failed, 49 pending |
| Example against the **published 1.0.1** jar | scratch sbt project (`qs101`, `decisions/evidence/task-007/probe-build.sbt.txt`) compiling `QuickStartExample.scala` with `mongoscala3codec_3:1.0.1` from Maven Central | compiled and ran; all assertions passed |
| Every new documentation snippet and diagnostic | scratch projects `diag101` (published 1.0.1) and `diagCur` (working tree) running `D7`, `Snip`, `SnipEnum`, `SnipTrouble`, `skill.Verification` | all compiled and ran; output in `decisions/evidence/task-007/probe-output.txt`. The only difference between the versions: `Option[Float]` and the F-04 map case, as documented |
| Formatting of the new Scala file | `"examples/scalafmtOnly src/main/scala/io/github/mbannour/examples/QuickStartExample.scala"` | exit 0, no change |
| `llms-full.txt` | `scripts/generate-llms-full.sh`, then `--check` | deterministic (two runs byte-identical); the first `--check` caught a stale file after a CHANGELOG edit, and it was regenerated; final `--check` exit 0 |
| Links | link check of the 21 changed Markdown files (relative paths and `#anchors`, outside code) | no broken links after fixing 3 pre-existing anchors; absolute URLs fetched: all 200 except `…/discussions` (404, pre-existing README link) and the 5 new files on `main` (404 until pushed) |
| `context7.json` | checked against https://context7.com/schema/context7.json (keys, lengths, patterns, uniqueness, `url`/`public_key` dependency) | valid; no `jsonschema` library was available, so the check was a script over the schema's constraints |
| Agent Skill | frontmatter and links checked against https://agentskills.io/specification rules | valid (`name` = directory, description 412 chars, `SKILL.md` 100 lines); the reference validator `skills-ref` was not run |

Not run, with reason: the full unit and integration suites, MiMa, `-Werror` compile and the
driver/Scala matrices (no production, test or build file changed since the TASK-006 runs above);
the root `scalafmtCheckAll` gate (no file it covers changed).

## TASK-008 verification (release readiness)

2026-12-07, uncommitted tree, JDK 21.0.11 (Corretto) only. Exact commands, exit codes and counts:
[RELEASE_READINESS_1.0.2.md § Verification](RELEASE_READINESS_1.0.2.md#verification-jdk-21011-corretto-local)
and [evidence/task-008/verification-summary.txt](decisions/evidence/task-008/verification-summary.txt).
Summary: unit 962 passed / 49 pending on Scala 3.3.9, 3.3.1 and 3.8.0 and on driver 5.7.0;
integration 143 passed / 1 pending on drivers 5.15.0 and 5.7.0; MiMa, `-Werror`, Scaladoc,
examples, `QuickStartExample`, benchmark compile and `llms-full.txt --check` all pass. Not run
locally: other JDKs, Scala 3.4.2/3.6.3/3.7.x, drivers 5.9.2/5.12.0 (CI), coverage, scalafix.

## TASK-009 verification (release configuration)

2026-12-07, JDK 21.0.11, no publishing command run. Build loading, effective publishing settings
(`print`), artifact packaging and POM generation for a simulated `1.0.2` version
(`set ThisBuild / version`), `scripts/check-release-artifacts.sh` (positive and seven negative
cases), YAML parsing of every workflow and `scripts/generate-llms-full.sh --check`. Commands and
results: [RELEASE_READINESS_1.0.2.md § Local verification](RELEASE_READINESS_1.0.2.md#local-verification-task-009-jdk-21011-no-publishing-command-run).
No production source, test or build setting changed, so the TASK-008 test results stand.

## TASK-011 verification (coverage instrumentation fix)

2026-12-07, JDK 21.0.13 Temurin in an `eclipse-temurin:21` container (this checkout's host has
no JDK 21). `CI=true sbt clean coverage test coverageReport`, the CI `Code Coverage` command,
failed on `04c7d4c` with `writeCaseClassDataImpl` at 3170 tree nodes (limit 3000) under `-Werror`;
it was never run locally before (see "Not executed" above). After moving the F-01 `Float`
container branches into private macro-time helpers it passes (statement 84.87 %, branch 80.04 %,
no instrumentation skipped). Full baseline rerun: unit 962 passed / 49 pending on Scala 3.3.9,
3.3.1, 3.8.0 and driver 5.7.0; integration 143 passed / 1 pending on drivers 5.15.0 and 5.7.0;
MiMa, `-Werror`, Scaladoc, scalafmt, examples, `QuickStartExample`, JMH compile and
`llms-full.txt --check` pass. Details:
[RELEASE_READINESS_1.0.2.md § Coverage instrumentation](RELEASE_READINESS_1.0.2.md#coverage-instrumentation-regression-task-011)
and [evidence/task-011](decisions/evidence/task-011/verification-summary.txt). Add the coverage
command to the local baseline whenever macro implementation code changes.

## TASK-013 verification (F-05 numeric range checks, for 1.1.0)

2026-12-07, JDK 21.0.13 Temurin in an `eclipse-temurin:21` container. Baseline re-measured first on
`main` (`bd63a3f`) with the CI coverage command: 962 passed / 49 pending, statement 84.87 %,
branch 80.04 %. After ADR-002 option A (range checks in the generated `readByte`/`readShort`/
`readChar`): the CI coverage command passes with no instrumentation skipped (1217 passed / 35
pending, statement 84.87 %, branch 80.04 %); unit 1217 / 35 pending on Scala 3.3.9, 3.3.1, 3.8.0
and driver 5.7.0; integration 143 / 1 pending on drivers 5.15.0 and 5.7.0; MiMa vs 1.0.0,
`-Werror`, Scaladoc, scalafmt, examples, `QuickStartExample`, JMH compile and `llms-full.txt
--check` pass. +255 tests (`NumericNarrowingSpec`); the 14 F-05 pending markers became assertions.
Details: [evidence/task-013](decisions/evidence/task-013/verification-summary.txt).

## TASK-016 verification (F-11 `IndexedSeq` decoding, for 1.1.0)

2026-12-07, JDK 21.0.13 Temurin in an `eclipse-temurin:21` container, on `main` `2108aaf` plus the
change. The CI coverage command passes with no instrumentation skipped (1251 passed / 31 pending,
statement 84.87 %, branch 80.04 %); unit 1251 / 31 pending on Scala 3.3.9, 3.3.1, 3.8.0 and driver
5.7.0; integration 143 / 1 pending on drivers 5.15.0 and 5.7.0; MiMa vs 1.0.0, `-Werror`, Scaladoc,
examples, `QuickStartExample`, JMH compile and `llms-full.txt --check` pass; scalafmt passes after
formatting the two new test files. One further contract test was added afterwards (1252 unit tests).
Before/after: the new and converted tests fail in 22 cases on the unfixed code and pass on the fix.
Details: [evidence/task-016](decisions/evidence/task-016/verification-summary.txt).

## TASK-017 verification (F-03 reader milestone, for 1.1.0)

2026-12-07, JDK 21.0.13 Temurin in an `eclipse-temurin:21` container, on `main` `82405c4` (TASK-015
docs and TASK-016 `IndexedSeq` merged; combined baseline 1255 unit / 31 pending, 143 integration /
1 pending) plus the change. The CI coverage command passes with no instrumentation skipped (1303
passed / 29 pending, statement 84.88 %, branch 80.04 %); unit 1303 / 29 pending on Scala 3.3.9,
3.3.1, 3.8.0 and driver 5.7.0; integration 144 / 1 pending on drivers 5.15.0 and 5.7.0; MiMa vs
1.0.0, `-Werror`, Scaladoc, scalafmt (checked from clean), examples, `QuickStartExample`, JMH
compile and `llms-full.txt --check` pass. Before/after: 35 reader cases fail on the unfixed code
and pass on the fix; the integration test reads raw values before and Options after. Details:
[evidence/task-017](decisions/evidence/task-017/verification-summary.txt).

## TASK-017A — sbt heap for test compilation

2026-12-07. PR #102 (TASK-017) failed in CI on all twelve Scala 3.3.1/3.4.2/3.6.3 cells with
`java.lang.OutOfMemoryError: Java heap space` while compiling test sources: the sbt launcher's
default is `-Xms1024m -Xmx1024m -Xss4M`, and `main` was already at the edge (with a 1 GB heap,
`++3.3.1 clean Test/compile` passes but spends about half its time in GC with 0.04 GB free; the
TASK-017 branch fails the same way as CI). Local runs had used a 4 GB heap and did not show it.

Fix: `.jvmopts` with `-Xmx3g -Xss4m` (effective in sbt's JVM: max heap 3072 MB, arguments
`[-Xmx3g, -Xss4m, …]`). GitHub-hosted `ubuntu-latest` runners for public repositories have 16 GB
of RAM, enough for the sbt JVM plus the forked test JVM and the MongoDB container. Build memory
only; the JVM 11 bytecode target and the published artifact are unchanged. Local verification now
uses the same settings (no `SBT_OPTS`/`-mem` overrides); see AGENTS.md § sbt JVM memory.
