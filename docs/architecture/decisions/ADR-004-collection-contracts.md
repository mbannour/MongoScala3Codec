# ADR-004 — Supported collection kinds

* **Identifier:** ADR-004 (decision D-04, finding F-11)
* **Status:** ACCEPTED — option A, approved by the maintainer on 2026-12-07 (TASK-016), **in part**:
  `IndexedSeq` decoding is implemented for 1.1.0. The unsupported-kind diagnostic is deferred to a
  separate item, and compile-time rejection stays scheduled for the next major release. See
  [§ Implementation (TASK-016)](#implementation-task-016).
* **Date:** 2026-12-06 (TASK-005)
* **Policy principles applied:** 1, 3, 9 of [BSON_COMPATIBILITY_POLICY.md](../BSON_COMPATIBILITY_POLICY.md)

## Context

Every field type that is a Scala `Iterable` is encoded as a BSON array, and every
`immutable.Map[String, V]` as an embedded document. Decoding, however, builds only three concrete
collections. Fields declared with any other collection type compile, encode, and then fail on
decode.

## Confirmed current behavior

Probe `T5Kinds` (lines tagged `D04` in [evidence](evidence/task-005/probe-output.txt)). For each
field type: register the model, encode `v = <kind>(1)`, decode `{"v": [3, 1, 2]}` (maps:
`{"v": {"b": 2, "a": 1}}`). Registry = bson providers. **Every kind below compiles**; none is
rejected at compile time.

| Declared field type | Encode | Decode | Runtime class after decode |
|---|---|---|---|
| `List[Int]` | `[1]` | ok | `::` |
| `Seq[Int]`, `collection.Seq[Int]` | `[1]` | ok | `::` (conforms) |
| `Iterable[Int]` | `[1]` | ok | `::` (conforms) |
| `Vector[Int]` | `[1]` | ok | `Vector1` |
| `Set[Int]` (immutable) | `[1]` | ok | `Set3` |
| `Map[String, Int]` (immutable) | `{"a": 1}` | ok | `Map2` |
| `IndexedSeq[Int]` | `[1]` | **fails**: `RuntimeException: Error casting field v. Expected: …IndexedSeq[scala.Int], Actual: …$colon$colon` | — |
| `immutable.ArraySeq`, `LazyList`, `Queue` | `[1]` | fails (same; actual `::`) | — |
| `ListSet`, `TreeSet`, `SortedSet`, `HashSet` | `[1]` | fails (same; actual `Set3`) | — |
| `mutable.ArrayBuffer`, `mutable.Set` | `[1]` | fails (same; actual `::`) | — |
| `TreeMap`, `ListMap`, `SortedMap` `[String, Int]` | `{"a": 1}` | fails (same; actual immutable `Map`) | — |
| `mutable.Map[String, Int]` | **fails**: treated as an `Iterable` of pairs → `No codec found for type: scala.Tuple2` | fails (`readString … INT32`) | — |
| `Array[Int]` | **fails**: `No codec found for type: [I` | fails (`Error casting field`) | — |
| `java.util.List[Int]` | **fails**: `No codec found for type: java.util.ImmutableCollections$List12` | fails (`Error casting field`) | — |
| `Array[Byte]` | Binary subtype 0 (driver codec; README "Supported by delegation") | ok | `byte[]` |

Mechanism: `readArray` (`CaseClassCodecGenerator.scala:343-363`) builds `elements.toSet` if the
declared class is assignable to `immutable.Set`, `toVector` if it is assignable to `Vector`, and
otherwise `toList`. `readDocument` (`:372` ff.) always builds an immutable `Map`. The factory then
casts to the declared type (`CaseClassFactory.scala:153-175`). That cast is where "Error casting
field" comes from, after the whole array has been read. Duplicate keys in a document: the later
entry wins (`mutable.Map +=`); this is reasoned from the code and not probed.

## Historical persisted representation

Arrays for every encodable `Iterable`, documents for immutable maps. These are identical across
kinds: a `TreeSet(1, 2)` and a `List(1, 2)` store the same array. **Unsupported kinds have stored
documents**: encoding works, so write-only uses (event logs, exports) of `ArraySeq`, `TreeSet`,
`ArrayBuffer` and so on exist in principle and work today.

## Existing documented contract

* README "Supported": `List[T]`, `Seq[T]`, `Vector[T]`, `Set[T]` → Array; `Map[String, V]` →
  embedded document. `Array[Byte]` by delegation. "`Array[T]` only works for `T = Byte`"
  ("Compiles, then fails"). `IndexedSeq`, `Iterable` and the other kinds are not mentioned.
* `CollectionCompatibilitySpec` scaladoc: "an `Iterable` becomes a BSON array" (encode only).

## Existing tested behavior

* `CollectionCompatibilitySpec`: `List`, `Vector`, `Map` frozen, including empty collections, which
  are stored as empty arrays or documents and never omitted.
* `SupportedTypeContractSpec`: `List`, `Seq`, `Vector`, `Set` round trip; `Array[String]` fails.
* `BsonPositionMatrixSpec`: `IndexedSeq` decode cells pending (`KNOWN_FAILURE F-11`).
* No test freezes `Set` element order. `CollectionCompatibilitySpec` freezes array order for `List`
  and `Vector`.

## Official driver behavior

The Scala driver's `IterableCodec` decodes BSON arrays into `List` and documents into `Map`, and is
used here only for nested positions. BSON arrays are ordered and allow duplicates; BSON documents
keep their field order. The BSON specification defines no set type.

## Contract questions answered

| Property | Proposed contract |
|---|---|
| Exact concrete class | **Not promised.** Promised: the decoded value conforms to the declared type |
| Order | preserved for `List`, `Seq`, `Vector`, `IndexedSeq`, `Iterable` (encode in iteration order; decode in array order) |
| Multiplicity | preserved for sequences; collapsed for `Set` (`[1, 1]` → `Set(1)`) |
| `Set` element order on encode | **not promised** (iteration order of the `Set`); golden tests must not freeze it |
| Map keys | every key preserved; key order on decode not promised (immutable `Map`); duplicate keys: last wins (to be tested before being promised) |
| Empty | stored as `[]` / `{}`, never omitted (already frozen) |

## Options considered

* **A. Minimal supported list**: `List`, `Seq`, `collection.Seq`, `Vector`, `IndexedSeq` (new:
  decode as `Vector`), `Set`, `Iterable`, immutable `Map[String, V]`, plus `Array[Byte]` by
  delegation. Every other kind gets a precise runtime diagnostic in 1.x and a compile error in the
  next major release.
* **B. Build any declared kind** through a compile-time `Factory`/`IterableFactory`. This expands
  the contract to every Scala collection. Sorted kinds need an `Ordering` and `ArraySeq` needs a
  `ClassTag`, so it would fail to compile for some element types that encode fine today, which is
  itself a source break. Each kind would need tests for good.
* **C. Compile-time rejection now** of every unsupported kind. This breaks source compatibility for
  models that compile and write successfully today (write-only uses).
* **D. Document only.**

## Recommended option

**A.** In 1.x: add `IndexedSeq`; replace "Error casting field" for collection kinds with a
diagnostic that names the model, field and declared kind and lists the supported kinds. Raise that
diagnostic **before** the array is read, as generated code can check the declared class at compile
time. Compile-time rejection (C) is scheduled for the next major release.

## Rationale

* `IndexedSeq` is the single unsupported kind that the existing position-matrix tests already
  require (F-11). It is a common interface and is satisfied by the existing `Vector` construction, so
  it costs one branch.
* A precise diagnostic gives users the "fail clearly" behavior the brief asks for without breaking
  write-only users. The architecture permits a compile-time check, but the compatibility promise
  does not permit one in 1.x (policy §4: a new compile-time rejection of a shape that works for some
  uses is major).
* B is rejected per the brief: "Do not attempt to support every Scala collection type."
* `mutable.Map` encoding as an array of pairs is wrong, but it never succeeds (it fails with
  `Tuple2`). It belongs on the unsupported list with the same diagnostic.

## Compatibility analysis (A)

| Dimension | Effect |
|---|---|
| Source / binary | none |
| Write | unchanged for every kind |
| Backward read | `IndexedSeq` fields start decoding; unsupported kinds fail as before, with a clearer message |
| Forward read | unchanged (no write change) |
| Query / index | none (stored arrays and documents unchanged) |
| Operational | none |
| Semantic | `IndexedSeq` decodes to a `Vector`, which conforms to the declared type |

Under the major-release step (C): source-breaking for the listed kinds; persisted data unaffected,
because the arrays stay readable by changing the field to a supported kind.

## Migration requirements

None in 1.x. For the major release: change unsupported field types to a supported kind, or convert
in the application (`.to(TreeSet)`). Stored data is unchanged.

## Risks

* The diagnostic check must not reject a declared type that works today (`Iterable`,
  `collection.Seq`). The supported list must be tested exhaustively, and the check must be
  `isAssignableFrom`-correct for the runtime class built.
* Moving the failure before reading the array changes *which* exception a caller sees. Today it is
  `RuntimeException("Error casting field …")`. Keep `RuntimeException` and change the message only,
  so existing catch clauses keep working.

## Open questions

1. Should `ArraySeq` or `SortedSet` join the supported list on demand? Each needs its own tests and,
   for sorted kinds, an `Ordering` policy.
2. Should `Array[T]` for non-`Byte` `T` stay "compiles, then fails" until the major release? The
   recommendation is yes (README already says so).
3. Duplicate document keys: promise "last wins", or reject? The behavior must be probed before any
   promise is made.

## Implementation scope (when approved)

* `readArray`: an `IndexedSeq` branch (→ `Vector`).
* A generated pre-check, or a factory-level message, for unsupported kinds. The supported list lives
  in one place, next to `flattenTypeArgs`, so the writer, reader and diagnostics agree (AGENTS rule 12).
* Non-goals: new kinds beyond `IndexedSeq`; changing encode; `Factory`-based construction.

## Required regression tests

* Convert the pending `IndexedSeq` matrix cells (Int, String) to assertions, plus `IndexedSeq` of a
  case class and inside `Option`.
* A table-driven spec over every row of the table above: compile acceptance (`typeCheckErrors`
  empty), encode BSON, decode result class conforms to the declared type, or the exact diagnostic.
* Set: `[1, 1]` → `Set(1)`; no assertion on `Set` encode order beyond one element.
* Map: duplicate-key behavior is pinned before it is documented.
* `CollectionCompatibilitySpec` unchanged.

## Acceptance criteria

* Every supported kind round-trips, and each decoded value conforms to its declared type.
* Every unsupported kind fails with a message naming the model, field and kind, and listing the
  supported kinds.
* No golden document changes.

## Proposed release classification

`IndexedSeq` and the diagnostic: **patch-eligible** (a decode that always failed now works, or fails
more clearly). Recommended to ship with the minor read-side release. Compile-time rejection:
**major**.

## Implementation (TASK-016)

**Decision taken (2026-12-07):** option A. Implemented now: `IndexedSeq` decoding. Deferred by the
maintainer: the unsupported-kind diagnostic (MSC-P0-08b), compile-time rejection (next major,
MSC-P3-09), and any further kind (`Array[T]`, `ArraySeq`, mutable, sorted, Java collections).

**Supported collection contract (1.x).** A field may be declared as any of these; it encodes as a
BSON array (maps: an embedded document) and decodes to a value that conforms to the declared type.
The concrete class is not promised.

| Declared type | Decoded as (current, not promised) |
|---|---|
| `List[T]` (`scala.List` = `immutable.List`) | `List` |
| `Seq[T]` (`scala.Seq` = `immutable.Seq`), `scala.collection.Seq[T]` | `List` |
| `Iterable[T]` (`scala.Iterable` = `collection.Iterable`) | `List` |
| `Vector[T]` | `Vector` |
| **`IndexedSeq[T]`** (`scala.IndexedSeq` = `immutable.IndexedSeq`), **`scala.collection.IndexedSeq[T]`** | **`Vector`** (new in 1.1.0) |
| `Set[T]` (`scala.Predef.Set` = `immutable.Set`) | immutable `Set` |
| `Map[String, V]` (`immutable.Map`) | immutable `Map` |
| `Array[Byte]` | by delegation to the driver codec (Binary) |

`readArray` recognises the two `IndexedSeq` interface classes by **exact** class match, so concrete
or mutable `IndexedSeq` kinds (`ArraySeq`, `ArrayBuffer`, `mutable.IndexedSeq`) are not swept in and
keep failing exactly as before. No encoding changes; the decode path changes only for those two
declared classes (`elements.toVector`, the construction already used for `Vector`).

**Unsupported, unchanged in 1.x:** `ArraySeq`, `LazyList`, `Queue`, `ListSet`, `TreeSet`,
`SortedSet`, `HashSet`, `mutable.*` (including `mutable.IndexedSeq`), `TreeMap`, `ListMap`,
`SortedMap`, `Array[T]` for `T` ≠ `Byte`, `java.util.List`. They compile; most encode and fail on
decode with "Error casting field …"; `mutable.Map`, `Array[Int]` and `java.util.List` fail on encode.
Element combinations unsupported elsewhere (for example `IndexedSeq[Option[T]]`, D-03) stay
unsupported.

**Found while implementing:** nested inside another container (`Option[IndexedSeq[T]]`,
`List[IndexedSeq[T]]`, `Map[String, IndexedSeq[T]]`), the old `List` was not cast at decode time
(element types are erased), so the decode *succeeded* with a value typed `IndexedSeq` that held a
`List` and threw `ClassCastException` on first use. The fix covers those positions too.

The change is in macro-generated code: it applies after a clean recompilation against 1.1.0.
Evidence: [task-016](evidence/task-016/).
