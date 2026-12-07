# BSON behavioral contract audit

> **Audited revision:** `43aeb95a288c4bec11fd7ef8ed17cfab6f13d0ac` (tag `v1.0.1`), 2026-12-06.
>
> Purpose: inventory the BSON semantics the project **already** has, and how firmly each one is
> held, as the input to a future implementation-independent specification. This document defines
> no new behavior. Where current behavior looks wrong it is flagged, not redefined.

## Classification

| Tag | Meaning |
|---|---|
| **DOC+TEST** | Stated in `README.md` or `docs/BSON_TYPE_MAPPING.md` **and** frozen by a repository test (usually a hand-written expected `BsonDocument`) |
| **TEST** | Frozen by a test, not stated in user documentation |
| **DOC** | Stated in documentation, not frozen by a test |
| **IMPLICIT** | Follows from the implementation; neither documented nor tested. Verified by reading code or by an audit probe |
| **UNDEFINED** | Behavior exists but is inconsistent, position-dependent or a confirmed defect; a specification must make a decision here |

Test path prefix `compat/` = `src/test/scala/io/github/mbannour/mongo/codecs/compatibility/`.

## Contract inventory

### Document shape

| # | Semantic | Current behavior | Class | Evidence |
|---|---|---|---|---|
| S-1 | Field order | Constructor parameter order; ignored fields skipped | TEST | `compat/UserCompatibilitySpec` and other `compat/*` specs (exact `BsonDocument` equality is order-insensitive, so order is frozen only where a spec checks `keySet` order, e.g. `compat/SealedTraitCompatibilitySpec` "discriminator as the first key") |
| S-2 | Discriminator position | First key, at root and inside nested sealed values | DOC+TEST | `compat/SealedTraitCompatibilitySpec`; README "Sealed traits" |
| S-3 | Null root value | Rejected on encode with `BsonInvalidOperationException` | TEST | `CaseClassCodecGenerator.scala:193-196`; `NegativeTestSpec` |
| S-4 | Unknown fields | Ignored at any position, including sub-documents | DOC+TEST | `compat/SchemaEvolutionCompatibilitySpec`; README "Unknown fields are ignored" |
| S-5 | Discriminator field on a non-sealed decode | Skipped by name (`CodecConfig.discriminatorField`) | IMPLICIT | `CaseClassCodecGenerator.scala:238` — a real field named `_type` in a plain case class is skipped too |

### Optionality, nulls, absence

| # | Semantic | Current behavior | Class | Evidence |
|---|---|---|---|---|
| O-1 | `Some(v)` encoding | The raw value, no wrapper | DOC+TEST | `compat/OptionCompatibilitySpec` |
| O-2 | `None` encoding | Explicit BSON `null` under `NoneHandling.Encode` (default); field omitted under `Ignore` | DOC+TEST | `compat/OptionCompatibilitySpec`, `CodecConfigSpec`, `GivenCodecConfigSpec`; README "Option and None" |
| O-3 | `Option` field absent or `null` | `None` | DOC+TEST | `compat/OptionCompatibilitySpec`, `compat/ModelEvolutionCompatibilitySpec` |
| O-4 | `Option` field absent with a non-`None` default | `None`; default ignored | IMPLICIT (probe) | `CaseClassFactory.scala:59-65`; finding F-12 |
| O-5 | Non-`Option` field explicitly `null` | `null` for references, `0`/`false` for primitives; default **not** applied | TEST | `compat/ModelEvolutionCompatibilitySpec` "explicit stored null" (2 cases) |
| O-6 | Non-`Option` field absent, default exists | Default | DOC+TEST | `compat/ConstructorDefaultCompatibilitySpec`, `ModelEvolutionCompatibilitySpec` |
| O-7 | Non-`Option` field absent, no default | Failure naming the field (`RuntimeException("Missing field: x")`) | DOC+TEST | `compat/SchemaEvolutionCompatibilitySpec` |
| O-8 | `null` reference value on encode | `String`: driver `IllegalArgumentException`; others: codec-dependent | IMPLICIT (probe) | F-13 |
| O-9 | `Option` inside a collection or map value | Encode fails (writer pending). Decode: up to 1.0.x raw elements, ill-typed; since 1.1.0 `null` → `None`, value → `Some`, null-valued keys kept | TEST (decode, 1.1.0); UNDEFINED (encode) | F-03, D-03; `regression/OptionElementDecodingSpec` |

### Numbers

| # | Semantic | Current behavior | Class | Evidence |
|---|---|---|---|---|
| N-1 | `Int`, `Short`, `Byte` → Int32; `Long` → Int64; `Double` → Double; `Float` → Double; `Char` → Int32 code point | as stated | DOC+TEST | `compat/ScalarTypeCompatibilitySpec`, `SupportedTypeContractSpec`, `docs/BSON_TYPE_MAPPING.md:30-66` |
| N-2 | Widening on read (`Long` field reads Int32) | Accepted | TEST | `compat/ModelEvolutionCompatibilitySpec` "Widening a field from Int to Long" |
| N-3 | Narrowing on read, `Int` field reads Int64 | Accepted if it fits, refused otherwise (driver `NumberCodecHelper`) | TEST | same spec, two "Narrowing" cases |
| N-4 | `Byte`/`Short`/`Char` field reads out-of-range Int32 | Up to 1.0.2: **silently truncated**. Since 1.1.0: rejected, `BsonInvalidOperationException` (driver message form) | TEST (1.1.0) | F-05, D-02; `regression/NumericNarrowingSpec` |
| N-5 | `Float` field reads a Double outside `Float` range | Rejected; in-range values lose precision silently | IMPLICIT | `CaseClassCodecGenerator.scala:277-286` |
| N-6 | `Int` field reads a Double | Delegated to the driver's `IntegerCodec` (accepted only if exact) | IMPLICIT | fallback `CaseClassCodecGenerator.scala:337-341` |
| N-7 | `Float` inside `Option`/collection/map | BSON double, the same binary widening as a direct `Float` (since TASK-004; before: encode failed), **unless** the registry has a codec for the primitive `float` class: then that codec writes the value, as in v1.0.1 (restored in TASK-006, including its exceptions). A `java.lang.Float`-only codec does not change these positions (precedence UNDEFINED, left as in v1.0.1); elements of *nested* collections are written by the driver's collection codecs and do go through the registry's `java.lang.Float` codec | TEST | F-01 (fixed); `regression/FloatContainerSpec`, `regression/BsonPositionMatrixSpec` |
| N-8 | `java.math.BigDecimal` | Decimal128 via the driver codec | DOC+TEST (encode); IMPLICIT (decode, probe) | `SupportedTypeContractSpec`; probe `java-bigdecimal` |
| N-9 | `scala.math.BigDecimal`, `BigInt` | Compile OK, encode fails | DOC+TEST | `SupportedTypeContractSpec`; `docs/BSON_TYPE_MAPPING.md:208-209` |

### Identifiers and binary

| # | Semantic | Current behavior | Class | Evidence |
|---|---|---|---|---|
| I-1 | `ObjectId` | BSON ObjectId via the driver | DOC+TEST | `SupportedTypeContractSpec`, `compat/BsonIdCompatibilitySpec` |
| I-2 | `@BsonId` | Field stored as `_id`; at most one per model; incompatible with `@BsonIgnore` | DOC+TEST | `compat/BsonIdCompatibilitySpec`, `BsonIdValidationSpec`, `BsonIdIgnoreConflictSpec` |
| I-3 | A field literally named `_id` | Stored as `_id` (no annotation needed) | TEST | `compat/BsonIdCompatibilitySpec`, `MongoPathSpec` |
| I-4 | `Array[Byte]` | Binary subtype 0 via the driver | DOC+TEST (encode); IMPLICIT (decode, probe) | `SupportedTypeContractSpec` |

<a id="uuid"></a>

### UUID

| # | Semantic | Current behavior | Class | Evidence |
|---|---|---|---|---|
| U-1 | Direct `UUID` field encode | BSON **string** (canonical 36-char form) | DOC+TEST | `CaseClassBsonWriter.scala:71-72`; `SupportedTypeContractSpec`; `docs/BSON_TYPE_MAPPING.md:37,49-52` |
| U-2 | `UUID` in `Option` / collection / map value encode | Registry `UUID` codec: fails with the default registry, Binary subtype 3 or 4 if the user configured a representation | UNDEFINED | F-02 |
| U-3 | `UUID` decode from string | Accepted in any position | IMPLICIT | `CaseClassCodecGenerator.scala:330-335` |
| U-4 | `UUID` decode from Binary | Delegated to the registry codec (depends on configured representation) | IMPLICIT | fallback |

A specification must choose one representation per position (or make it a declared policy), and
any change must ship with a migration note because U-1 is already frozen.

### Dates and times

| # | Semantic | Current behavior | Class | Evidence |
|---|---|---|---|---|
| D-1 | `java.util.Date`, `Instant`, `LocalDate`, `LocalDateTime` | BSON DateTime (UTC millis) via the driver's codecs, if the registry provides them (`MongoClient.DEFAULT_CODEC_REGISTRY` does) | DOC; IMPLICIT round trip (probe for `Instant`) | `docs/BSON_TYPE_MAPPING.md:166-170`; `docs/internal/SUPPORTED_TYPES_AUDIT.md` |
| D-2 | `ZonedDateTime`, `OffsetDateTime` | No default codec; user codec required (integration tests supply one that truncates to millis) | TEST (integration, user codec) | `integration/.../CustomCodecs.scala`, `models/ZonedDateTimeAsDateTimeCodec.scala` |
| D-3 | Sub-millisecond precision | Lost (BSON DateTime is millis) | IMPLICIT | driver behavior |

The library adds no date semantics of its own; all of D-* is the driver's contract.

### Collections and maps

| # | Semantic | Current behavior | Class | Evidence |
|---|---|---|---|---|
| C-1 | `List`/`Seq`/`Vector`/`Set` | BSON array in iteration order; empty → `[]` (never omitted) | DOC+TEST | `compat/CollectionCompatibilitySpec`, `SupportedTypeContractSpec` |
| C-2 | Decoded collection type | `Set`→`Set`, `Vector`→`Vector`, else `List` | IMPLICIT | `CaseClassCodecGenerator.scala:360-363` |
| C-3 | Other `Iterable` types | Encode OK, decode fails. Since 1.1.0 `IndexedSeq[T]` / `collection.IndexedSeq[T]` decode (as `Vector`); every other kind still fails | TEST (`IndexedSeq`, 1.1.0); UNSUPPORTED (others) | F-11, D-04; `regression/IndexedSeqDecodingSpec` |
| C-4 | `Map[String, V]` | Embedded document, keys as field names; empty → `{}` | DOC+TEST | `compat/CollectionCompatibilitySpec` |
| C-5 | Non-`String` keys | Compile error | DOC+TEST | `SupportedTypeContractSpec` |
| C-6 | Map keys containing `.` or starting with `$` | Written as-is (no escaping or validation) | IMPLICIT | `CaseClassBsonWriter.scala:85-86`; MongoDB server rules apply on insert |
| C-7 | Map key equal to an enclosing field name | Decoded as the map's value type, like any other key (since TASK-003; before: decoded with that field's type) | TEST | F-04 (fixed); `regression/MapValueDecodingSpec`, `regression/FindingRegressionSpec` |
| C-8 | Map entry order | Scala `Map` iteration order (insertion order only for ≤4 entries / `ListMap`) | IMPLICIT | — |

### Names

| # | Semantic | Current behavior | Class | Evidence |
|---|---|---|---|---|
| R-1 | Default persisted name | The Scala constructor parameter name, verbatim | DOC+TEST | all `compat/*` |
| R-2 | `@BsonProperty("x")` | Persisted as `x`; the Scala name is never written or read as fallback | DOC+TEST | `compat/BsonPropertyCompatibilitySpec` |
| R-3 | `@BsonProperty(key = "x")` named form | Compile-time macro crash | UNDEFINED | F-09 |
| R-4 | `@BsonIgnore` | Never written, never read; default always applied; default required | DOC+TEST | `compat/BsonIgnoreCompatibilitySpec`, `BsonIgnoreValidationSpec` |
| R-5 | Name policy consistency across codec / `MongoPath` / `MongoFieldMapper` | Codec and `MongoPath` agree; `MongoFieldMapper` diverges on `@BsonId` | UNDEFINED | F-08 |

### Polymorphism

| # | Semantic | Current behavior | Class | Evidence |
|---|---|---|---|---|
| P-1 | Discriminator field | `_type` by default, configurable via `CodecConfig.discriminatorField` | DOC+TEST | `compat/SealedTraitCompatibilitySpec` |
| P-2 | Discriminator value | `@BsonDiscriminator` value, else strategy (`SimpleName` default, `FullyQualifiedName`, `Custom` with simple-name fallback) | DOC+TEST | `compat/DiscriminatorValueCompatibilitySpec`, `DiscriminatorStrategySpec`, `DiscriminatorResolver.scala:24-30` |
| P-3 | Value matching | Exact, case-sensitive string comparison | DOC+TEST | `compat/DiscriminatorValueCompatibilitySpec` "matched exactly" |
| P-4 | Discriminator stability | Renaming a subtype class changes `SimpleName`; adding `@BsonDiscriminator` breaks old documents | DOC+TEST | `compat/DiscriminatorValueCompatibilitySpec` "old default value … not readable"; `BsonDiscriminator.scala` scaladoc |
| P-5 | Duplicate or empty values | Compile error (default/annotation); construction-time error (`Custom` strategy) | TEST | `DuplicateDiscriminatorSpec`, `EmptyDiscriminatorSpec`, `DiscriminatorResolver.scala:44-74` |
| P-6 | Missing discriminator | Decode failure naming the field | DOC+TEST | `compat/SealedTraitCompatibilitySpec` |
| P-7 | Unknown discriminator value | Decode failure listing known values | DOC+TEST | `compat/SealedTraitCompatibilitySpec` |
| P-8 | Non-string discriminator | Low-level reader error | IMPLICIT | A-10 |
| P-9 | Multi-level hierarchy | Flattened to the concrete type; intermediate traits unrecorded | TEST | `compat/SealedTraitCompatibilitySpec` |
| P-10 | Subtype encoded directly (e.g. `Updates.set`) | Carries the discriminator | DOC+TEST | `compat/SealedTraitCompatibilitySpec` "concrete subtype codec" |
| P-11 | Enums | String: case name, unknown name rejected. Ordinal: position — inserting a case silently reinterprets old data | DOC+TEST | `compat/SealedTraitCompatibilitySpec`, `compat/ModelEvolutionCompatibilitySpec`; README "Ordinal enums" |
| P-12 | `@BsonEnum` custom field | Not applied by the codec | UNDEFINED | F-07 |

### Registry and custom codecs

| # | Semantic | Current behavior | Class | Evidence |
|---|---|---|---|---|
| K-1 | User codec for a field type | Used verbatim, even for a derivable case class | DOC+TEST | `compat/CustomCodecCompatibilitySpec`; README "Custom codec interoperability" |
| K-2 | Lookup order | base registry → `withCodec` codecs → derived providers | IMPLICIT | `RegistryBuilder.scala:143-152`; A-07 |
| K-3 | Config binding | Captured when a type is registered | IMPLICIT | `RegistryBuilder.scala:290-293`; A-06 |
| K-4 | `given CodecConfig` | Honoured by `RegistryBuilder.from` / `newBuilder` | DOC+TEST | `GivenCodecConfigSpec`; README:206 (contradicted by `docs/README.md`, B-04) |

### Compatibility promises

| # | Semantic | Current behavior | Class | Evidence |
|---|---|---|---|---|
| X-1 | BSON wire compatibility across 1.x | Promised for the frozen representations | DOC+TEST | README "BSON wire compatibility"; all `compat/*` |
| X-2 | Binary compatibility across 1.x | MiMa vs 1.0.0, no filters | DOC+CI | `build.sbt:142-149`; CI `binary-compatibility` |
| X-3 | Forward compatibility (old code reads new documents) | Unknown fields ignored, so additive changes are forward-compatible; new subtypes/enum cases are not | TEST (indirect) | `SchemaEvolutionCompatibilitySpec`, `ModelEvolutionCompatibilitySpec` |
| X-4 | Backward compatibility (new code reads old documents) | Per change kind, frozen in 37 cases | TEST | `compat/ModelEvolutionCompatibilitySpec` |

## Decision status of UNDEFINED rows (TASK-005)

Each UNDEFINED row, and the IMPLICIT row O-4, now has a **proposed** decision record. Until a record
is approved, the classification above stays UNDEFINED or IMPLICIT. The canonical text is the ADR;
the index is [BSON_COMPATIBILITY_DECISIONS.md](BSON_COMPATIBILITY_DECISIONS.md).

| Row(s) | Decision | Record | Refinement of the row from TASK-005 probes |
|---|---|---|---|
| U-2 (and U-3, U-4) | D-01 | [ADR-001](decisions/ADR-001-uuid-representation.md) | U-4: Binary subtype 4 decodes under **every** registry, including the unspecified defaults; subtype 3 only under the matching legacy representation (never guessed). `Filters.eq(field, uuid)` does not match direct fields (O-4) |
| N-4 | D-02 | [ADR-002](decisions/ADR-002-numeric-overflow.md) | Only **Int32** input wraps; Int64, Double and Decimal128 input is range-checked by the driver codecs. N-1's "code point" is a UTF-16 code unit |
| O-9 | D-03 | [ADR-003](decisions/ADR-003-optional-collection-elements.md) | Decoding does not fail: it yields raw elements (`List(1, null)`) in an `Option`-typed collection |
| C-3 | D-04 | [ADR-004](decisions/ADR-004-collection-contracts.md) | 15 kinds encode and fail only on decode; `mutable.Map`, `Array[Int]` and `java.util.List` fail on encode (O-6) |
| O-4 | D-05 | [ADR-005](decisions/ADR-005-optional-constructor-defaults.md) | Recommendation: promote O-4 to DOC+TEST as is (freeze) |
| P-12 | D-06 | [ADR-006](decisions/ADR-006-enum-representation.md) | The annotation has never affected encoding in any release; `forOrdinalEnum` has an undocumented reflective `code` fallback (O-7) |
| (no row) `BsonCodec.derived` | D-07 | [ADR-007](decisions/ADR-007-bsoncodec-derived.md) | Same generator as `RegistryBuilder`, empty registry |

R-3 and R-5 (F-09, F-08) are defects with a single correct outcome and remain backlog items
(MSC-P0-05). They need no decision record.

## Observations for a future specification

1. **The project already has the raw material.** About 50 of the ~70 semantics above are
   DOC+TEST or TEST, frozen by hand-written expected documents in `compat/`. A specification can
   be extracted from these specs rather than written from scratch: each `compat/*` case is a
   `(Scala value or model, BSON document, direction, expected outcome)` tuple.
2. **The fixtures are Scala-bound.** Expected documents are built in Scala code; only
   `src/test/resources/golden/*.json` (4 files) are language-neutral. Implementation-independent
   fixtures need a data format (Extended JSON v2 canonical mode is the obvious candidate,
   because it preserves BSON types) and a model description that is not a Scala case class.
3. **UNDEFINED rows must be decided before they are specified.** Writing a specification that
   freezes F-01..F-12 as they are would make defects normative. Each needs a maintainer decision:
   fix (with migration analysis), freeze (document as intended), or reject at compile time.
4. **Driver-delegated semantics (D-*, I-1, I-4, N-6, N-8)** belong to MongoDB's codecs. A
   specification should reference them, not restate them, and should state which registry
   configuration it assumes (`MongoClient.DEFAULT_CODEC_REGISTRY` is what every test uses).
5. **Exact-document comparison is order-insensitive.** `CodecTestKit.assertBson` and most specs
   compare `BsonDocument` with `equals`, which ignores field order. Any fixture format meant for
   byte-level or order-sensitive verification needs an additional ordered comparison.
