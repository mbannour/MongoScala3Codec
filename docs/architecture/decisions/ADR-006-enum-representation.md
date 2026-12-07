# ADR-006 — `@BsonEnum(nameField = …)`

* **Identifier:** ADR-006 (decision D-06, finding F-07)
* **Status:** PROPOSED — not approved; only the maintainer can approve.
* **Date:** 2026-12-06 (TASK-005)
* **Policy principles applied:** 1, 7, 12 of [BSON_COMPATIBILITY_POLICY.md](../BSON_COMPATIBILITY_POLICY.md)

## Context

`io.github.mbannour.bson.macros.BsonEnum` is a public annotation:
`case class BsonEnum(nameField: String = "") extends StaticAnnotation` (`BsonEnum.scala:23`). Its
scaladoc says `nameField` is "the name of the method/field to use for encoding/decoding … Default is
empty string, which means use the enum's toString (name)". Its example is
`case class Response(@BsonEnum(nameField = "code") status: Status)` with
`enum Status(val code: Int)`. Enums are encoded only through a registry codec (README: "Scala 3
`enum` → String or Int32, via `EnumValueCodecProvider`").

## Confirmed current behavior

Probe lines `D06` ([evidence](evidence/task-005/probe-output.txt)), with
`enum Level(val code: String) { Lo("L"), Hi("H") }` and `Ann(@BsonEnum(nameField = "code") level: Level)`:

| Registry | `Ann(Hi)` encodes | `{"level": "H"}` | `{"level": "Hi"}` |
|---|---|---|---|
| `EnumValueCodecProvider.forStringEnum[Level]` | `{"level": "Hi"}` (the annotation is ignored; same as an unannotated field) | **fails**: `No enum value found for: H` | `Ann(Hi)` |
| `forOrdinalEnum[Level]` | `{"level": 1}` | — | — |
| documented custom provider `EnumValueCodecProvider[Level, String](_.code, s => …)` | `{"level": "H"}` | `Ann(Hi)` | — |
| no enum provider | fails: `No codec found for sealed trait: …Level` | fails: `Can't find a codec for … Level` | — |

**The annotation has no effect in codec derivation, on either encode or decode, in any registry
configuration.**

* Encode: `CaseClassBsonWriter` never reads `BsonEnum`. No release contains a reference to it in the
  writer (`git grep BsonEnum <tag> -- …CaseClassBsonWriter.scala` is empty for every tag).
* Decode: `CaseClassFactory.scala:91-147` reads the annotation, but only acts on it when the field
  value it receives is a raw `String`/`Int`. In the codec path, `readValue` decodes an enum field
  through the registry's enum codec (`CaseClassCodecGenerator.scala:336-340`), so the factory
  receives an enum instance, never a raw value. The branch is reachable only by calling
  `CaseClassFactory.getInstance` directly with a raw map, which `CaseClassFactorySpec:156-170` does.
* `forStringEnum`/`forOrdinalEnum` call `EnumCodecGenerator.fromString/fromInt(value, "")` with a
  hard-coded empty custom field (`EnumValueCodecProvider.scala:37-63`).
* The custom-field lookup in `EnumCodecGenerator.fromStringImpl` uses runtime reflection
  (`getClass.getMethod(customField)`, `EnumCodecGenerator.scala:113` and `:185`). This conflicts with AGENTS
  rule 5 if it is ever put on the codec path.
* **A related hidden behavior on the codec path** (read from the code, not probed):
  `forOrdinalEnum` decodes with `fromInt(value, "")`. That branch tries the ordinal first and, if the
  number is not a valid ordinal, falls back to a case whose `code` method returns the number, found by
  reflection (`EnumCodecGenerator.scala:142-165`, comment "fallback to 'code' field for backward
  compatibility"). An ordinal enum with `val code: Int` therefore also decodes code values that are
  out of the ordinal range. A number that is both a valid ordinal and some case's code decodes as the
  ordinal. This is undocumented, and it is listed as observation O-7 in TECHNICAL_AUDIT. It is not
  changed by this decision, but any future enum work must test it before touching `fromInt`.

## Why existing integration tests did not expose it

`EnumIntegrationSpec` (integration, lines ~178-260) and `docs/ENUM_SUPPORT.md` register a
hand-written `EnumValueCodecProvider[E, V](toValue = _.value, fromValue = …)` alongside the
annotation. The provider implements the custom representation itself, so the tests pass whether or
not the annotation does anything. No test used the annotation with the library's own
`forStringEnum`/`forOrdinalEnum` until `FindingRegressionSpec` F-07 (TASK-002).

## Historical persisted representation

Since the annotation never affected encoding, every stored annotated field holds whatever the
registered enum codec wrote:
* the case name (`"Hi"`) with `forStringEnum`;
* the ordinal with `forOrdinalEnum`;
* the custom value with a custom provider.

The annotation is not part of any historical representation.

## Existing documented contract

* `BsonEnum` scaladoc: implies the annotation alone changes serialization. **False.**
* `docs/ENUM_SUPPORT.md:38`: "✅ @BsonEnum annotation: Explicitly specify which field to use for
  custom enums". `:272-300`: "You need to create a custom codec provider that uses the specified
  field". `:942-960` ("@BsonEnum annotation not working"): states that `forStringEnum` ignores it.
  The document contradicts itself.
* README: does not mention `@BsonEnum`.

## Existing tested behavior

* `FindingRegressionSpec` "F-07 [REFERENCE]": annotated field round-trips through `forStringEnum`
  as the case name. "F-07 [DECISION_REQUIRED]" (2 pending tests) asserts candidate "honoured",
  which is the candidate this record does **not** recommend.
* `CaseClassFactorySpec:156-170`: the factory branch with raw values, outside the codec path.
* `EnumIntegrationSpec`: custom providers (masking, as above).

## Intended behavior, from repository evidence

The scaladoc and `EnumCodecGenerator`'s `customField` support show the intent: the persisted value
is the value of the named `val` parameter of the enum case. That intent was never wired into the
codec path. The evidence does not establish anything beyond this, for example how unknown values or
non-`String`/`Int` fields would be handled.

## Options considered

* **A. Honour the annotation in place**: derivation encodes and decodes annotated fields by
  `nameField`.
* **B. Honour it only when no enum codec is registered.** This adds a second, configuration-dependent
  path.
* **C. Deprecate the annotation** (`@deprecated` on `BsonEnum`, pointing to
  `EnumValueCodecProvider[E, V](_.field, …)`) and correct the documentation. Behavior unchanged.
* **D. Correct the documentation only.**

## Recommended option

**D now, C in the next minor; A rejected for 1.x.** Removal is left to a major release, and only if
the maintainer wants it.

## Rationale

* **A changes successful writes.** Any application that annotated a field and registered
  `forStringEnum` has stored case names (`"Hi"`). Under A the same value would be written as `"H"`.
  Old instances in a rolling upgrade cannot read `"H"` (`No enum value found for: H`, probe). Equality
  filters on `"Hi"` stop matching new documents. This is a persisted-representation change, which
  is major (policy §4).
* **A overrides custom codecs.** Applications following `docs/ENUM_SUPPORT.md` register a custom
  provider. If derivation honoured the annotation, either the annotation would win, silently
  bypassing a successful custom codec (the brief warns against this), or the provider would win, and
  then the annotation is redundant. Either way two mechanisms express one representation.
* **The capability already exists**, explicitly and without reflection:
  `EnumValueCodecProvider[E, V](toValue, fromValue)` is public, tested and documented. An explicit
  registry-level policy is preferable to a field-level annotation. It applies to every position
  (direct, `Option`, collections, map values, nested), whereas an annotation on a constructor
  parameter cannot reach `List[Level]` elements.
* B adds a hidden mode that depends on registry contents. Rejected.
* Deprecation (C) is the honest signal. It is source-compatible except under `-Werror` (a new
  deprecation warning), hence minor rather than patch.

## Compatibility analysis (D, then C)

| Dimension | Effect |
|---|---|
| Source | D none; C a new deprecation warning (fatal only under `-Werror`) |
| Binary | none (the class stays; MiMa unaffected) |
| Write / read / forward / query | none: behavior unchanged |
| Operational | none |
| Semantic | none. The documentation is corrected so users stop relying on a no-op |

## Migration requirements

Users who want a custom representation register `EnumValueCodecProvider[E, V](_.code, …)`. Most
users of the annotation already do this, as the documentation requires. Users whose annotated
fields were stored as case names keep that representation unless they choose to migrate.

## Risks

* Deprecating may surprise users who believe the annotation works. That belief is exactly the
  problem, so the deprecation message should state that the annotation never affected codecs and
  name the replacement.
* The `CaseClassFactory` enum branch and `EnumCodecGenerator`'s reflective lookup remain as dead or
  test-only code paths. Removing them is internal, but it should wait until the deprecation has
  shipped.

## Open questions

1. Deprecate in 1.1, or only correct the documentation and leave the annotation inert indefinitely?
   The recommendation is to deprecate.
2. Should an annotated field produce a compile-time *informational* message? Not recommended: Scala
   3 macros cannot emit an info without it being a warning in some configurations.

## Implementation scope (when approved)

* D: `docs/ENUM_SUPPORT.md` (lines 38, 272-300, 815-830, 942-960), the `BsonEnum` scaladoc, and the
  README enum section (one sentence: use `EnumValueCodecProvider[E, V]` for custom values).
* C: `@deprecated("…has never affected derived codecs; register EnumValueCodecProvider[E, V]…",
  "1.1.0")` on `BsonEnum`.
* Non-goals: any codec behavior change; removing the factory branch.

## Required regression tests

* Rewrite the two F-07 pending tests to assert the recommended contract: the annotation is inert
  with `forStringEnum`/`forOrdinalEnum`, and a custom provider controls the representation.
* A test that compiles a documentation example of the replacement, using
  `EnumValueCodecProvider[E, V]` with a `val code` field, encoding `"H"` and decoding `"H"` in direct,
  `Option` and `List` positions.
* After C: a negative-compile or warning check that the deprecation message names the replacement.

## Acceptance criteria

* No documentation claims that the annotation alone changes the stored value.
* Each documented enum representation is backed by a test that uses no masking custom provider,
  unless the custom provider is the subject of that test.

## Proposed release classification

D: **patch**. C: **minor**. Removal: **major**, optional.
