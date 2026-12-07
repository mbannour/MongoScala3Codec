# ADR-001 — UUID representation by position

* **Identifier:** ADR-001 (decision D-01, finding F-02)
* **Status:** PROPOSED — not approved; only the maintainer can approve.
* **Date:** 2026-12-06 (TASK-005)
* **Policy principles applied:** 1, 2, 7, 8, 10 of [BSON_COMPATIBILITY_POLICY.md](../BSON_COMPATIBILITY_POLICY.md)

## Context

A `java.util.UUID` field can be stored as a BSON string or as BSON Binary (subtype 4, or subtype 3
with one of three legacy byte orders). Derivation writes the direct field itself, while `Option`,
collection and map positions ask the registry. The two paths disagree, and with the driver's default
registry the second one fails.

## Confirmed current behavior

Measured by probe on the working tree, JDK 21, driver 5.15.0
([output](evidence/task-005/probe-output.txt), lines tagged `D01`). `u = 123e4567-…-426614174000`.

**Encode.** Registries: *bson providers* = `ValueCodecProvider + BsonValueCodecProvider +
Jsr310CodecProvider + IterableCodecProvider`; *DEFAULT* = `MongoClient.DEFAULT_CODEC_REGISTRY`;
*STANDARD* / *JAVA_LEGACY* = a `UuidCodec(r)` placed before DEFAULT; *wrapped* =
`CodecRegistries.withUuidRepresentation(builtRegistry, STANDARD)`, which is what
`MongoClientSettings.uuidRepresentation(STANDARD)` does to an application registry.

| Position | bson providers / DEFAULT | STANDARD (codec, base or wrapped) | JAVA_LEGACY |
|---|---|---|---|
| direct `u: UUID` | string | **string** | **string** |
| `Option[UUID]` | fails: `IllegalArgumentException: No codec found for type: java.util.UUID` ← `CodecConfigurationException: The uuidRepresentation has not been specified…` | Binary 4 | Binary 3 (Java byte order) |
| `List` / `Vector` / `Set[UUID]` | fails (same) | Binary 4 | Binary 3 |
| `Map[String, UUID]` value | fails (same) | Binary 4 | Binary 3 |
| `Option[List[UUID]]`, `List[List[UUID]]` (driver-written) | fails: `No codec found for sealed trait: scala.collection.immutable.List` ← same cause | Binary 4 | Binary 3 |

The "No codec found" message is wrong in these rows: a codec was found and refused to encode. The
writer wraps every `CodecConfigurationException` raised during encoding, not just lookup failures
(`CaseClassBsonWriter.scala:200-220`); `List` is reported as a "sealed trait" because it is a
sealed abstract class.

**Decode.** In every position and under every registry, a canonical string decodes
(`CaseClassCodecGenerator.scala:328-334` for derivation-read positions; the driver's codecs for
nested ones). Binary 4 decodes under every registry, including the UNSPECIFIED defaults. The driver's
`UuidCodec` accepts subtype 4 even when unspecified. Binary 3 decodes only under a matching legacy
representation. Under UNSPECIFIED or STANDARD it fails (`Unexpected UUID representation:
UNSPECIFIED`, `Can not decode a subtype 3 (UUID legacy) BSON binary when the decoder is configured
to use the standard UUID representation`), so the library never guesses a legacy byte order. A
mixed array `[string, Binary 4]` decodes as a `List[UUID]`.

**Query.** `Filters.eq("u", uuid).toBsonDocument(_, registry)` produces `{"u": Binary 4}` under
STANDARD, Binary 3 under JAVA_LEGACY, and throws under the defaults. It never produces a string, so
a filter on a UUID value never matches a direct UUID field written by this library. Only
`Filters.eq("u", uuid.toString)` does.

## Historical persisted representation

* Direct field: string in every tag from `v.0.0.6` to `v1.0.1`. Checked tag by tag with
  `git show <tag>:…/CaseClassBsonWriter.scala`. Tags `v.0.0.1`–`v.0.0.5` have no UUID case, so
  their direct UUID fields went to the registry codec. Documents written by those 0.x versions may
  therefore hold Binary (4, or 3 in a legacy byte order) in direct fields. They still decode today:
  Binary 4 under any registry, Binary 3 under the matching representation. 0.x carried no
  compatibility promise, but this is one more reason never to drop Binary decoding. The CHANGELOG
  1.0.0 lists "UUID stored as String" as a documentation correction, not as a change.
* Container positions: no document can exist under the default registries, because encoding
  always failed. Under a configured representation, valid Binary 4 or Binary 3 documents can exist,
  in the configured byte order.

## Existing documented contract

* README "Supported" table: `java.util.UUID` → **String (not Binary)**; `Option[T]` → "`T`, or
  null/absent". Taken together, these say `Option[UUID]` is a string, which the code does not do.
* `docs/BSON_TYPE_MAPPING.md:50-52`: "UUID is a String … If you need the Binary form, supply your
  own `Codec[UUID]` — but be aware that changes the stored shape of existing documents." This is
  **wrong for direct fields**: a registry `Codec[UUID]` is ignored there (probe rows STANDARD /
  JAVA_LEGACY, direct). It is true only for container positions.

## Existing tested behavior

* `SupportedTypeContractSpec.scala:79-97`: direct field is a string under the driver registry. This
  is the only frozen assertion; no `compatibility/` spec or golden fixture freezes UUID.
* `FindingRegressionSpec` "F-02 [REFERENCE]": direct string under STANDARD. "F-02
  [DECISION_REQUIRED]": pending, asserts one BSON type in every position under STANDARD.
* `BsonPositionMatrixSpec`: UUID × {Option, List, Vector, Set, Map} default-registry cells, pending.
* `DefaultRegistryRegressionSpec` "F-02 [DECISION_REQUIRED]": pending, against a server.

## Official specification and driver behavior

* MongoDB *BSON Binary UUID* specification,
  <https://github.com/mongodb/specifications/blob/master/source/bson-binary-uuid/uuid.md> (fetched
  with `gh api` at commit `0a7a8b5`; the older path `source/uuid.md` returns 404):
  * Section "Implicit decoding and encoding": "A new driver for a language with a native UUID type
    MUST NOT implicitly encode from or decode to the native UUID type." Its table gives the default
    `unspecified` as "raise error" on encode. `standard` encodes Binary 4. The three legacy
    representations encode Binary 3 with their own byte order. Each representation decodes only its
    own subtype.
  * Section "Implementation Notes": changing the default representation "can reasonably be
    considered a backwards-breaking change", and is staged across a minor (documentation) and a
    major release.
  * The specification does not define a string representation of UUID.
* BSON specification, <https://bsonspec.org/spec.html>: subtype `0x03` "UUID (old). *Deprecated* in
  favor of subtype 4."; subtype `0x04` "UUID".
* Extended JSON specification,
  <https://github.com/mongodb/specifications/blob/master/source/extended-json/extended-json.md>:
  "Parsers MUST interpret the `$uuid` key as BSON Binary subtype 4." A string UUID has no special
  Extended JSON form.
* Comparison order, <https://www.mongodb.com/docs/manual/reference/bson-type-comparison-order/>:
  String and BinData are separate types. A string therefore never equals a BinData value in an
  equality match.
* The Java driver behaves as the probe shows: it refuses to encode under UNSPECIFIED and decodes
  subtype 4 even when UNSPECIFIED. The Java driver codec documentation pages fetched
  (`…/java/sync/current/data-formats/codecs/`) contain no UUID statement.

The library's direct string field is outside the specification: it is neither implicit binary nor
an error. It is still a deliberate, documented, six-releases-old contract.

## Defects and undefined behavior

* **Defect:** README says `Option[UUID]` and `List[UUID]` store a string; under the default
  registries they fail, and under a configured registry they store Binary.
* **Defect (documentation):** `BSON_TYPE_MAPPING.md:51` claims a custom codec changes direct fields.
* **Defect (diagnostic):** "No codec found" is reported when the codec exists but refuses.
* **Undefined:** which representation a container position *should* use; whether a direct field may
  ever follow the registry.
* **Hazard (documented nowhere):** `Filters.eq(field, uuid)` cannot match direct UUID fields.

## Options considered

| | Option | Successful writes changed? | Failing writes |
|---|---|---|---|
| A | Strings in every position, always (the brief's A, read literally) | **yes**: configured-registry container positions move from Binary to string | become strings |
| B | Binary subtype 4 as the new default everywhere | **yes**: every direct UUID field of every user | become Binary 4 |
| C | Keep configured Binary in containers; containers that currently fail write a string, as the direct field does | no | become strings |
| D | Opt-in policy (`CodecConfig`) for the direct field: `AsString` (default, historical) / `FollowRegistry` | no (default) | — |
| E | Change nothing; correct the documentation and the diagnostic; document query guidance | no | still fail, with a precise message |

**A** breaks principle 1 for every user who configured a representation and stored `Option[UUID]`
or `List[UUID]`. Their field changes BSON type on the next write. Equality filters with a UUID value
stop matching new documents, and a unique index admits the same UUID twice, once per type.
Rejected for 1.x.

**B** is what the specification recommends for *new* drivers, but here it changes every existing
direct field. For a library it is the staged major-release change the specification itself
describes. Rejected for 1.x; possible only as an explicit 2.0 decision.

**C** changes only writes that fail today, so no stored document exists in those positions. The
choice of string follows the README contract and the direct field. It must be decided at **encode
time** against the registry actually in use, not at `RegistryBuilder.build` time: the "wrapped"
probe row shows that `MongoClientSettings.uuidRepresentation(STANDARD)` reconfigures the registry
*after* it is built. A build-time choice would silently turn those users' Binary 4 into strings.
Rule: in a derivation-written position (`Option`, single-level `List`/`Vector`/`Set`, map value),
look up the registry's `Codec[UUID]`. If it is the driver's `org.bson.codecs.UuidCodec` and
`getUuidRepresentation == UNSPECIFIED`, write `uuid.toString`; otherwise delegate. Delegation keeps
configured representations and custom-codec precedence. Limitation: driver-written nested positions
(`Option[List[UUID]]`, `List[List[UUID]]`) are encoded by the driver's `IterableCodec` and keep
failing under UNSPECIFIED. Making them consistent needs either derivation to take over nested
collections or a UUID codec inserted into the registry, which has the build-time problem above.
They get the corrected diagnostic instead.

**D** is the only way to let a direct field follow a configured representation, which makes
`Filters.eq(uuid)` match. It is additive, but it is new API surface and creates a second
representation for one field type within one application's history. Worth doing only on user
demand. Not recommended now.

**E** is the zero-risk baseline and is part of every option.

## Recommended option

**E now, then C** — documentation and diagnostics first; then the encode-time fallback for currently
failing derivation-written positions. **D** is deferred, and **A** and **B** are rejected for 1.x.

## Rationale

* No document that a released version wrote successfully changes representation (principle 1).
  This is the brief's preliminary preference, and the evidence supports it.
* The preference, read literally as option A, would migrate configured users implicitly, so it is
  challenged in that form. Consistency by default is only safe where nothing was ever written.
* String is not chosen because it is cleaner. Binary 4 is cleaner and is what the specification
  favors. String is chosen because the README already promises it for these positions and the
  direct field already uses it, so the result matches the existing contract.
* An encode-time rule is required. A build-time rule would break the realistic configuration
  `RegistryBuilder.from(DEFAULT_CODEC_REGISTRY)` + `MongoClientSettings.uuidRepresentation(STANDARD)`.

## Compatibility analysis (recommended C)

| Dimension | Effect |
|---|---|
| Source | none |
| Binary | none (generated code only; no public signature) |
| Write | unchanged for every value that encoded before; positions that failed now write a string |
| Backward read | unchanged: strings and Binary 4 already decode everywhere, Binary 3 under its representation |
| Forward read | 1.0.x reads the new strings in `Option`/`List`/`Map` positions (`D01 dec … from string` rows) |
| Query | new strings behave like the existing direct fields: match `eq(field, uuid.toString)`, not `eq(field, uuid)`. Unchanged for configured users |
| Index | a field holding strings in some documents and Binary in others (only if a user switches registry configuration) has two index keys per UUID; a unique index does not detect the duplicate. Reasoned from the comparison-order documentation, not measured |
| Operational | a rolling upgrade is safe: old instances fail on these writes (as before) and read what new instances write |
| Semantic | unchanged |

## Migration requirements

None for C. Users who want direct fields as Binary, so that `eq(field, uuid)` matches, must write a
custom codec for the model today; option D would remove that need. Users holding Binary 3 data must
configure the matching legacy representation. The library will never infer a byte order.

## Risks

* `UuidCodec` detection depends on the driver class. A user codec that wraps `UuidCodec` is
  delegated to, which is correct: their codec, their rules.
* The direct-versus-container split remains for configured users (string direct, Binary in
  containers). It is documented, and the pending F-02 test that asserts one type under STANDARD
  must be rewritten. That candidate is not adopted.
* Nested driver-written positions stay inconsistent with single-level positions under the defaults.

## Open questions

1. Should option D (opt-in `FollowRegistry` for direct fields) be scheduled, or wait for demand?
2. Should the README recommend `uuid.toString` in filters explicitly? Recommended: yes.
3. Should a later major release adopt Binary 4 as the default (option B, staged as the specification describes)?

## Implementation scope (when approved)

* Step 1 (documentation, patch): README UUID row footnote (position and registry behavior, query
  guidance); fix `docs/BSON_TYPE_MAPPING.md:50-52`; distinguish lookup failure from encode refusal
  in `writeOptionField`. The diagnostic change is message text only, and the exception type stays
  `IllegalArgumentException`.
* Step 2 (minor): `CaseClassBsonWriter.writeOptionField` gains a `UUID` case implementing the rule
  above. Reuse the existing `registry` expression; no new dependency.
* Non-goals: changing direct fields, nested positions, decoding, or `Filters`.

## Required regression tests

* Golden: `Option[UUID]`, `List`, `Vector`, `Set`, `Map[String, UUID]` under `bson providers` and
  DEFAULT → string, which converts the pending matrix cells.
* Preservation: the same positions under STANDARD, JAVA_LEGACY and the *wrapped* registry keep
  Binary 4 or 3 byte for byte. These are new frozen tests, written **before** step 2.
* Custom `Codec[UUID]` in the registry still wins in container positions.
* Historical reads: string, Binary 4 and mixed arrays in every position; Binary 3 rejected under
  STANDARD and accepted under JAVA_LEGACY.
* Integration: `Filters.eq(field, uuid.toString)` finds a direct and an `Option` field.
* Diagnostic: nested `List[List[UUID]]` under DEFAULT names the refusal, not "No codec found".

## Acceptance criteria

* No golden document changes, apart from cells that previously failed.
* Every position × registry cell in the table above has a passing assertion.
* README and `BSON_TYPE_MAPPING.md` statements each cite a test.

## Proposed release classification

Step 1: patch. Step 2: minor, because it introduces a stored representation in previously failing
positions. Not a breaking change.
