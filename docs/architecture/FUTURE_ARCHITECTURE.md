# Future architecture (proposal)

> **Audited revision:** `43aeb95a288c4bec11fd7ef8ed17cfab6f13d0ac` (tag `v1.0.1`), 2026-12-06.
>
> **Status: proposal. Nothing in this document exists unless it says "exists today".** All APIs
> named here are illustrative and none is committed. The concrete, ordered work items are in
> [IMPLEMENTATION_BACKLOG.md](IMPLEMENTATION_BACKLOG.md).

## Guiding constraints

* **Modular monolith first.** One published artifact today; add a separate artifact only when an
  actual consumer needs to depend on part of the library without the rest (for example, a
  verifier used by a team that does not derive codecs with this library). `ROADMAP.md` already
  defers `mongoscala3codec-testkit` on the same reasoning.
* **No new runtime dependencies in the core.** `mongo-scala-bson` stays the only one. ScalaCheck,
  JSON-schema libraries, CLI frameworks and the like go into optional modules if ever needed.
* **Persisted data first.** Any change that alters a stored representation needs a BSON
  compatibility analysis and a release note, and is held to the 1.x promise in `README.md`
  ("BSON wire compatibility").
* **Binary compatibility.** MiMa runs against 1.0.0 with no filters. New capabilities are
  additive; removals wait for 2.0.

## Capability map

| Capability | Exists today | Missing | Depends on |
|---|---|---|---|
| Core (derivation, interop) | Yes, with defects F-01..F-13 | Symmetric representation rules, fixes | — |
| Verify | `CodecTestKit` public API (5 methods) + private helpers | Structured results, fixtures, ordered comparison, non-document roots | Core stable |
| Specification | ~50 frozen semantics in `compat/*` specs (Scala-only) | Language-neutral fixture format, decisions on UNDEFINED rows | Verify (as runner), contract decisions |
| Shared metadata | Three separate name resolvers | One resolver; later a compile-time field model | — |
| Schema | Nothing | Snapshot format, compatibility rules, `$jsonSchema` | Shared metadata, Specification |
| Query | `MongoPath.of` (string paths) | Typed filters/updates/projections/sorts/indexes | Shared metadata |
| Tooling | CI matrices, MiMa | Snapshot check in CI, sbt task, CLI | Schema, Verify |
| AI integration | `AGENTS.md`, `CLAUDE.md` (this audit) | `llms.txt`, compile-checked docs, Skill, evaluation tasks | Docs accuracy |

---

## Core

**Reuse:** all of `mongo/codecs` and `bson/macros`.

**Required changes (smallest first):**

1. Fix the confirmed decode/encode asymmetries without changing any frozen representation:
   F-04 (map keys), F-01 (`Float` in nested positions), F-03 (`Option` elements), F-11
   (collection kinds), F-06 (simple-name key), F-09 (named annotation argument), F-10
   (`BsonCodec.derived` registry).
2. Decide, then fix, the defects that touch stored data: F-02 (UUID), F-05 (narrowing), F-12
   (`Option` defaults), F-07 (`@BsonEnum`).
3. Add a **position matrix test**: every supported scalar × {direct, `Option`, `List`, `Map`
   value} × {encode, decode, round trip}. This is the cheapest guard against A-02 and should be
   written before the fixes.
4. Later, only with benchmark evidence: single-pass sealed encode (A-04), lower-allocation decode
   (A-03).

**Risks:** fixes in `CaseClassBsonWriter`/`CaseClassCodecGenerator` are inline macro code, so a
change affects every user's generated code on recompile. MiMa does not see this; the
`compat/*` specs do. **Complexity:** S–M per defect. **Acceptance:** each defect has a failing
test first, all `compat/*` specs unchanged and green, MiMa green.

---

## Verify — independent codec verification

### What exists today

`CodecTestKit[T](codec: org.bson.codecs.Codec[T])` (`CodecTestKit.scala:43-114`) already accepts
**any** codec — derived, official-driver, hand-written, AI-generated, third-party. It depends only
on `org.bson` and on nothing in `bson/macros`. Public: `encode`, `decode`, `assertBson`,
`assertDecode`, `assertRoundTrip`. Private (`private[mbannour]`, `CodecTestKit.scala:127-663`):
`roundTrip(WithContext)`, `deepDiff`, `diff`, `bsonEquivalent`, `bsonArraysEquivalent`,
`bsonDeepContains`, `checkCodecSymmetry`, `codecSymmetryProperty`, `prettyPrint`.

### Gaps

| Gap | Why it matters |
|---|---|
| Results are `AssertionError` strings | Not consumable by CI tooling or agents |
| Document comparison is order-insensitive (`BsonDocument.equals`) | Cannot verify field order, which MongoDB treats as significant for embedded-document equality queries |
| Root must be a document | Enum, scalar and value-class codecs cannot be checked directly |
| No fixture format | Historical documents live inside Scala test code |
| No numeric-type strictness option beyond `equals` | `equals` is already type-strict (Int32 ≠ Int64), which is correct; state it as a guarantee |
| Property testing is private and ScalaCheck is a test-only dependency | Users must write their own generators and loops |

### Minimum viable independent verifier (recommended)

Extend `CodecTestKit` in place; do not create a new module yet.

1. Promote `deepDiff` to a public, structured result: a small ADT of differences
   (`Missing(path)`, `Unexpected(path)`, `TypeMismatch(path, expected, actual)`,
   `ValueMismatch(path, …)`, `OrderMismatch(path, …)`), produced by a `verify*` family that
   returns a value instead of throwing. Keep the five `assert*` methods as thin wrappers so the
   1.x API is unchanged.
2. Add an ordered comparison mode.
3. Support non-document roots by wrapping in a single-field document (`{"v": …}`) via
   `BsonDocumentWriter.writeName`, documented as such.
4. Accept fixtures as Extended JSON v2 **canonical** strings (`BsonDocument.parse` reads them
   already, so no new dependency).
5. Leave property testing out of the core. If wanted, an optional `laws` artifact with a
   ScalaCheck dependency can call the same `verify*` functions.

**Requirements on the codec under test:** only `Codec[T]`, plus an `EncoderContext`/`DecoderContext`
(defaults provided). A registry is the caller's concern — the verifier never builds one, which is
what keeps it independent of derivation.

**Custom serialization policies:** none needed in the verifier itself; policies are a property of
the codec. Fixtures should record which configuration (`NoneHandling`, discriminator strategy,
UUID representation) produced them.

**Risks:** promoting private helpers freezes their behavior under MiMa; review them first
(`bsonArraysEquivalent` is order-insensitive by design, `getNestedField` does not traverse arrays).
**Complexity:** M. **Acceptance:** a hand-written `Codec[T]` and an official driver codec are
verified by the same API in tests; no import from `io.github.mbannour.bson.macros` in the verifier
code path; existing `CodecTestKit` tests unchanged.

---

## Specification — implementation-independent contract

**Reuse:** the `compat/*` specs (16 files, 119 test cases) and `src/test/resources/golden/*.json`.

**Proposal:** an in-repository `spec/` directory of fixtures, each a small record:

```
id, description, model (language-neutral field list), configuration,
value (as Extended JSON of the expected decoded shape, or a description),
document (Extended JSON v2 canonical), direction (encode | decode | both),
expected (equal | error with category)
```

The Scala test suite would load these fixtures and run them through the Verify runner, replacing
hand-built `BsonDocument`s case by case (never deleting the existing specs until the fixture
equivalent is green).

**Prerequisite:** decisions on every UNDEFINED row of
[BSON_CONTRACT_AUDIT.md](BSON_CONTRACT_AUDIT.md). Freezing defects as normative would be worse
than having no specification.

**Risks:** the "model" half of a fixture is the hard part — a language-neutral way to say
"a record with an optional string `email`". Start with the subset needed by existing fixtures;
do not design a general schema language up front. **Complexity:** L.

---

<a id="shared-model-metadata"></a>

## Shared model metadata

### What exists today

There is no metadata abstraction. Compile-time knowledge is recomputed per macro:

| Metadata | Where it is computed | Exposed at runtime? |
|---|---|---|
| Scala field names, order | `primaryConstructor.paramSymss` in ~8 places | No |
| Persisted names | `AnnotationName.findAnnotationValue`, `MongoPath.annotationName`, `AnnotationName.extractAnnotationMap` | Only as `MongoFieldMapper` maps (diverging, F-08) |
| Field types | `CaseClassFieldMapper` (erased `Class` lists), `ClassToCaseFlagMap` | Erased, inside generated codecs only |
| Optionality, defaults, ignored | `CaseClassFactory`, `CaseClassBsonWriter`, `CaseClassCodecGenerator` validation | No |
| Discriminators | `CaseClassMapper.caseClassSubtypes` → `SubtypeDiscriminator` | Inside generated codecs (`private[mbannour]`) |
| Nested paths | `MongoPath` per call | Strings |

### Recommendation — smallest step first

1. **Now (no new abstraction):** make one compile-time function the only implementation of the
   persisted-name rule, and route the codec, `MongoPath` and `MongoFieldMapper` through it.
   This fixes F-08/F-09 and removes the duplication every later capability would otherwise copy.
2. **When the first consumer needs more than names** (typed filters need field types and
   optionality): introduce an internal, compile-time-only field model —
   `(scalaName, persistedName, TypeRepr, isOption, hasDefault, isIgnored, isId)` — built by one
   function in `bson/macros` and used by the macros. It stays `private[mbannour]`.
3. **Only for schema snapshots:** a runtime value (for example a `given` model descriptor per
   registered type) serialisable to a snapshot. This is the first point where metadata becomes
   public API and falls under MiMa, so it should not be published before a schema feature uses it.

### Limitations a metadata design must state

* **Custom codecs are opaque.** A field whose type is handled by a user codec has an unknown
  shape; metadata can only mark it as such.
* **Runtime policies change the shape.** `NoneHandling`, `discriminatorField`,
  `DiscriminatorStrategy.Custom` and enum providers (string vs ordinal) are runtime values, so a
  snapshot must be taken against a configuration, not against a type alone. Enum representation in
  particular is unknowable at compile time today.
* **Recursion** needs references by type name in any snapshot format.
* **Generic models** are rejected by derivation today, so metadata need not support them.
* **Compiler reflection** (`quotes.reflect`) is only available inside macros; anything needed at
  runtime must be emitted as code, which adds to generated code size (A-08 shows the current
  tables are already partly unused).

---

## Schema — snapshots, compatibility, `$jsonSchema`

**Reuse:** shared metadata (step 3 above); the compatibility rules already frozen in
`compat/ModelEvolutionCompatibilitySpec` (37 cases), which are exactly the rules a snapshot
comparator must implement.

**Shape:** `snapshot(model, config) → canonical JSON`; `compare(old, new) → list of
(change, classification: compatible | breaking | data-loss)`; `$jsonSchema` generated from the same
snapshot (note: under `NoneHandling.Encode` an optional field is `bsonType: [T, "null"]`, under
`Ignore` it is simply not required).

**Risks:** custom-codec fields and enum providers limit precision; the comparator's rules must be
tested against the existing model-evolution cases so the two cannot disagree. **Complexity:** L–XL.

---

## Query — typed paths, filters, updates, projections, indexes

**Reuse:** `MongoPath.of` (path extraction, `.?`, `.each`); shared metadata for field types; the
DSL on branch `reposition-post-driver-5.7` (commit `ede6afd`, ~5.6k lines including tests) as prior
art to review, not to merge wholesale.

**Shape:** functions returning the driver's `org.bson.conversions.Bson`, so they mix freely with
`Filters.*`/`Updates.*` (the interop promise in `ROADMAP.md`). Values must be encoded with the
**same registry** as the collection, otherwise a typed filter on a UUID or enum field can produce a
different representation from the stored one (F-02 makes this concrete).

**Risks:** value encoding consistency (above); compile-time cost; API surface growth under MiMa.
**Complexity:** L for filters + updates; M each for sort/projection/index keys afterwards.

---

## Tooling — CLI, sbt, CI

**Recommendation:** start with a **test-library API**, not a plugin: e.g. an assertion that
compares a committed snapshot file with the current model and fails a normal test. That runs in
any CI without new infrastructure. An sbt task or CLI is justified only once several projects use
the snapshot format. Reports should be JSON plus a human summary, with stable finding codes.
**Complexity:** M for the test API, L for an sbt plugin (separate build, separate release
process).

---

## AI integration

See [AI_READINESS.md](AI_READINESS.md). The prerequisites are documentation accuracy and compile-checked
examples; an `llms.txt`, an Agent Skill and evaluation tasks are cheap once those hold, and
misleading if they do not.

---

## Recommended order and why it differs from the brief

The brief's order was: stabilise → AI/docs → contract extraction → verifier → metadata → schema →
typed ops → tooling → AI evals → multi-language. The evidence suggests three adjustments:

1. **Confirmed data-path defects come before contract extraction.** F-04 (map keys) and F-01/F-03
   (nested positions) would otherwise be frozen into a specification.
2. **The verifier precedes the specification**, because language-neutral fixtures need a runner,
   and `CodecTestKit` is already 80% of that runner.
3. **Persisted-name consolidation (A-01) moves up to P0.** It is small, fixes two confirmed defects
   (F-08, F-09), and is a hard prerequisite for typed queries and schema snapshots.

Multi-language interoperability stays last: it is only meaningful once language-neutral fixtures
exist and have at least one non-Scala consumer.
