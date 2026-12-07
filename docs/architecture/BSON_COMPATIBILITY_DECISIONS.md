# BSON compatibility decisions — index

**Every decision below is PROPOSED. None is approved.** Only the maintainer can approve a decision.
Until then, the pending tests (`knownDefect` markers) stay as they are.

This file is the index. The **canonical text of each decision is its ADR** under
[`decisions/`](decisions/): context, measured behavior, documented contract, specification
references, options, recommendation, compatibility analysis, migration, risks, open questions,
implementation scope, tests and release class. The general rules the ADRs apply, and the release
strategy, are in [BSON_COMPATIBILITY_POLICY.md](BSON_COMPATIBILITY_POLICY.md). Do not restate ADR
content here; link to it.

History: D-01…D-07 were opened in TASK-002 with observed behavior and candidates. TASK-005
(MSC-P0-06) replaced those entries with the ADRs, which add probe evidence
([decisions/evidence/task-005/](decisions/evidence/task-005/)), official specification references and
recommendations. Measured on revision `43aeb95` (v1.0.1) plus the uncommitted TASK-003/TASK-004
fixes, Scala 3.3.9, driver 5.15.0, JDK 21.

## Approval workflow

1. The maintainer approves, rejects or amends an ADR. Its **Status** line changes to `APPROVED` (or
   `REJECTED`/`SUPERSEDED`) with the date. The table below is updated to match.
2. Only then does the implementing backlog task start. It replaces the decision's pending tests with
   plain assertions of the **approved** option. Some pending tests assert a candidate the ADR does
   not recommend (F-02 under STANDARD, F-07, F-10, F-12); those are rewritten, not "made to pass".
3. Persisted-data changes are recorded in the CHANGELOG with the ADR's compatibility analysis.

## Decisions

| ID | Topic (finding) | Recommended (short) | Release class | Status | Record |
|---|---|---|---|---|---|
| D-01 | UUID by position (F-02) | Keep every successful representation. Document query guidance and fix the diagnostic, then write a string only in derivation-written container positions whose registry UUID codec is UNSPECIFIED (decided at encode time). No Binary-by-default in 1.x | patch, then minor | PROPOSED | [ADR-001](decisions/ADR-001-uuid-representation.md) |
| D-02 | Narrow integer overflow (F-05) | Reject out-of-range Int32 for `Byte`/`Short`/`Char` with `BsonInvalidOperationException`; no legacy mode | minor | **ACCEPTED** (2026-12-07), implemented for 1.1.0 | [ADR-002](decisions/ADR-002-numeric-overflow.md) |
| D-03 | `Option` elements / map values (F-03) | `None` ↔ `null`, keys kept, order and length kept, independent of `NoneHandling`. `Option[Option[T]]`: runtime error in 1.x, compile error in 2.0 | minor (decode first) | **ACCEPTED** (2026-12-07): reader implemented for 1.1.0; writer in a later release | [ADR-003](decisions/ADR-003-optional-collection-elements.md) |
| D-04 | Collection kinds (F-11) | Supported: `List`, `Seq`, `collection.Seq`, `Vector`, `IndexedSeq` (new), `Set`, `Iterable`, `Map[String, V]`, `Array[Byte]`. Others: precise diagnostic in 1.x, compile error in 2.0 | patch-eligible; 2.0 | **ACCEPTED** (2026-12-07): `IndexedSeq` implemented for 1.1.0; diagnostic deferred | [ADR-004](decisions/ADR-004-collection-contracts.md) |
| D-05 | `Option` field defaults (F-12) | **Freeze** absent/`null` → `None` and document it; the default is not applied (this challenges the preliminary preference) | patch (docs and tests) | PROPOSED | [ADR-005](decisions/ADR-005-optional-constructor-defaults.md) |
| D-06 | `@BsonEnum` (F-07) | Inert in every release; correct the documentation, then deprecate in favor of `EnumValueCodecProvider[E, V]`. Do not honour it in place | patch, then minor | PROPOSED | [ADR-006](decisions/ADR-006-enum-representation.md) |
| D-07 | `BsonCodec.derived` (F-10) | Keep it unchanged and document its scope; add a registry-taking entry point that uses the same generator | patch, then minor | PROPOSED | [ADR-007](decisions/ADR-007-bsoncodec-derived.md) |

## Cross-decision dependencies

| Decision | Depends on / interacts with | Why |
|---|---|---|
| D-03 | D-04 | Both change `readArray`. Implement D-04 (collection construction, diagnostics) first, then the element wrapping, to avoid two rewrites of one function |
| D-03 encode | D-03 decode | Rolling upgrade: readers before writers (policy §5) |
| D-01 step 2 | D-03 encode | Both add cases to `CaseClassBsonWriter.writeOptionField`; serialize the edits, not the decisions |
| D-05 | D-03 | None: defaults never apply to elements (stated in both) |
| D-06 | — | Independent; documentation first |
| D-07 | D-01 | `derivedWith(registry)` fixes the registry at creation, unlike `RegistryBuilder` providers. Document it with the ADR-001 encode-time rule |
| D-02 | — | Independent; single function |

## Observations recorded during TASK-005 (not decisions)

These are new facts found by the TASK-005 probes. They are listed as findings O-1…O-8 in
[TECHNICAL_AUDIT.md](TECHNICAL_AUDIT.md#observations-from-task-005), the canonical place for
defects. The ADRs reference them where relevant.

## Not decisions: confirmed defects

Invariant violations under every reasonable contract are tracked as `KNOWN_FAILURE`, not here:

* F-01 (Float in containers): **FIXED** in TASK-004; the custom-codec regression it introduced is repaired in TASK-006 ([TECHNICAL_AUDIT.md § F-01](TECHNICAL_AUDIT.md#f-01--float-in-option-collections-and-map-values-fails-on-encode-high)). Whether a `java.lang.Float`-only codec should govern `Option`/collection/map-value positions remains undefined.
* F-04 (map entries typed by a sibling field): **FIXED** in TASK-003.
* F-06 (same simple name).
* F-08 (`MongoFieldMapper` disagrees with the codec).
* F-09 (named-argument `@BsonProperty`).
* F-11 (declared collection type not decodable), whose remedy is scoped by D-04.
* F-13 (null String diagnostic).
