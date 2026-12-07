# ADR-003 — `Option` as a collection element or map value

* **Identifier:** ADR-003 (decision D-03, finding F-03)
* **Status:** ACCEPTED — O-1, M-A and N-1, approved by the maintainer on 2026-12-07 (TASK-017) with a
  staged, reader-first rollout: the **reader** is implemented for 1.1.0; the **writer** follows in
  1.2.0 or a separately approved later release. See [§ Implementation (TASK-017)](#implementation-task-017).
* **Date:** 2026-12-06 (TASK-005)
* **Policy principles applied:** 3, 5, 6, 9 of [BSON_COMPATIBILITY_POLICY.md](../BSON_COMPATIBILITY_POLICY.md)

## Context

`List[Option[T]]`, `Vector[Option[T]]`, `Set[Option[T]]` and `Map[String, Option[T]]` compile. The
question is what they store and what they decode to.

## Confirmed current behavior

Probe lines `D03` / `D03b` ([evidence](evidence/task-005/probe-output.txt)); registry = bson
providers; the same holds under the driver default (`FindingRegressionSpec` F-03).

| Case | Result |
|---|---|
| encode `List(Some(1))`, `List[Option[Leaf]]`, `Map("a" -> Some(1))` | fails: `No codec found for sealed trait: scala.Option` (no registry has a codec for `Option`) |
| encode `List(None)` under `ignoreNone` | fails, same message |
| decode `{"v": [1, null]}` into `List[Option[Int]]` | **succeeds**, and yields `List(1: Integer, null)`: raw elements in a list typed `List[Option[Int]]` |
| decode `{"v": {"a": 1, "b": null}}` into `Map[String, Option[Int]]` | **succeeds**, and yields `Map(a -> 1: Integer, b -> null)` |
| first typed access (`.head.isDefined`) | `ClassCastException: Integer cannot be cast to scala.Option` |
| decode `{"v": {}}` into `Map[String, Option[Int]]` | `Map()` |
| `Option[Option[Int]]`: encode `None` | `{"v": null}` |
| `Option[Option[Int]]`: encode `Some(Some(1))` or `Some(None)` | fails (`No codec found for sealed trait: scala.Option`) |
| `Option[Option[Int]]`: decode `{"v": null}` / `{"v": 1}` | `None` / fails inside decode: `ClassCastException: Integer cannot be cast to scala.Option` |
| `Option[String]` = `Some(null)`: encode | fails: `IllegalArgumentException: value can not be null` |

Mechanism: the element type list from `CaseClassFieldMapper.flattenTypeArgs` filters `Option` out,
so `readArray`/`readDocument` read the inner type and never wrap it. Element encoding reaches the
generic registry branch of `writeOptionField` with `Option` as the class.

## Historical persisted representation

None. No released version could encode these shapes, so no document was written through this
library. Documents written by other tools (`[1, null]`) currently decode ill-typed.

## Existing documented contract

* README: `Option[T]` field → "`T`, or null/absent"; `NoneHandling` is described per **field**
  ("the field is omitted"). Collection elements and map values are not mentioned.
* No statement about `Option[Option[T]]` or `Some(null)`.

## Existing tested behavior

* `FindingRegressionSpec` "F-03 [DECISION_REQUIRED]": 6 pending tests. The 4 encode and round-trip
  tests fail with `noOptionCodec`; the 2 decode tests assert candidate "null ↔ None" and currently
  observe `List(1, null)` and `Map("a" -> 1, "b" -> null)`.
* `OptionCompatibilitySpec`: field-level `Option` (frozen).

## Official driver behavior

The Scala driver has no `Option` codec. BSON `null` is a distinct element type (`0x0A`). Nothing in
the BSON or driver specifications defines optional elements; this is an application-level contract.

## Options considered

Ordered collections (`List`, `Vector`, `Seq`, `IndexedSeq` once supported):

* **O-1.** `Some(v)` → representation of `v`; `None` → BSON `null`; `null` → `None`; non-null →
  `Some(decoded)`; length and order preserved.
* **O-2.** Reject at compile time.

There is no third candidate: omitting an element would shift positions.

`Set[Option[T]]`: O-1 applies. Multiplicity follows `Set` semantics (`[null, null]` → `Set(None)`);
no element order is promised.

Maps:

* **M-A.** `None` → `null`, key preserved; `null` → `None`.
* **M-B.** `None` → key omitted. Decoding cannot then produce `None`, so `Map("k" -> None)` does
  not round-trip; it becomes `Map()`.
* **M-C.** Follow `NoneHandling` (`Encode` → M-A, `Ignore` → M-B).

Nested `Option[Option[T]]`, at any position:

* **N-1.** Reject. `null` cannot distinguish `None` from `Some(None)`, and no wrapper representation
  exists.
* **N-2.** Invent a wrapper document. This is a new representation with no precedent. Rejected.

## Recommended option

* **O-1** for ordered collections and sets.
* **M-A** for maps, independent of `NoneHandling`. This agrees with the brief's preliminary
  preference.
* **N-1** for `Option[Option[T]]`: a precise runtime error in 1.x, and a compile error in the next
  major release.
* `Some(null)`: unchanged. It is an error at encode, and the message should say so.

## Rationale

* O-1 is the only representation that preserves length, order and the declared type, and it is the
  one every other tool reading the array would expect.
* M-A keeps `Map("k" -> None)` and `Map()` distinct and round-trips both. M-B would silently lose
  `None` entries.
* M-C is rejected: `NoneHandling` is documented as a *field* option. Applying it to map entries would
  import product-field semantics into map-key semantics (policy principle 6). It would also make a
  map's round trip depend on a registry setting.
* Defaults do not apply inside collections, so there is no interaction with ADR-005.
* `Option[Option[T]]`: the BSON cannot represent the distinction, so no lossless contract is
  promised (brief §6). A compile error is the right end state, but a model containing
  `Option[Option[T]]` compiles today and works whenever the value is `None`. Making it a compile
  error is source-breaking, so it is deferred to a major release (policy §4). In 1.x, encoding
  `Some(_)` and decoding a non-null value should fail with "Option[Option[T]] is not supported" in
  place of today's misleading messages.

## Information-loss limits (stated, not solved)

* A custom codec that encodes some `T` value as BSON `null` makes `Some(that value)` indistinguishable
  from `None` in an `Option[T]` element: it decodes as `None`. This is documented as a limitation and
  not detected.
* `Set[Option[T]]` collapses duplicate `None`s, as any `Set` does.

## Compatibility analysis

| Dimension | Effect |
|---|---|
| Source | none for O-1/M-A; N-1 as a runtime error has none (compile error deferred) |
| Binary | none |
| Write | only previously failing encodes change, and now succeed |
| Backward read | `[1, null]` now decodes to `List(Some(1), None)` instead of an ill-typed list. Code that read such a list without touching an element (for example calling `.size`) behaves the same |
| Forward read | **released versions decode the new documents ill-typed**: `List(1, null)` typed `List[Option[Int]]`, which throws on first typed access |
| Query | `null` elements match `{v: null}` filters, and also documents where `v` is missing, per MongoDB's null-matching rules. Reasoned, not measured; the integration test below must confirm it |
| Operational | in a rolling upgrade, deploy readers first: the decode fix must be live on every instance before any instance writes these shapes (policy §5, step 2 before step 3) |
| Semantic | corrected |

## Migration requirements

None for stored data. A release-note instruction about rolling upgrades, as in the Operational row.

## Risks

* Forward reads by old versions fail late (`ClassCastException` at use, not at decode). This is the
  main reason to ship the decode side before the encode side.
* Element-level decode must not slow down `List[T]` for non-Option `T`. Wrapping should be generated
  only when the element type is `Option` at compile time.

## Open questions

1. Should `Option[Option[T]]` be a compile error already in 1.x? It is source-breaking for code that
   compiles today. The recommendation is no.
2. `Iterable`/`Seq` decode to `List` today. O-1 does not change that; see ADR-004.

## Implementation scope (when approved)

* Decode: in `readArray` (`CaseClassCodecGenerator.scala:343-363`) and `readDocument` (`:372` ff.), wrap elements in
  `Option` when the element type is `Option`. This needs the `Option`-ness of each type argument,
  which `flattenTypeArgs` currently drops; extend the compile-time type info rather than infer it at
  runtime.
* Encode: an `Option` element case in `CaseClassBsonWriter.writeOptionField` writing `null` or the
  inner value via the existing per-type cases.
* Non-goals: `Option[Option[T]]` support; changing field-level `NoneHandling`; new collection kinds.

## Required regression tests

* Convert the 6 F-03 pending tests to golden assertions in both directions.
* `List/Vector/Set[Option[Int|String|Leaf|UUID]]`, `Map[String, Option[…]]`: `Some` only, `None`
  only, mixed, empty; golden BSON (`[1, null]`, `{"a": 1, "b": null}`).
* `Map("k" -> None)` ≠ `Map()` after a round trip, under both `encodeNone` and `ignoreNone`.
* Typed assertions (`.forall(_.isInstanceOf[Option[?]])`), not `toString` comparison.
* `Option[Option[Int]]`: `None` round-trips; `Some(_)` encode and non-null decode fail with the new
  message.
* Performance guard: `List[Int]` decode is not wrapped (generated code inspection or benchmark compile).
* Integration: `{v: null}` and `{v: {$elemMatch: {$eq: null}}}` behavior against a server.

## Acceptance criteria

* Every decoded element of a declared `Option` element type is a `Some` or `None`.
* No golden document of existing shapes changes.
* `NoneHandling` has no effect on elements or map values (tested both ways).

## Proposed release classification

Decode side: **minor** (it changes the result of reads that "succeeded" ill-typed). Encode side:
**minor** (new stored shape in previously failing positions), shipped in a **later** release than
the decode side, never in the same one (corrected in TASK-006; see
[policy §5](../BSON_COMPATIBILITY_POLICY.md#5-release-strategy-proposed)). Compile-time rejection
of `Option[Option[T]]`: **major**.

## Implementation (TASK-017)

Reader milestone (1.1.0). The writer milestone is pending.

**Accepted policy.** Collection elements: BSON `null` → `None`; any other supported value →
`Some(decoded)`; ordered collections keep order, length and multiplicity; `Set` keeps its own
semantics (duplicates collapse). Map values: a present key holding `null` → `key -> None` (the key
is kept); a present non-null value → `key -> Some(decoded)`; an absent key stays absent.
Independent of `NoneHandling`; product-field `Option` behavior and constructor defaults (D-05)
unchanged. Invalid values never become `None`. Rollout: readers in 1.1.0, writers in a later
release; every reader must be upgraded and recompiled before any instance writes these shapes.

**Root cause (confirmed).** `CaseClassFieldMapper.flattenTypeArgs` dropped every `Option` from the
decoder's type list, so `List[Option[Int]]` reached the decoder as `[List, Int]`: elements were read
as raw `Int`/`null`, and erasure let `List(1, null)` pass as a `List[Option[Int]]`.

**Change.**

* `flattenTypeArgs` now drops only the **leading** `Option` (the product-level field, handled by the
  factory as before) and keeps `Option` below a collection or map as a marker:
  `List[Option[Int]]` → `[List, Option, Int]`; `Option[List[Int]]` → `[List, Int]` and
  `Option[Option[Int]]` → `[Int]` exactly as before. The writer does not use this list.
* `readValue`, when the declared class is `Option`, calls `readOptionalElement`: BSON `null` →
  `None` without reaching any codec; otherwise the inner type is decoded by the existing path and
  wrapped with `Option(...)`. This one entry point serves array elements (`readArray`), map values
  (`readDocument`) and every nesting depth, because both read their elements through `readValue`.
* `Option(...)`, not `Some(...)`: a custom codec that returns JVM `null` for a non-null value
  gives `None`, exactly as it already does for a product-level `Option` field
  (`CaseClassFactory`: `Some(null) => None`, `Option(value)`). This keeps one meaning for
  `Option[T]` across positions; the information-loss limit above applies.
* `Option[Option[T]]` as an element (N-1): `null` → `None`; a non-null value fails with
  `BsonInvalidOperationException("Option[Option[T]] is not supported as a collection element or map
  value …")`. A product-level `Option[Option[T]]` field is unchanged (its type list is `[T]`).
* Writer unchanged: encoding a `Some`/`None` element still fails with `No codec found for sealed
  trait: scala.Option`.

**Supported reader shapes (tested):** `List`, `Vector`, `Seq`, `IndexedSeq` and `Set` of
`Option[T]`, `Map[String, Option[T]]`, for `T` = `Int`, `String`, `Boolean`, `Float`, `Byte`,
`Short`, `Char`, case classes, sealed hierarchies and custom-codec types; nested
`Option[List[Option[T]]]`, `List[List[Option[T]]]`, `Map[String, List[Option[T]]]`,
`List[Map[String, Option[T]]]`, `Option[Map[String, Option[T]]]`. Other element types (UUID, enums)
follow the inner type's existing reader and its existing limits.

The change is in macro-generated code: it applies after a clean recompilation against 1.1.0.
Evidence: [task-017](evidence/task-017/).
