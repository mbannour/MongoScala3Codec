# ADR-002 — Numeric narrowing and overflow on decode

* **Identifier:** ADR-002 (decision D-02, finding F-05)
* **Status:** ACCEPTED — option A, approved by the maintainer on 2026-12-07 (TASK-013), with the
  driver-style message (open question 1: no field context). Implemented for 1.1.0; see
  [§ Implementation (TASK-013)](#implementation-task-013).
* **Date:** 2026-12-06 (TASK-005)
* **Policy principles applied:** 3, 4, 12 of [BSON_COMPATIBILITY_POLICY.md](../BSON_COMPATIBILITY_POLICY.md)

## Context

BSON has no 8-bit, 16-bit or character element type (<https://bsonspec.org/spec.html>: the numeric
element types are `double`, `int32`, `int64`, `decimal128`). The library stores `Byte`, `Short` and
`Char` as Int32 (README "Supported" table; `ScalarTypeCompatibilitySpec`), so every read of those
types narrows an Int32. The question is what to do when the stored number does not fit.

## Confirmed current behavior

The full decode matrix is in the probe output, lines tagged `D02`
([evidence](evidence/task-005/probe-output.txt)). Summary, for a direct field (`List[T]` elements
behave the same, `D02 decList`):

| Stored | `Byte` | `Short` | `Char` | `Int` | `Long` | `Float` | `Double` |
|---|---|---|---|---|---|---|---|
| Int32 in range | value | value | `toChar` | value | value | value | value |
| **Int32 out of range** | **wraps** (128→-128, 300→44, -129→127, 70000→112) | **wraps** (65535→-1, 70000→4464) | **wraps** (-1→`￿`, 65536→`\u0000`, 70000→`ᅰ`) | n/a | n/a | n/a | n/a |
| Int64 in range | value | value | rejected¹ | value | value | value | value |
| Int64 out of range | rejected (`300 can not be converted into a Byte.`) | rejected² | rejected¹ | rejected (`… without losing precision`) | — | value (rounded) | value |
| Double integral in range | value | value | rejected¹ | value | value | value | value |
| Double fractional / NaN / ±Inf / huge | rejected (`… without losing precision`) | rejected | rejected¹ | rejected | rejected (2^60 accepted exactly) | NaN/Inf kept; 1e39 rejected (`exceeds Float range`) | value |
| Decimal128 integral / fractional | value / rejected | value / rejected | rejected¹ | value / rejected | value / rejected | value | value |
| String `"5"` | rejected (`Invalid numeric type, found: STRING`) | rejected | **accepted if length 1** (`"5"`→`'5'`, `"xy"`→rejected) | rejected | rejected | rejected | rejected |
| Boolean | rejected | rejected | rejected | rejected | rejected | rejected | rejected |
| `null` | `0` | `0` | `\u0000` | `0` | `0` | `0.0` | `0.0` |

¹ `Invalid string type, found: INT64` and similar: the fallback for `Char` is the driver's
`CharacterCodec`, which reads only strings. ² Short from Int64 300 → `300`; out of Short range →
rejected by the driver.

Mechanism: the Int32 fast paths in `CaseClassCodecGenerator.readValue`
(`CaseClassCodecGenerator.scala:319-324`) call `readInt32().toByte` / `.toShort` / `.toChar`
(`:273-275`), with no range check. Every other BSON type falls through to the registry's boxed
codec (`:336-340`), and the driver's `ByteCodec`, `ShortCodec` and `IntegerCodec` check range and
precision. So **only the Int32 path narrows silently**. That is the path every document written by
this library takes.

`Char` representation: direct field, `Option[Char]` and `List[Char]` write Int32 of the UTF-16 code
unit (`{"v": 120}`). `List[List[Char]]`, which the driver writes, stores the **string** `"x"`
(`D02 char` rows). This is a position inconsistency of the kind policy principle 2 names. It
round-trips because decoding accepts both forms. The README calls the value a "code point"; it is a
UTF-16 code unit (identical for the Basic Multilingual Plane, and a `Char` cannot hold anything
else).

`null` → `0` is the existing documented "sharp edge" (README "One sharp edge worth knowing") and is
not part of this decision.

## Historical persisted representation

This library has only ever written in-range values (a `Byte` cannot hold 300). Out-of-range Int32
values in a `Byte`/`Short`/`Char` field therefore come from another writer, from manual edits, or
from a model change that narrowed a field (`Int` → `Byte`).

## Existing documented contract

* README "Schema evolution": "Narrow `Long` → `Int` — **conditionally compatible** — values that fit
  read; values that do not fail rather than truncate." This is the same principle, already
  documented for the adjacent case.
* README "Supported": `Int, Short, Byte` → Int32; `Char` → "Int32 of the code point".
* Nothing documents wrapping.

## Existing tested behavior

* `ModelEvolutionCompatibilitySpec.scala:327-342`: Long→Int narrowing refuses values that do not
  fit ("without losing precision"). This is frozen.
* `FindingRegressionSpec` "F-05 [REFERENCE]": Byte, Short and Char boundaries decode exactly.
  "F-05 [DECISION_REQUIRED]" (14 tests, pending) asserts rejection, including inside `List[Byte]`.
* `ScalarTypeCompatibilitySpec`: in-range representation of all scalars.

## Official driver behavior

The Java driver's own codecs for `Byte`, `Short` and `Integer` reject out-of-range and lossy input
with `BsonInvalidOperationException` (observed messages above). The library's `readFloat` follows
the same convention (`CaseClassCodecGenerator.scala:277-286`).

## Options considered

* **A. Strict rejection** of out-of-range Int32 for `Byte` (−128…127), `Short` (−32768…32767) and
  `Char` (0…65535), using `BsonInvalidOperationException`, which the driver uses for the same
  failure on the other BSON types.
* **B. Keep wrapping** and document it.
* **C. Configurable**: strict by default, with a legacy wrapping mode.
* **D. Saturate** (clamp to min/max). This is still silent corruption, so it is rejected for the
  same reason as B.

## Recommended option

**A. Strict rejection, with no legacy mode.**

## Rationale

* The behavior is internally inconsistent today: the same out-of-range number is rejected if stored
  as Int64, Double or Decimal128, and silently wrapped if stored as Int32. A rejects in all four
  cases.
* The README already states the rule for `Long` → `Int` ("fail rather than truncate"). A extends it
  to the three remaining narrow types.
* A legacy mode (C) would make permanent a behavior nobody can depend on meaningfully: a wrapped
  `Byte` has no recoverable meaning. It also adds a `CodecConfig` field that every later position
  rule would have to consider. The one realistic dependant is an application that narrowed a field
  over out-of-range data and never noticed. A loud failure is the correct outcome for it, and its
  remedy, widening the field back, needs no library option. **The brief's preliminary
  recommendation is supported by the evidence.**
* `Char` keeps its existing accepted inputs: Int32 in 0…65535, and a one-character string (needed:
  `List[List[Char]]` stores strings). Only out-of-range Int32 changes. Widening `Char` to accept
  Int64 or Double is not proposed: no position writes them, and adding coercions is not a fix.

## Compatibility analysis

| Dimension | Effect |
|---|---|
| Source / binary | none |
| Write | unchanged |
| Backward read | in-range documents unchanged; **out-of-range Int32 documents that decoded to a wrong value now fail** |
| Forward read | unchanged (writes unchanged) |
| Query | none: the stored data is the same; MongoDB compares numbers numerically, so a filter that matched 300 still matches 300 |
| Operational | during a rolling upgrade, old instances return the wrapped value and new instances fail on the same document; both behave as before or better |
| Semantic | corrected: no decoded value differs from the stored number |

## Migration requirements

None for data written by this library. Release note: a document holding an out-of-range number in a
`Byte`/`Short`/`Char` field now fails to decode, as `Int` and `Float` already do. Remedy: widen the
field type, or repair the data (a `$type`/range query finds the affected documents).

## Risks

* An application that tolerated wrapped values now fails on those documents. This is visible and
  intended, but it is a change in successful decoding, hence a minor release (see below).
* Error context: today no decode error names the field. The new failure should include the field
  name in its message where the generated reader has it. The value-level reader does not receive
  the field name, so for collection elements the message names only the value and target type, as
  the driver's message does.

## Open questions

1. Should the message name the model and field? Recommended: yes, as message text only, without
   changing the exception type. Feasible for direct fields. For elements, the caller would have to
   pass the field name down. That is a small signature change in private generated code and does
   not affect MiMa.
2. Should `Char` reject the surrogate range (U+D800–U+DFFF)? Not recommended: a Scala `Char` can
   legitimately hold a surrogate half.

## Implementation scope (as proposed in TASK-005)

* `CaseClassCodecGenerator.scala:273-275`: range-check before narrowing; throw
  `BsonInvalidOperationException` with a message in the driver's style
  (`"300 can not be converted into a Byte."`) plus field context where available.
* Non-goals: `null` → `0` (separate, documented behavior); new coercions; the `Char` nested-string
  inconsistency (recorded as an observation in TECHNICAL_AUDIT).

## Required regression tests

* Convert the 14 pending F-05 tests into plain assertions (the exception type, and a message that
  names the value and target type).
* Boundaries accepted: `Byte.MinValue`/`MaxValue`, `Short.MinValue`/`MaxValue`, `Char` 0 and 65535,
  as direct field, `Option`, `List`, `Vector`, `Set`, map value, and nested `List[List[Byte]]`
  (driver path, already strict; assert it stays so).
* Just outside the boundaries: rejected in the same positions.
* Unchanged: Int64/Double/Decimal128 behavior rows above, and `Char` from a one-character string.
* `ScalarTypeCompatibilitySpec` and golden fixtures stay green.

## Acceptance criteria

* No out-of-range Int32 decodes to a different number in any position.
* Every in-range value, including the boundaries, decodes exactly as today.
* Encoding is byte-for-byte unchanged (golden specs).

## Proposed release classification

**Minor**, with a "Behavior change" CHANGELOG entry. SemVer would allow a patch for a bug fix, but
this changes the outcome of reads that previously succeeded, so policy §4 places it in a minor.

## Implementation (TASK-013)

**Decision taken (2026-12-07):** option A. Open question 1 resolved as *driver-style message only*
(no model or field name); open question 2 as proposed (surrogates stay valid `Char` values).

* `CaseClassCodecGenerator.readByte` / `readShort` / `readChar` read the Int32, reject a value
  outside −128…127, −32768…32767 or 0…65535 with
  `BsonInvalidOperationException("<value> can not be converted into a Byte|Short|Char.")`, and
  narrow only an in-range value. The Byte and Short texts are exactly the driver's
  (`NumberCodecHelper.decodeByte` / `decodeShort`), so an out-of-range number now fails with the
  same message whether stored as Int32 or Int64. The Int32 fast path is kept rather than routed to
  the driver's `ByteCodec`/`ShortCodec`: routing would also make a user codec registered for
  `java.lang.Byte`/`Short` apply to Int32 reads (an unrequested change), and the driver's
  `CharacterCodec` cannot read Int32 at all.
* Unchanged: encoding; every in-range value and the boundaries; Int64/Double/Decimal128 input
  (driver codecs); `Char` from a one-character string; `null` → default.
* The change is in macro-generated code, so it applies after a clean recompilation against 1.1.0.
* Evidence: [task-013](evidence/task-013/). The same regression tests run on the v1.0.2 sources
  fail in all 131 rejection cases (silent wrapping in all nine positions for each type) and pass
  in every other case; on the corrected code all pass.
