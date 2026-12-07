# Implementation backlog

> **Audited revision:** `43aeb95a288c4bec11fd7ef8ed17cfab6f13d0ac` (tag `v1.0.1`), 2026-12-06.
>
> Each task is independently deliverable, has a stable identifier (`MSC-<priority>-<nn>`; never
> renumber, mark obsolete instead), and references findings in
> [TECHNICAL_AUDIT.md](TECHNICAL_AUDIT.md). Priorities: **P0** fundamental correctness or
> architectural prerequisite; **P1** high-value differentiation; **P2** optional extension;
> **P3** deferred or experimental. Complexity: S (≤1 day), M (days), L (1–2 weeks), XL (more).
>
> Rules that apply to every task (see [../../AGENTS.md](../../AGENTS.md)): failing test first for
> any bug; no change to a frozen representation without an approved compatibility analysis; all
> `compat/*` specs and MiMa stay green; no new runtime dependency.

## Ordering rationale

The requested order was: stabilise → AI/docs → contract extraction → verifier → metadata → schema →
typed operations → tooling → AI evaluations → multi-language. The evidence changes it in three
places, explained in [FUTURE_ARCHITECTURE.md § Recommended order](FUTURE_ARCHITECTURE.md#recommended-order-and-why-it-differs-from-the-brief):
confirmed data-path defects are fixed **before** the contract is extracted (otherwise defects
become normative); the **verifier precedes the specification** (fixtures need a runner and
`CodecTestKit` is most of one); **persisted-name consolidation** moves into P0 (small, fixes two
defects, prerequisite for queries and schema).

### Implementation sequence for the decision tasks (TASK-005, proposed)

The brief's preliminary order was: decoder fixes → numeric → defaults → `Option` elements → UUID →
collection kinds → enum → `BsonCodec.derived`. The source evidence changes it in three places:
D-05 and D-06 become documentation-only and move early; collection kinds (D-04) must precede
`Option` elements (D-03) because both rewrite `readArray`; the UUID container rule (D-01 step 2)
follows D-03's encode part because both add cases to `writeOptionField`.

| Step | Task | Decision | Release class | Why here |
|---|---|---|---|---|
| 0 | done: P0-02 (F-04), P0-03 (F-01) | — | patch (`[Unreleased]`) | unambiguous decoder/encoder fixes |
| 1 | **done (TASK-013):** MSC-P1-02 numeric range checks | ADR-002 (accepted) | minor (1.1.0) | smallest, independent, one function, read-only path |
| 2 | MSC-P1-04 freeze `Option` defaults; MSC-P1-03 (1) enum docs; MSC-P0-09 (1) `derived` docs; MSC-P1-01 step 1 UUID docs + diagnostic | ADR-005/006/007/001 | patch | no behavior change; removes misleading documentation early |
| 3 | **`IndexedSeq` done (TASK-016)**; collection diagnostic split out as MSC-P0-08b | ADR-004 (accepted) | patch-eligible | prerequisite for step 4 (`readArray`) |
| 4 | **done (TASK-017):** MSC-P0-07(a) `Option` element decoding | ADR-003 (accepted) | minor N = 1.1.0 (reader milestone) | readers before writers |
| 5 | MSC-P0-07(b) `Option` element encoding | ADR-003 | minor N+1 or later (writer milestone) | a separate, later release than step 4, after step 4 is deployed everywhere; never the same release (corrected in TASK-006, policy §5) |
| 6 | MSC-P1-01 step 2 UUID container fallback | ADR-001 | minor | same writer function as step 5 |
| 7 | MSC-P0-09 (2) `derivedWith`; MSC-P1-03 (2) `@BsonEnum` deprecation | ADR-007/006 | minor | additive API / deprecation, independent |
| 8 | MSC-P3-09 compile-time tightening | ADR-003/004/006 | major | only after the 1.x diagnostics |

**Reader-first rollout for D-03 (corrected in TASK-006).** P0-07(a) and P0-07(b) are two release
milestones, not one. Milestone 1 (minor N) ships the decoder: `[1, null]` in a
`List[Option[Int]]` decodes to `List(Some(1), None)`, while writing such a list still fails as it
does today. Milestone 2 (minor N+1 or later) ships the encoder; its release note states that every
instance reading the data must already run N, and that rolling back below N after N+1 has written
reintroduces ill-typed reads. Putting both into one release would require an opt-in write switch
defaulting to off: a new public API, which needs the maintainer's decision under ADR-003 and is not
proposed. Nothing of this rollout is implemented. See
[BSON_COMPATIBILITY_POLICY.md §5](BSON_COMPATIBILITY_POLICY.md#5-release-strategy-proposed).

### Proposed v1.0.2 scope (TASK-006)

A proposal for the maintainer, not a release decision. 1.0.2 is a patch: it may only make failing
operations succeed or restore released behavior, with no API change (MiMa against 1.0.0 clean) and
no change to any successful representation of v1.0.1.

| Item | Kind | Status in the tree | Notes |
|---|---|---|---|
| MSC-P0-02 / F-04 map value decoding | decode fix | implemented, uncommitted | documents that failed to decode now decode; values decode as `V` |
| MSC-P0-03 / F-01 `Float` in `Option`, collections, map values | encode fix | implemented, uncommitted | previously failing writes now write BSON doubles |
| TASK-006 repair of F-01 | encode, restores v1.0.1 | implemented, uncommitted | a registered primitive-`float` codec is used as in v1.0.1, including its errors |
| Regression tests | tests | `regression/*Spec`, integration `DefaultRegistryRegressionSpec` | includes `FloatCustomCodecCompatibilitySpec` |
| CHANGELOG `[Unreleased]` | docs | written | F-04 and F-01 entries; the F-01 entry states the custom-codec behavior |
| README / user docs | docs | updated in TASK-007, uncommitted | `Float`, UUID, collection and map footnotes; behavior after 1.0.1 marked *unreleased* |
| Documentation corrections (TASK-007) | docs | done, uncommitted | `given CodecConfig`, UUID by position (O-3, O-4), `Option` defaults, `@BsonEnum` (F-07, O-7), collection kinds, `BsonCodec.derived` scope, registry precedence, driver `Macros` migration |
| Agent-facing material (TASK-007) | docs, script, example | done, uncommitted | `llms.txt`, generated `llms-full.txt` (`scripts/generate-llms-full.sh`), `skills/mongodb-scala3`, `context7.json` (not registered), `docs/TROUBLESHOOTING.md`, `QuickStartExample` |
| Release notes | docs | draft | [RELEASE_NOTES_1.0.2_DRAFT.md](RELEASE_NOTES_1.0.2_DRAFT.md) |

Documentation-only candidates from TASK-005 that are safe for a patch because they correct
documentation to match *current* behavior and commit to no ADR option. Each still needs the
maintainer's agreement, because the backlog lists the corresponding ADR approval as a dependency:

* MSC-P1-01 step 1, documentation part only: the README UUID footnote with query guidance and the
  `docs/BSON_TYPE_MAPPING.md:50-52` correction (O-3). **Not** the writer diagnostic (O-2): that is a
  code change. *TASK-007: documentation part done.*
* MSC-P1-03 (1): correct `docs/ENUM_SUPPORT.md` and the `BsonEnum` scaladoc to say what the
  annotation does today. **Not** the deprecation (minor). *TASK-007: `docs/ENUM_SUPPORT.md` and
  README done. The scaladoc in `BsonEnum.scala` is not changed: TASK-007 did not touch
  `src/main`.*
* MSC-P0-09 (1): scaladoc and a README paragraph stating `BsonCodec.derived`'s current scope.
  **Not** `derivedWith` (minor, new API). *TASK-007: README Limitations and
  `docs/TROUBLESHOOTING.md` done; scaladoc not changed, as above.*
* MSC-P1-04, documentation of current behavior only (an absent `Option` field decodes to `None`
  whatever its default). Calling it *frozen* is ADR-005's decision and waits for its approval.
  *TASK-007: documented as current behavior in README, BSON_TYPE_MAPPING, FAQ, TROUBLESHOOTING; not
  called frozen.*

None of these approves an ADR: each documents measured current behavior and says that the
decision is open.

Explicitly out of 1.0.2: D-01..D-07 implementation (including the D-02 numeric overflow checks),
optional constructor default changes, optional collection policies, the `java.lang.Float`
precedence question above, and any ADR status change. All seven ADRs stay PROPOSED.

### TASK-008 release-readiness review (mandatory items)

Recorded in TASK-007; not fixed there. Each must be reviewed, with a written conclusion, before
1.0.2 is tagged. Neither may be closed by argument alone: each needs a test or a measured result.

**R-A. Registry lookup failures behind the `Float` fallback.**
`CaseClassBsonWriter.writeOptionField` (TASK-006) treats a `CodecConfigurationException` from the
lookup of the primitive `float` class as "no codec" and writes a BSON double. A registry or
provider can throw that exception for other reasons: a provider that fails while building its
codec, or a misconfigured registry chain. In v1.0.1 such a failure failed the encode. With the
fallback it is concealed and a double is stored. Review:
* which registries and providers in the driver (5.7.0–5.15.0) and in this library can throw
  `CodecConfigurationException` from `get(float)` for a reason other than absence;
* whether the fallback can store a double where the application meant a custom representation;
* candidate mitigations. Do not implement them in the review; each is a code decision. Options
  include narrowing the condition, distinguishing absence from failure where the driver allows it,
  or documenting the behavior.
Evidence to start from: [TECHNICAL_AUDIT.md § F-01](TECHNICAL_AUDIT.md#f-01--float-in-option-collections-and-map-values-fails-on-encode-high),
residual point (a).

**R-B. Negative-result caching in `CachedCodecRegistry`.**
TASK-006 added `absent`, a per-instance set of classes whose lookup failed, used only by
`getOrNull` (the `Float` path). Review:
* **thread safety:** `ConcurrentHashMap.newKeySet`, with a check-then-act between `contains` and
  `get`. A race costs at most a repeated lookup; confirm there is no path that returns a wrong
  answer;
* **cache lifetime:** the set lives as long as the `CachedCodecRegistry`, which is one per
  generated codec (`private lazy val registry`); it is never cleared;
* **registry identity:** the cache is keyed by `Class` only, within one wrapper around one
  underlying registry. Confirm that no wrapper is shared across different underlying registries;
* **registry configuration changes:** a registry is immutable once built, but a provider can
  return different answers over time (lazy or dynamic providers). A remembered absence then hides
  a codec that appears later. Decide whether that is acceptable;
* **provider resolution failures:** a transient or configuration failure is remembered as
  "absent" for the life of the codec (it combines with R-A);
* **historical semantics:** v1.0.1 looked up `float` on every encode and failed every time it was
  absent. The cache changes only how often the lookup runs, not its outcome for a static registry.
  Confirm with a test that uses a provider whose answer changes, and record the decision.
Positive results are cached by the existing `cache` map, as before TASK-006.

**TASK-008 conclusions (2026-12-07, uncommitted; maintainer review pending).** Full report,
release decision and publication runbook: [RELEASE_READINESS_1.0.2.md](RELEASE_READINESS_1.0.2.md).
*TASK-009 (2026-12-07, uncommitted):* release automation prepared — manual `Release` workflow
(`.github/workflows/release.yml`), Scala 3.3.9 only, no `sbt ci-release`, upload held for manual
publication in the Central Portal; see [§ Release mechanism](RELEASE_READINESS_1.0.2.md#release-mechanism-task-009).
*TASK-011 (2026-12-07):* the F-01 container branches pushed `writeCaseClassDataImpl` past the
coverage instrumenter's method size limit (CI `Code Coverage` failed under `-Werror`). They now
live in two private macro-time helpers; generated code and quality gates are unchanged; see
[§ Coverage instrumentation](RELEASE_READINESS_1.0.2.md#coverage-instrumentation-regression-task-011).
The sbt-sonatype upload retries are accepted for 1.0.2, with Central Portal inspection before any
retry.

* **R-A — resolved.** Reproduced: on the TASK-006 tree a provider throwing
  `CodecConfigurationException` for `float` made `Option`/collection/map positions write a double
  (`FloatLookupFailureSpec`, 8 of 13 tests failed there). `get(Class)` cannot distinguish absence
  from failure (same exception type, driver source 5.7.0 and 5.15.0); `get(Class, CodecRegistry)`
  can (`null` per the `CodecProvider` contract). Implemented option **B** (narrow the fallback to
  contract-established absence) using only that public method; every exception now takes the v1.0.1
  path. Unsupported UUID representation is an encode-time failure of the UUID codec, never a `float`
  lookup, and is unaffected. Custom codecs that throw during encode propagate as in v1.0.1.
* **R-B — resolved by removal.** The negative cache is gone and `CachedCodecRegistry` is identical
  to v1.0.1. The driver itself never caches absence. Instead of a cache, collection and map fields
  probe once per field write (a stable scope with no state across writes or threads). Measured: a
  per-element probe cost ≈340 ns; per-field probing brings a 1000-element `List[Float]` into the
  range of `List[Double]` ([evidence](decisions/evidence/task-008/float-probe-benchmark.txt)).
  Thread safety: the generated code keeps its state in local variables of one `encode` call; the
  shared state is the pre-existing `CachedCodecRegistry` positive cache (`ConcurrentHashMap`).
  Tested with 8 threads released together through one codec (absent, present, failing).
* **Consumer compatibility.** Fixes are compiled into user code; behavior follows the version the
  models were compiled against, not the runtime jar
  ([evidence](decisions/evidence/task-008/consumer-matrix-output.txt)).

## Overview

| ID | Title | Pri | Size | Depends on |
|---|---|---|---|---|
| MSC-P0-01 | Position-matrix characterization tests | P0 | M | — |
| MSC-P0-02 | Decode map entries with the map's value type (F-04) | P0 | S | P0-01 |
| MSC-P0-03 | `Float` in `Option`/collections/map values (F-01) | P0 | S | P0-01 |
| MSC-P0-04 | Key field tables unambiguously; stop generating unused tables (F-06, A-08) | P0 | S | P0-01 |
| MSC-P0-05 | Single persisted-name resolver (A-01, F-08, F-09) | P0 | M | — |
| MSC-P0-06 | Contract decisions record for undefined semantics | P0 | S | — |
| MSC-P0-07 | `Option` as collection element / map value (F-03, ADR-003) — **(a) reader done, TASK-017; (b) writer pending** | P0 | M | P0-01, P0-06, P0-08 |
| MSC-P0-08 | Collection kinds on decode (F-11, ADR-004) — **`IndexedSeq` done, TASK-016** | P0 | S | P0-01, P0-06 |
| MSC-P0-08b | Unsupported collection kind diagnostic (ADR-004, deferred by the maintainer) | P0 | S | P0-08 |
| MSC-P0-09 | `BsonCodec.derived` registry (F-10, ADR-007) | P0 | S | P0-06 |
| MSC-P0-10 | Documentation accuracy pass | P0 | S | — |
| MSC-P0-11 | Build hygiene (B-01, B-02, B-03, B-05) | P0 | S | — |
| MSC-P1-01 | UUID representation consistency (F-02, ADR-001) | P1 | M | P0-06, P0-01 |
| MSC-P1-02 | Narrow integer range checks (F-05, ADR-002) — **done, TASK-013** | P1 | S | P0-06 |
| MSC-P1-03 | `@BsonEnum`: document, then deprecate (F-07, ADR-006) | P1 | S | P0-06 |
| MSC-P1-04 | `Option` field defaults — freeze (F-12, ADR-005) | P1 | S | P0-06 |
| MSC-P1-05 | Compile-checked documentation | P1 | M | P0-10 |
| MSC-P1-06 | `llms.txt` and generated `llms-full.txt` | P1 | S | P0-10, P1-05 |
| MSC-P1-07 | Verify MVP: structured results in `CodecTestKit` | P1 | M | — |
| MSC-P1-08 | Verify: ordered comparison and non-document roots | P1 | S | P1-07 |
| MSC-P1-09 | Verify: Extended JSON fixture runner | P1 | M | P1-07 |
| MSC-P1-10 | Extract language-neutral BSON contract fixtures | P1 | L | P0-06, P1-09, P0-02…P0-08 |
| MSC-P1-11 | Internal compile-time field model | P1 | M | P0-05 |
| MSC-P1-12 | Typed filters and updates | P1 | L | P1-11 |
| MSC-P1-13 | Agent Skill for library users | P1 | S | P0-10, P1-06 |
| MSC-P1-14 | Public API inventory and stability markers (A-12) | P1 | S | — |
| MSC-P2-01 | Schema snapshot format and comparator | P2 | XL | P1-11, P1-10 |
| MSC-P2-02 | `$jsonSchema` generation | P2 | M | P2-01 |
| MSC-P2-03 | Snapshot assertion API for CI | P2 | M | P2-01 |
| MSC-P2-04 | Typed sort, projection, index keys | P2 | M | P1-12 |
| MSC-P2-05 | Structured runtime diagnostics | P2 | M | P0-02…P0-08 |
| MSC-P2-06 | Public AI evaluation tasks | P2 | M | P1-07, P1-13 |
| MSC-P2-07 | Single-pass sealed encode (A-04) | P2 | M | benchmark baseline |
| MSC-P2-08 | Benchmark baseline recording | P2 | S | — |
| MSC-P2-09 | `CachedCodecRegistry` re-entrancy check (A-11) | P2 | S | — |
| MSC-P2-10 | Make registration order explicit (A-06, A-07) | P2 | S | — |
| MSC-P3-01 | Lower-allocation decode path (A-03) | P3 | L | P2-08, P1-10 |
| MSC-P3-02 | Optional `laws` artifact (ScalaCheck) | P3 | M | P1-07 |
| MSC-P3-03 | Separate testkit/verify artifact | P3 | M | P1-09, a real consumer |
| MSC-P3-04 | sbt plugin / CLI | P3 | L | P2-03 |
| MSC-P3-05 | Field naming policies | P3 | M | P0-05 |
| MSC-P3-06 | Multi-language fixture consumers | P3 | XL | P1-10 |
| MSC-P3-07 | External index registration (Context7 etc.) | P3 | S | P1-06 |
| MSC-P3-08 | 2.0 public-surface reduction | P3 | M | P1-14 |
| MSC-P3-09 | 2.0 contract tightening (compile-time rejections) | P3 | M | P0-07, P0-08, P1-03 |
| MSC-P3-10 | Generate historical-data audit queries from model metadata | P3 | M | — |

---

## P0

### MSC-P0-01 — Position-matrix characterization tests

* **Problem:** writer and reader use asymmetric dispatch tables (A-02); defects F-01, F-02, F-03,
  F-05, F-11 were found only by ad-hoc probes. No test exercises a scalar in every position.
* **Solution:** a spec that, for each supported scalar (`String, Int, Long, Double, Float, Boolean,
  Byte, Short, Char, UUID, ObjectId, java.math.BigDecimal, Instant`) and each position (direct,
  `Option`, `List`, `Vector`, `Set`, `Map[String, _]` value), asserts encode / decode / round trip
  with `MongoClient`-equivalent default providers. Known defects are expressed with ScalaTest's
  `pendingUntilFixed` so the suite is green and flips when fixed.
* **Reuse:** `CodecTestKit`, `SupportedTypeContractSpec` structure, audit probes in
  [BUILD_BASELINE.md](BUILD_BASELINE.md#behavior-probes).
* **Dependencies:** none. **Scope:** test code only.
* **Non-goals:** fixing anything; adding new supported types.
* **Acceptance:** every probe row in BUILD_BASELINE has a matching test; suite green on the CI
  Scala matrix; pending cases list the finding ID.
* **Tests:** the spec itself. **Complexity:** M.
* **Progress (TASK-002, 2026-12-06, uncommitted):** implemented as test code only under
  `src/test/scala/io/github/mbannour/mongo/codecs/regression/` (`BsonPositionMatrixSpec`,
  `FindingRegressionSpec`, `KnownDefects` + `KnownDefectsSpec`) and
  `integration/src/test/scala/io/github/mbannour/mongo/codecs/regression/DefaultRegistryRegressionSpec`.
  Deviation from the plan above: known defects use a pinned `knownDefect` marker instead of
  `pendingUntilFixed`, which would accept any exception. Results per cell:
  [BSON_TEST_COVERAGE_MATRIX.md](BSON_TEST_COVERAGE_MATRIX.md); open questions:
  [BSON_COMPATIBILITY_DECISIONS.md](BSON_COMPATIBILITY_DECISIONS.md) (input to MSC-P0-06).
  Acceptance status: all probe rows covered except cross-module derivation (needs a second module);
  suite green locally on the Scala/driver selection listed in the coverage matrix — the full CI
  matrix has not been run.

### MSC-P0-02 — Decode map entries with the map's value type (F-04)

* **Problem:** `readDocument` looks map keys up in the enclosing class's field table
  (`CaseClassCodecGenerator.scala:381`); a key equal to a sibling field name decodes with the
  wrong type.
* **Solution:** when decoding a map, use only the map's own value-type list for every entry.
* **Reuse:** existing `readValue`. **Dependencies:** P0-01.
* **Scope:** `CaseClassCodecGenerator.readDocument`. **Non-goals:** changing map encoding.
* **Compatibility:** encode unchanged; decode now reads exactly what encode wrote. Documents that
  decoded "successfully" with a coerced type would now decode with the declared type — note in
  CHANGELOG.
* **Acceptance:** `MapKeyClash` probe round-trips; nested maps (`Map[String, Map[String, Int]]`)
  and maps of case classes covered; all `compat/*` green.
* **Tests:** regression for F-04, nested-map variant, key equal to a field of a *nested* class.
* **Complexity:** S.
* **Progress (TASK-003, 2026-12-06, uncommitted): implemented.** One production file,
  `CaseClassCodecGenerator.scala` (+17 / −22): the map branch of `readDocument` reads every entry
  with the map's own `typeArgs`, and the enclosing field table is no longer threaded through
  `readValue`/`readArray`/`readDocument`. Tests: the 3 F-04 markers in `FindingRegressionSpec`
  and the 1 in `DefaultRegistryRegressionSpec` converted to plain assertions; new
  `MapValueDecodingSpec` (26 tests; 17 of them fail on the unfixed decoder). CHANGELOG
  `[Unreleased]` entry added. Acceptance: met. The `MapKeyClash` probe round-trips; nested maps,
  maps of case classes and keys equal to fields of nested classes are covered; all `compat/*` specs
  are green. Results: [BUILD_BASELINE.md § TASK-003](BUILD_BASELINE.md#task-003-verification-f-04-fix).

### MSC-P0-03 — `Float` in `Option`, collections and map values (F-01)

* **Problem:** `writeOptionField` has no `Float` case; encode fails with `No codec found for type: float`.
* **Solution:** add the `Float` → Double case (same representation as a direct `Float` field,
  `CaseClassBsonWriter.scala:59-60`); confirm decode path handles Double → Float in those positions.
* **Dependencies:** P0-01. **Scope:** `CaseClassBsonWriter.writeOptionField`, decode check.
* **Non-goals:** other missing types (handled in P0-07, P1-01).
* **Compatibility:** previously no data could be written; new representation equals the frozen
  direct-field one.
* **Acceptance:** `Option[Float]`, `List[Float]`, `Map[String, Float]` round-trip; golden BSON for
  each. **Complexity:** S.
* **Progress (TASK-004, 2026-12-06, uncommitted): implemented.** `CaseClassBsonWriter.writeOptionField`
  gained the `Float` case (+4 lines); the decoder was not changed. Tests: the 10 F-01 matrix cells
  and the F-01 integration test became plain assertions; new `FloatContainerSpec` (25 tests) and one
  integration test that reads the stored types back raw. CHANGELOG `[Unreleased]` entry added.
  Acceptance: met. The "golden BSON" is hand-built `BsonDocument` expectations in the specs
  (doubles as literals, compared by raw bits where needed), not new files under
  `src/test/resources/golden/`. Results:
  [BUILD_BASELINE.md § TASK-004](BUILD_BASELINE.md#task-004-verification-f-01-fix).
* **Regression found and repaired (TASK-006, 2026-12-06, uncommitted).** The TASK-004 change
  also replaced the output of a codec the application had registered for the primitive `float`
  class, and bypassed such a codec when it refused a value. In v1.0.1 (published jar and tag
  sources, measured) that codec wrote these positions; it was the only way to make them encode.
  Repair: `writeOptionField` asks the registry for primitive `float` once per generated codec
  (`CachedCodecRegistry.lookupOrNull`, `private[mbannour]`, absence remembered), uses the codec if
  there is one — with v1.0.1's error wrapping — and writes the double only if there is none. The
  decision is made before anything is written. *Superseded by TASK-008 (R-A, R-B below): absence
  is now established through the `CodecProvider` contract, nothing is remembered, and
  `lookupOrNull` was removed.* Evidence and matrix:
  [TECHNICAL_AUDIT.md § F-01](TECHNICAL_AUDIT.md#f-01--float-in-option-collections-and-map-values-fails-on-encode-high),
  [BUILD_BASELINE.md § TASK-006](BUILD_BASELINE.md#task-006-verification-float-custom-codec-repair).
  **Still undefined (no decision taken):** whether a codec registered only for `java.lang.Float`
  should also apply to these positions. Today it applies to nested collections and to decoding
  only, as in v1.0.1. Changing that would change successful writes, so it is a minor-release
  decision for the maintainer, not part of 1.0.2.

### MSC-P0-04 — Key field tables unambiguously; drop unused nested tables (F-06, A-08)

* **Problem:** field tables are keyed by simple name and include nested classes nobody reads; a
  nested type sharing the root's simple name replaces the root's table.
* **Solution:** generate only the root's table (nested types decode via their own codecs), removing
  the lookup by name entirely; same review for `ClassToCaseFlagMap`.
* **Dependencies:** P0-01. **Scope:** `CaseClassFieldMapper`, `CaseClassCodecGenerator.decode`.
* **Non-goals:** changing persisted output.
* **Acceptance:** `Item(name, inner: Other.Item)` probe round-trips; generated code size for a
  nested model measurably smaller (record before/after bytecode size of one test model).
* **Tests:** regression for F-06; existing nested/recursive specs. **Complexity:** S.

### MSC-P0-05 — Single persisted-name resolver (A-01, F-08, F-09)

* **Problem:** three implementations of the persisted-name rule; `MongoFieldMapper` ignores
  `@BsonId` and caches by simple name; named-argument `@BsonProperty(key = …)` crashes the codec
  macro.
* **Solution:** one compile-time function in `bson/macros` returning the persisted name (handles
  positional and named arguments, `@BsonId`); `CaseClassBsonWriter`, `CaseClassFieldMapper`,
  `CaseClassFactory`, `MongoPath` and `MongoFieldMapper` call it. Key `MongoFieldMapper`'s cache by
  fully qualified name (or remove the cache).
* **Reuse:** `AnnotationName.findAnnotationValue`. **Dependencies:** none.
* **Non-goals:** naming policies (P3-05); new metadata types (P1-11).
* **Compatibility:** codec output unchanged. `MongoFieldMapper` output changes for `@BsonId`
  fields (`id → _id`) — a bug fix, but observable: CHANGELOG entry. Public signatures unchanged
  (MiMa).
* **Acceptance:** named-argument form compiles and maps correctly in codec, path and mapper;
  `MongoFieldMapper.asMap[WithId]` returns `_id`; two same-named types in different packages get
  their own mappings.
* **Tests:** regressions for F-08 (both parts), F-09 (codec, `MongoPath`, mapper). **Complexity:** M.

### MSC-P0-06 — Contract decisions record for undefined semantics

* **Problem:** the UNDEFINED rows in [BSON_CONTRACT_AUDIT.md](BSON_CONTRACT_AUDIT.md) need a
  maintainer decision before code or specification can follow.
* **Solution:** one decision record per item under `docs/architecture/decisions/`.
* **Dependencies:** none. **Scope:** documentation only; **requires maintainer approval** of each
  decision. **Non-goals:** implementation.
* **Acceptance:** each UNDEFINED row links to an approved decision. **Complexity:** S.
* **Progress (TASK-002):** open items listed with observed behavior and candidates.
* **Progress (TASK-005):** ADR-001…ADR-007 written, all **PROPOSED**, indexed in
  [BSON_COMPATIBILITY_DECISIONS.md](BSON_COMPATIBILITY_DECISIONS.md), with the general rules and
  release strategy in [BSON_COMPATIBILITY_POLICY.md](BSON_COMPATIBILITY_POLICY.md) and probe
  evidence in `decisions/evidence/task-005/`. **Remaining:** maintainer approval of each ADR. The
  acceptance criterion is not met until then.

### MSC-P0-07 — `Option` as collection element / map value (F-03, ADR-003)

**(a) Reader done in TASK-017 (2026-12-07), for 1.1.0.** ADR-003 accepted (O-1, M-A, N-1, reader
first). `flattenTypeArgs` keeps nested `Option` markers; `readValue` → `readOptionalElement`. The two
F-03 decode markers are `[FIXED]`; the four round-trip markers stay `[KNOWN_FAILURE]` until **(b)**,
the writer, ships in a later release. Details:
[ADR-003 § Implementation](decisions/ADR-003-optional-collection-elements.md#implementation-task-017).

* **Problem:** `List[Option[T]]`, `Map[String, Option[T]]` compile, fail on encode, and decode to raw
  elements in an `Option`-typed collection.
* **Solution (ADR-003, proposed):** `None` ↔ BSON `null`, `Some(v)` ↔ `v`, order and length kept, map
  keys kept, independent of `NoneHandling`; `Option[Option[T]]` gets a precise runtime error.
  Deliver in two parts: **(a) decode** (readers first), **(b) encode**.
* **Dependencies:** ADR-003 approved; **P0-08** (both change `readArray`; land P0-08 first);
  P1-01 step 2 touches the same writer function (serialize the edits).
* **Reuse:** `flattenTypeArgs` type info (extend it to keep `Option`-ness per type argument);
  existing per-type cases in `writeOptionField`.
* **Files:** `CaseClassCodecGenerator.scala` (`readArray`, `readDocument`), `CaseClassBsonWriter.scala`
  (`writeOptionField`), `CaseClassFieldMapper` (type info).
* **Tests:** ADR-003 "Required regression tests" (golden both directions; typed assertions;
  `Map("k" -> None)` ≠ `Map()`; `NoneHandling` independence; integration null-matching).
* **Compatibility:** no successful write changes; reads that were ill-typed become well-typed; old
  versions read new documents ill-typed, hence (a) before (b). Release: minor.
* **Non-goals:** `Option[Option[T]]` support; compile-time rejection (2.0); field-level `NoneHandling`.
* **Complexity:** M. **Approval:** requires the maintainer to approve ADR-003 first; the task implements only the approved option.

### MSC-P0-08 — Collection kinds on decode (F-11, ADR-004)

**`IndexedSeq` done in TASK-016 (2026-12-07), for 1.1.0.** ADR-004 option A approved; `IndexedSeq[T]`
and `collection.IndexedSeq[T]` decode into a `Vector` (exact class match in `readArray`). The four
matrix markers are ordinary tests; `IndexedSeqDecodingSpec` added. The diagnostic for unsupported
kinds is **deferred** as **MSC-P0-08b** (it changes an exception message: keep `RuntimeException`,
raise it before reading, name model, field and kind, list the supported kinds). Details:
[ADR-004 § Implementation](decisions/ADR-004-collection-contracts.md#implementation-task-016).

* **Problem:** only `List`/`Seq`/`Iterable`, `Vector`, `Set` and immutable `Map` decode; 15 other kinds
  compile, encode and fail late with "Error casting field".
* **Solution (ADR-004, proposed):** add `IndexedSeq` (decoded as `Vector`); for every other kind, a
  diagnostic naming model, field and declared kind and listing the supported kinds, raised before
  the array is read; exception type unchanged (`RuntimeException`). Compile-time rejection is a 2.0
  item (P3-08).
* **Dependencies:** ADR-004 approved. **Reuse:** existing `readArray` branches; keep the supported
  list in one place next to `flattenTypeArgs`.
* **Files:** `CaseClassCodecGenerator.scala` (`readArray`), `CaseClassFactory.scala` (message).
* **Tests:** convert the `IndexedSeq` matrix cells; a table-driven spec over every kind in ADR-004
  (compile acceptance, encode BSON, decoded class conforms or exact diagnostic); `Set` multiplicity;
  duplicate map keys pinned before documented.
* **Compatibility:** no write change; previously failing decodes work or fail more clearly.
  Release: patch-eligible, ship with the minor read-side release.
* **Non-goals:** any kind beyond `IndexedSeq`; `Factory`-based construction; encode changes.
* **Complexity:** S. **Approval:** requires the maintainer to approve ADR-004 first; the task implements only the approved option.

### MSC-P0-09 — `BsonCodec.derived` registry (F-10, ADR-007)

**Documentation status (TASK-015):** step (1) was done in TASK-007. TASK-015 corrected its scope in
the Scaladoc, README, TROUBLESHOOTING and Skill: a `UUID` inside `Option`/collections/maps also fails
(no registry), only a direct `UUID` works (new F-10 `[REFERENCE]` tests). Step (2) waits for ADR-007.

* **Problem:** `BsonCodec.derived` uses an empty registry, so any field the registry must resolve
  (`ObjectId`, `Instant`, nested models, enums) fails at encode.
* **Solution (ADR-007, proposed):** (1) scaladoc + one README paragraph stating its scope;
  (2) additive `derivedWith[T](registry: CodecRegistry)` (name open) calling the same generator.
  `derived` itself unchanged. Deprecation of `derived` optional, later.
* **Dependencies:** ADR-007 approved. **Reuse:** `derivedImpl`, `CaseClassCodecGenerator.generateCodec`.
* **Files:** `BsonCodec.scala`; README.
* **Tests:** F-10 pending tests rewritten; `derivedWith` output byte-equal to `RegistryBuilder`
  output for ObjectId, `Instant`, nested, annotated and `ignoreNone` models; MiMa green.
* **Compatibility:** additive API; no BSON change. Release: (1) patch, (2) minor.
* **Non-goals:** a hidden default registry; sealed hierarchies in `BsonCodec`.
* **Complexity:** S. **Approval:** requires the maintainer to approve ADR-007 first; the task implements only the approved option.

### MSC-P0-10 — Documentation accuracy pass

* **Problem:** stale or misleading statements (B-04, F-07 in `docs/ENUM_SUPPORT.md`); confirmed
  "compiles then fails" shapes are not listed in the README.
* **Solution:** correct `docs/README.md` (given `CodecConfig`), `docs/ENUM_SUPPORT.md` (`@BsonEnum`),
  `CONTRIBUTING.md` (Scala versions, doc path), the CI comment, `ROADMAP.md` 1.0 checklist; add
  F-01..F-04, F-10, F-11 to the README "Compiles, then fails" list until fixed; refresh
  `docs/internal/SUPPORTED_TYPES_AUDIT.md`.
* **Additions from TASK-005 (each only after its ADR is approved):** UUID query guidance and the
  `docs/BSON_TYPE_MAPPING.md:50-52` correction (ADR-001, O-3); the stale comment in
  `SupportedTypeContractSpec.scala:86-87` (O-3); `Option` defaults rule (ADR-005); `@BsonEnum`
  (ADR-006, supersedes the line above); `BsonCodec` scope (ADR-007); the `Char` "code point" wording
  (ADR-002: UTF-16 code unit). These are tracked in the respective tasks; this task only
  collects the README edits so they ship together.
* **Non-goals:** rewriting deep dives; describing planned APIs as available.
* **Acceptance:** every corrected statement cites the test or code that supports it. **Complexity:** S.

### MSC-P0-11 — Build hygiene

* **Problem:** invalid `.scalafix.conf` (B-01), malformed `-Wconf` (B-02), no `.gitattributes`
  (B-03), examples not compiled in CI (B-05).
* **Solution:** fix the two scalafix options for 0.14.x (or remove the config if scalafix is not
  used); split the `-Wconf` filters correctly; add `* text=auto eol=lf`; add
  `examples/compile` to CI.
* **Non-goals:** turning scalafix on in CI (separate decision).
* **Acceptance:** `sbt "scalafixAll --check"` either passes or is intentionally removed; no
  `-Wconf` parse warning; format check passes on an `autocrlf=true` checkout. **Complexity:** S.

---

## P1

### MSC-P1-01 — UUID representation consistency (F-02, ADR-001)

**Documentation status (TASK-015):** the step 1 documentation (README footnote and `uuid.toString`
query guidance, BSON_TYPE_MAPPING O-3, TROUBLESHOOTING, Skill) is complete and accurate. The
remaining step 1 item, the O-2 diagnostic that distinguishes "no codec" from "codec refused",
changes an exception message and is split out as **MSC-P1-01a** (implementation, patch or minor;
not documentation work).

* **Problem:** direct UUID fields are strings; `Option`/collection/map positions use the registry
  codec, which fails under the default registries and writes Binary when a representation is
  configured. `Filters.eq(field, uuid)` cannot match direct fields (O-4).
* **Solution (ADR-001, proposed):** **step 1** (patch) — README footnote and query guidance
  (`uuid.toString`), fix `docs/BSON_TYPE_MAPPING.md:50-52` (O-3), make the writer's diagnostic
  distinguish "no codec" from "codec refused" (O-2). **Step 2** (minor) — in derivation-written
  positions only, at **encode time**: if the registry's `Codec[UUID]` is the driver `UuidCodec` with
  `UNSPECIFIED`, write the string; otherwise delegate (keeps configured Binary and custom codecs).
* **Dependencies:** ADR-001 approved; serialize edits to `writeOptionField` with P0-07(b).
* **Reuse:** existing `registry` expression in `writeOptionField`; the direct-field string write.
* **Files:** `CaseClassBsonWriter.scala`; README; `docs/BSON_TYPE_MAPPING.md`.
* **Tests:** ADR-001 list. **Preservation tests first** (STANDARD, JAVA_LEGACY and the
  `withUuidRepresentation`-wrapped registry keep Binary 4/3 byte-for-byte), then default-registry
  cells become strings; custom codec precedence; historical reads; integration `eq(uuid.toString)`.
* **Compatibility:** no successful write changes; old versions read the new strings. The pending
  F-02 STANDARD test asserts a candidate that is not recommended and must be rewritten.
* **Non-goals:** changing direct fields; Binary by default; nested driver-written positions; an
  opt-in `FollowRegistry` policy (deferred, ADR-001 option D).
* **Complexity:** S (step 1), M (step 2). **Approval:** requires the maintainer to approve ADR-001 first; the task implements only the approved option.

### MSC-P1-02 — Narrow integer range checks (F-05, ADR-002)

**Done in TASK-013 (2026-12-07), for 1.1.0.** ADR-002 option A approved with the driver-style
message (no field context, so no reader signature changed). The 14 pending tests are `[FIXED]`;
`NumericNarrowingSpec` covers boundaries and rejection in nine positions per type. Details:
[ADR-002 § Implementation](decisions/ADR-002-numeric-overflow.md#implementation-task-013).

* **Solution (ADR-002, proposed):** range-check the Int32 fast paths for `Byte`, `Short`, `Char`
  (`CaseClassCodecGenerator.scala:273-275`); throw `BsonInvalidOperationException` in the driver's
  message style, with the field name where the generated reader has it. No legacy mode.
* **Dependencies:** ADR-002 approved; none in code. **Reuse:** the `readFloat` pattern (`:277-286`).
* **Files:** `CaseClassCodecGenerator.scala`.
* **Tests:** convert the 14 F-05 pending tests; boundaries accepted and just-outside rejected in
  direct, `Option`, `List`, `Vector`, `Set`, map and nested positions; Int64/Double/Decimal128 rows
  unchanged; `Char` from a one-character string unchanged; golden specs green.
* **Compatibility:** writes unchanged; reads of out-of-range Int32 that silently corrupted now fail.
  Release: **minor** with a "Behavior change" note.
* **Non-goals:** `null` → `0`; new coercions; `Char` nested-string inconsistency (O-1).
* **Complexity:** S. **Approval:** requires the maintainer to approve ADR-002 first; the task implements only the approved option.

### MSC-P1-03 — `@BsonEnum`: document, then deprecate (F-07, ADR-006)

**Documentation status (TASK-015):** step (1) was done in TASK-007 (`BsonEnum` Scaladoc,
`docs/ENUM_SUPPORT.md`, README, Skill); TASK-015 only refreshed a stale version note. Step (2),
deprecation, waits for ADR-006 approval.

* **Solution (ADR-006, proposed):** (1) correct `docs/ENUM_SUPPORT.md` and the `BsonEnum` scaladoc:
  the annotation has never affected derived codecs; use `EnumValueCodecProvider[E, V]`;
  (2) `@deprecated` on `BsonEnum`. Do **not** honour the annotation in place (it would change
  successful writes and override custom codecs).
* **Dependencies:** ADR-006 approved. **Files:** `docs/ENUM_SUPPORT.md`, `BsonEnum.scala`, README.
* **Tests:** rewrite the two F-07 pending tests to assert inertness; compile-checked replacement
  example in direct, `Option`, `List` positions; deprecation message names the replacement.
* **Compatibility:** no BSON change. Release: (1) patch, (2) minor (new warning under `-Werror`).
* **Non-goals:** codec behavior change; removing the factory branch or the reflective lookup (after
  deprecation ships); the `forOrdinalEnum` `code` fallback (O-7) — test it before any change.
* **Complexity:** S. **Approval:** requires the maintainer to approve ADR-006 first; the task implements only the approved option.

### MSC-P1-04 — `Option` field defaults (F-12, ADR-005)

**Documentation status (TASK-015, 2026-12-07):** current behavior is documented (README "`Option`
and `None`" and "Schema evolution" rows, BSON_TYPE_MAPPING, TROUBLESHOOTING): absent and `null`
decode to `None`, a `Some(x)` default is not applied, and under `ignoreNone` `None` round-trips as
`None` (new F-12 `[REFERENCE]` test). ADR-005 stays PROPOSED; the F-12 `[DECISION_REQUIRED]` marker
still asserts the rejected candidate and is rewritten only after approval.

* **Solution (ADR-005, proposed):** **freeze** current behavior — an absent or `null` `Option` field
  decodes to `None` whatever its default — and document it (README "Schema evolution" row and the
  "`Option` and `None`" section). Applying the default is rejected for 1.x: it breaks the `None`
  round trip under `ignoreNone`, changes the decoded meaning of existing documents, and contradicts
  the README's "switching is safe for readers".
* **Dependencies:** ADR-005 approved. **Files:** README; tests only.
* **Tests:** new `compatibility/` spec: `{}`/`{"o": null}` → `None` for `= Some(5)`, `= None`, no
  default, under both `NoneHandling` values, direct and nested; `None` round trip under `ignoreNone`;
  malformed value still an error. Rewrite the F-12 pending test (it asserts the rejected option).
* **Compatibility:** none (no code change). Release: patch.
* **Non-goals:** any code change; non-`Option` `null` → `0` (candidate future D-08).
* **Complexity:** S. **Approval:** requires the maintainer to approve ADR-005 first; the task implements only the approved option.

### MSC-P1-05 — Compile-checked documentation

* **Problem:** README and `docs/*` snippets are not compiled (B-05).
* **Solution:** compile documentation snippets in CI (mdoc is the usual sbt choice; it is a build
  plugin, not a runtime dependency — maintainer approval needed for the new build dependency).
  Snippets that need a server use `CodecTestKit` instead of a live database.
* **Acceptance:** CI fails when a documented snippet stops compiling; no README example refers to
  a non-existent API. **Complexity:** M.

### MSC-P1-06 — `llms.txt` and generated `llms-full.txt`

* **Solution:** hand-written root `llms.txt` (install line, quick start, supported types, known
  sharp edges, links); `llms-full.txt` generated in CI from README + curated docs.
* **Non-goals:** registering with external indexes (P3-07).
* **Acceptance:** every API named in `llms.txt` exists at the tagged version (checked by P1-05).
  **Complexity:** S.

### MSC-P1-07 — Verify MVP: structured results in `CodecTestKit`

* **Problem:** verification results are `AssertionError` text; the useful diff helpers are private.
* **Solution:** add a non-throwing `verify*` API returning a structured difference list (path,
  kind, expected, actual), built on the existing `deepDiff`; keep `assert*` as wrappers.
* **Reuse:** `CodecTestKit.deepDiff`, `diff`, `prettyPrint`, `checkCodecSymmetry`.
* **Non-goals:** new module; ScalaCheck; fixture files.
* **Acceptance:** works with a derived codec, an official driver codec and a hand-written codec in
  tests; no dependency on `io.github.mbannour.bson.macros`; existing `CodecTestKit` specs
  unchanged; MiMa green. **Complexity:** M.

### MSC-P1-08 — Verify: ordered comparison and non-document roots

* **Solution:** opt-in field-order-sensitive comparison; verification of scalar-root codecs
  (enums, value types) by wrapping in a one-field document. **Complexity:** S.

### MSC-P1-09 — Verify: Extended JSON fixture runner

* **Solution:** load fixtures (Extended JSON v2 canonical, parsed with `BsonDocument.parse`), run
  encode/decode/round-trip expectations through P1-07, report per fixture.
* **Non-goals:** a model description language (P1-10).
* **Acceptance:** at least the four existing `golden/*.json` files run through the runner.
  **Complexity:** M.

### MSC-P1-10 — Extract language-neutral BSON contract fixtures

* **Solution:** convert the DOC+TEST and TEST rows of
  [BSON_CONTRACT_AUDIT.md](BSON_CONTRACT_AUDIT.md) into `spec/` fixtures executed by P1-09; keep the
  original Scala specs until each fixture is green.
* **Dependencies:** P0-06 decisions, P0-02…P0-08 fixes, P1-09.
* **Non-goals:** a general schema language; non-Scala runners.
* **Acceptance:** every frozen semantic has a fixture; removing a fixture or changing an expected
  document fails CI. **Complexity:** L.

### MSC-P1-11 — Internal compile-time field model

* **Solution:** one function producing `(scalaName, persistedName, type, isOption, hasDefault,
  isIgnored, isId)` per field, used by the macros; `private[mbannour]`.
* **Dependencies:** P0-05. **Non-goals:** runtime/public metadata (P2-01).
* **Acceptance:** codec macros use it with no change in generated output for the `compat/*`
  models. **Complexity:** M.

### MSC-P1-12 — Typed filters and updates

* **Solution:** compile-time checked filter/update builders returning `org.bson.conversions.Bson`,
  built on `MongoPath` and P1-11; values encoded with the collection's registry.
* **Reuse:** `MongoPath`; review DSL prior art on branch `reposition-post-driver-5.7` (`ede6afd`).
* **Non-goals:** aggregation; effect-system wrappers.
* **Acceptance:** wrong value type for a field is a compile error with a frozen diagnostic;
  integration tests against MongoDB for every operator; a UUID/enum field filter matches stored
  documents. **Complexity:** L.

### MSC-P1-13 — Agent Skill for library users

* **Solution:** a Skill describing: register every nested type, choose enum providers, verify the
  stored shape with `CodecTestKit.assertBson`, known sharp edges. **Acceptance:** each step runs
  against the released version (checked by P1-05). **Complexity:** S.

### MSC-P1-14 — Public API inventory and stability markers (A-12)

* **Solution:** list intended public API in README; mark the rest as internal in Scaladoc; no
  removals. **Acceptance:** list matches MiMa-visible symbols with each classified. **Complexity:** S.

---

## P2

### MSC-P2-01 — Schema snapshot format and comparator
Snapshot of a registered model under a given `CodecConfig` as canonical JSON; comparator
classifying changes as compatible / breaking / data-loss, with rules tested against
`compat/ModelEvolutionCompatibilitySpec`. Custom-codec fields marked opaque; enum fields record the
provider kind. **Depends on** P1-11, P1-10. **Non-goals:** migrations. **Acceptance:** each of the
37 model-evolution cases is classified identically by the comparator. **Complexity:** XL.

### MSC-P2-02 — `$jsonSchema` generation
From P2-01 snapshots; `NoneHandling` reflected in nullability/required. **Acceptance:** generated
schemas accepted by MongoDB validation in integration tests for all `compat/*` models.
**Complexity:** M.

### MSC-P2-03 — Snapshot assertion API for CI
A test-framework-agnostic assertion comparing a committed snapshot with the current model.
**Acceptance:** usable from ScalaTest and MUnit without plugins. **Complexity:** M.

### MSC-P2-04 — Typed sort, projection, index keys
Following P1-12. **Complexity:** M.

### MSC-P2-05 — Structured runtime diagnostics
Stable error codes and field paths in runtime failures (missing field, type mismatch, unknown
discriminator, no codec). Message text stays compatible where tests freeze it. **Complexity:** M.

### MSC-P2-06 — Public AI evaluation tasks
A small public set of "store this document shape" tasks graded deterministically by
`CodecTestKit` fixtures, not by an LLM. **Complexity:** M.

### MSC-P2-07 — Single-pass sealed encode (A-04)
Write the discriminator then delegate to the subtype codec without a temporary document; output
byte-identical (frozen by `compat/SealedTraitCompatibilitySpec`). Only with P2-08 numbers.
**Complexity:** M.

### MSC-P2-08 — Benchmark baseline recording
Run `CodecRoundTripBench` with fixed JMH parameters, record environment and results in
`docs/BENCHMARKS.md`. Prerequisite for any performance claim. **Complexity:** S.

### MSC-P2-09 — `CachedCodecRegistry` re-entrancy check (A-11)
Write a test that would trigger a recursive `computeIfAbsent`; fix only if it reproduces.
**Complexity:** S.

### MSC-P2-10 — Make registration order explicit (A-06, A-07)
Document (and test) that config is captured at `register` time and that the base registry
precedes `withCodec`. Optionally add a diagnostic when `configure` follows `register`. No change
to resolution order without a decision. **Complexity:** S.

---

## P3

| ID | Task | Notes | Size |
|---|---|---|---|
| MSC-P3-01 | Lower-allocation decode path (A-03) | Only with P2-08 numbers; must keep every null/default semantic | L |
| MSC-P3-02 | Optional `laws` artifact (ScalaCheck) | Keeps ScalaCheck out of the core | M |
| MSC-P3-03 | Separate testkit/verify artifact | Only when an external consumer needs it without derivation | M |
| MSC-P3-04 | sbt plugin / CLI for snapshots and verification | After P2-03 proves the format | L |
| MSC-P3-05 | Field naming policies (snake_case, …) | Changes persisted names: opt-in only | M |
| MSC-P3-06 | Multi-language fixture consumers | Needs P1-10 and a non-Scala consumer | XL |
| MSC-P3-07 | External index registration (Context7 etc.) | Verify listing independently before announcing | S |
| MSC-P3-08 | 2.0 public-surface reduction | Remove what P1-14 marked internal; major version only | M |
| MSC-P3-09 | 2.0 contract tightening (ADR-003, ADR-004, ADR-006) | Compile errors for unsupported collection kinds and `Option[Option[T]]`; optional removal of `@BsonEnum`; any change of a successful default representation (e.g. UUID) only by a new decision. Major version only; requires the 1.x diagnostics first | M |
| MSC-P3-10 | Generate historical-data audit queries from model metadata | Emit MongoDB queries that find stored values the decoder would reject (e.g. out-of-range `Byte`/`Short`/`Char`, F-05), including nested collections and `Map` values, which the hand-written `$or` query in TROUBLESHOOTING does not reach. Idea recorded in TASK-015; not started | M |
