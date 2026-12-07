# Technical audit

> **Audited revision:** `43aeb95a288c4bec11fd7ef8ed17cfab6f13d0ac` (tag `v1.0.1`), 2026-12-06.
> Companion documents: [CURRENT_ARCHITECTURE.md](CURRENT_ARCHITECTURE.md) (how it works),
> [BUILD_BASELINE.md](BUILD_BASELINE.md) (commands, results, probe evidence),
> [IMPLEMENTATION_BACKLOG.md](IMPLEMENTATION_BACKLOG.md) (what to do about it).

## How to read this

Every finding has a stable identifier, an evidence class and a severity.

| Evidence class | Meaning |
|---|---|
| **CONFIRMED (probe)** | Reproduced by running code against the audited sources; output recorded in [BUILD_BASELINE.md § Behavior probes](BUILD_BASELINE.md#behavior-probes) |
| **CONFIRMED (code)** | Unambiguous from reading the code; not executed |
| **CONFIRMED (build)** | Reproduced by running the project's own build commands |
| **POTENTIAL** | Plausible from the code; needs a reproducing test before anyone acts on it |

Severity: **High** = valid data or a supported-looking model fails at runtime, or stored data is
silently corrupted; **Medium** = a public API or documented feature misbehaves in a narrower
case; **Low** = diagnostics, maintainability, tooling.

No production code was changed by this audit. None of the findings below has a regression test
in the repository yet.

---

## Summary

| ID | Finding | Evidence | Severity |
|---|---|---|---|
| F-01 | `Float` inside `Option` / collections / map values fails on encode — **fixed (TASK-004; custom-codec regression repaired in TASK-006; uncommitted)** | probe | High |
| F-02 | `UUID` representation depends on position; `Option[UUID]`/`List[UUID]` fail on encode with the default registry | probe | High |
| F-03 | `List[Option[T]]` and `Map[String, Option[T]]` fail on encode — **partially resolved: reader milestone done for 1.1.0** (ADR-003, TASK-017); writer pending | probe | Medium |
| F-04 | Map entries are decoded with the type of a sibling field that shares the key name — **fixed (TASK-003, uncommitted)** | probe | High |
| F-05 | `Byte`/`Short`/`Char` silently truncate out-of-range Int32 on decode — **fixed for 1.1.0** (ADR-002, TASK-013) | probe | Medium |
| F-06 | A nested type with the same simple name as the root breaks decoding | probe | Medium |
| F-07 | `@BsonEnum(nameField)` has no effect on the codec path | probe | Medium |
| F-08 | `MongoFieldMapper` ignores `@BsonId` and caches by simple name across packages | probe | Medium |
| F-09 | `@BsonProperty(key = "…")` named-argument form crashes macro expansion | probe | Medium |
| F-10 | `BsonCodec.derived` cannot encode any registry-resolved field (e.g. `ObjectId`) | probe | Medium |
| F-11 | `IndexedSeq` (and other non-`List`/`Vector`/`Set` collections) encode but fail on decode — **`IndexedSeq` fixed for 1.1.0** (ADR-004, TASK-016); other kinds unsupported | probe | Medium |
| F-12 | `Option` fields ignore a non-`None` constructor default when absent | probe | Contract gap |
| F-13 | A `null` `String` field fails on encode without naming the field | probe | Low |
| A-01 | Persisted-name resolution is implemented three times | code | Architecture |
| A-02 | Writer and reader use two different, asymmetric type-dispatch tables | code | Architecture |
| A-03 | Decode materialises `Map[String, Any]`, boxing every primitive | code | Performance |
| A-04 | Sealed encode encodes twice through a temporary `BsonDocument` | code | Performance |
| A-05 | Unused temporary registries and per-`get` codec regeneration | code | Low |
| A-06 | Config is captured at `register` time | code | Contract gap |
| A-07 | Custom codec precedence is implicit: base registry wins over `withCodec` | code | Contract gap |
| A-08 | Nested field tables are generated but never read | code | Low |
| A-09 | Default-method fallback regex captures only the last digit | code | Low (latent) |
| A-10 | Non-string discriminator produces a low-level reader error | code | Low |
| A-11 | `CachedCodecRegistry` re-entrancy under `computeIfAbsent` | potential | Low |
| A-12 | Public surface larger than the documented surface | code | Compatibility |
| B-01 | `.scalafix.conf` is invalid for the configured sbt-scalafix | build | Low |
| B-02 | Malformed `-Wconf` in Test scope | build | Low |
| B-03 | `core.autocrlf=true` checkouts fail `scalafmtCheck`; no `.gitattributes` | build | Low |
| B-04 | Stale statements in docs, CI comments and CONTRIBUTING | code | Low |
| B-05 | Examples and README snippets are not compiled in CI | code | Low |

---

## Confirmed correctness findings

### F-01 — `Float` in `Option`, collections and map values fails on encode (High)

* **Where:** `CaseClassBsonWriter.writeOptionField`, `src/main/scala/io/github/mbannour/bson/macros/CaseClassBsonWriter.scala:170-216`.
  The table has `String, Int, Double, Boolean, Long, Byte, Short, Char` but no `Float`. `Float`
  falls into the registry branch with `ClassTag[Float].runtimeClass`, which is the primitive
  `float` class, for which no codec exists.
* **Probe:** `OptFloat(Some(1.5f))`, `ListFloat(List(1.5f))`, `MapFloat(Map("a" -> 1.5f))` all
  fail: `IllegalArgumentException: No codec found for type: float`.
* **Impact:** compiles, fails on the first write. A top-level `Float` works (`:59-60`), so the
  supported-type table in `README.md` reads as if `Float` is supported everywhere.
* **Not tested:** `SupportedTypeContractSpec` covers top-level primitives only.
* **Status: FIXED (TASK-004 / MSC-P0-03, uncommitted).** Root cause confirmed: the two tables
  diverge only here. The direct path writes `writeDouble(f.toDouble)` (`:59-60`). `writeOptionField`
  had no `Float` case, so `ClassTag[Float].runtimeClass`, the primitive `float` class, reached
  `registry.get`. The driver registers its `FloatCodec` for `java.lang.Float` only, so the lookup
  failed. Decoding was never affected: `readFloat` reads doubles in every position. Fix: a `Float`
  case in `writeOptionField` with the same `writeDouble(f.toDouble)` conversion (+4 lines).
  Nested collections (`Option[List[Float]]`, `List[Map[String, Float]]`, …) already worked: they
  are written by the driver's collection codecs, which ask the registry for `java.lang.Float`; they
  are unchanged. Evidence: the 10 matrix cells, 1 integration test, 10 new `FloatContainerSpec`
  tests and 1 new integration test fail against the unfixed writer and pass after the fix.
* **Regression in the TASK-004 fix, repaired in TASK-006 (uncommitted).** TASK-004 wrote the
  double unconditionally, so it also changed the behavior of applications that had registered a
  codec for the primitive `float` class. Measured on the published `mongoscala3codec_3:1.0.1` jar,
  on the `v1.0.1` tag sources (identical output) and on the tree immediately before TASK-004
  (v1.0.1 + F-04 only), with the TASK-004 and the repaired trees, over 9 registry setups × 13
  positions ([evidence/task-006](decisions/evidence/task-006/)):

  | Registry | Position | v1.0.1 | TASK-004 | Repaired |
  |---|---|---|---|---|
  | any | direct `Float` field | double | double | double |
  | no custom codec; or only a `java.lang.Float` codec | `Option`, `List`/`Vector`/`Set`, `Map` value | **fails** (`IAE: No codec found for type: float`) | double | double |
  | primitive-`float` codec (in the base or via `withCodec`) | same | **the codec's output** | double (**R1**: changed) | the codec's output |
  | primitive-`float` codec that throws | same | its exception (a `CodecConfigurationException` wrapped in `IAE`) | double (**R2**: rejection bypassed) | same as v1.0.1 |
  | `java.lang.Float` codec in the base | nested collections (`Option[List]`, `List[List]`, `Map[String, List]`) | the codec's output | same | same |
  | `java.lang.Float` codec via `withCodec` | nested collections | double (shadowed by the driver's `FloatCodec`) | same | same |
  | any | decoding | unchanged by TASK-004 and TASK-006 | | |

  R1 and R2 changed successful (or deliberately failing) v1.0.1 behavior, which a patch must not
  do. Repair (`CaseClassBsonWriter.writeOptionField`, `Float` case): ask the registry for the
  primitive `float` class through `CachedCodecRegistry.lookupOrNull` (`private[mbannour]`). A
  `CodecConfigurationException` *from the lookup* means "no codec" and is remembered per generated
  codec, so it is not repeated per element; then the double is written. If a codec is found, it
  encodes, and a `CodecConfigurationException` from *its encode* is wrapped exactly as in v1.0.1;
  any other exception propagates. The choice is made before anything is written; no exception
  message is inspected and nothing is retried. Compared with the pre-TASK-004 tree, the repaired
  tree differs in exactly the 18 cells that failed there (S0, S3, S4 × 6 single-level positions),
  and in no other cell. `FloatCustomCodecCompatibilitySpec` (19 tests): 15/19 on v1.0.1 (the 4
  failures are the F-01/F-04 fixes and the per-element lookup), 12/19 on TASK-004 (the 7
  "v1.0.1 behavior restored" tests), 19/19 repaired.

  Residual points as recorded after TASK-006: (a) a registry or provider that throws
  `CodecConfigurationException` from `get(float)` for a reason other than absence was treated as
  "no codec" and the double written, where v1.0.1 failed the encode; (b) the generated code called
  the new `private[mbannour]` `CachedCodecRegistry.lookupOrNull`, so code compiled against 1.0.2
  needed a 1.0.2+ runtime. **Both resolved in TASK-008 (R-A, R-B; see below).** (c) Whether a
  `java.lang.Float`-only codec should govern these positions remains **undefined**; it is left as
  in v1.0.1 (MSC-P0-03).

  **TASK-008 correction (2026-12-07, uncommitted).** `CodecRegistry.get(Class)` reports a missing
  codec and a failing provider with the same `CodecConfigurationException`, so its exception cannot
  establish absence. The `CodecProvider.get(Class, CodecRegistry)` contract can: it returns `null`
  when the registry cannot provide a codec, and `ProvidersCodecRegistry` (every registry
  `CodecRegistries` builds, 5.7.0–5.15.0 unchanged) implements it by asking the same providers, in
  the same order, that `get(Class)` asks. The writer now probes with
  `registry.get(classOf[Float], registry)` (public since driver 3.x): `null` → BSON double;
  otherwise `registry.get(classOf[Float])` and `encode`, inside v1.0.1's `try`/`catch`, so any
  exception from the lookup or the codec is handled exactly as in v1.0.1. `CachedCodecRegistry` is
  back to its v1.0.1 content (no negative cache, no new method); generated code references only
  driver methods. Collection and map fields probe once per field write, at the first element
  (a per-element probe of `MongoClient.DEFAULT_CODEC_REGISTRY` measured ≈340 ns;
  [evidence](decisions/evidence/task-008/float-probe-benchmark.txt)). Nothing is remembered
  between writes, as the driver does not remember absence. Remaining limitation: a custom
  `CodecRegistry` that violates the provider contract by returning `null` from
  `get(Class, CodecRegistry)` while `get(Class)` would succeed is now read as "no codec"; v1.0.1
  never consulted `get(Class)` of a user registry either (it is wrapped by
  `CodecRegistries.fromRegistries`, which uses the provider method), so its answer was the same.
  Tests: `FloatLookupFailureSpec`; consumer evidence:
  [consumer-matrix-output.txt](decisions/evidence/task-008/consumer-matrix-output.txt).

### F-02 — UUID representation depends on where the UUID appears (High)

* **Decision record (TASK-005):** [ADR-001](decisions/ADR-001-uuid-representation.md), PROPOSED, not approved.

* **Where:** direct fields are written as a BSON **string** (`CaseClassBsonWriter.scala:71-72`);
  `Option[UUID]`, collection elements and map values go through `writeOptionField`, which has no
  UUID case and asks the registry (`:208-216`). Decoding accepts a string anywhere
  (`CaseClassCodecGenerator.scala:330-335`) and otherwise asks the registry.
* **Probe:** with `MongoClient.DEFAULT_CODEC_REGISTRY` (UUID representation unspecified),
  `PlainUuid(u)` → `{"u": "0000…0001"}`; `OptUuid(Some(u))` and `ListUuid(List(u))` →
  `IllegalArgumentException: No codec found for type: java.util.UUID`.
* **Impact:** with the default registry, `Option[UUID]` is unusable. With a registry configured
  for `UuidRepresentation.STANDARD`, the same model would store a string for `id: UUID` and Binary
  subtype 4 for `parent: Option[UUID]` — two representations of one Scala type in one document.
  Queries written against one form will not match the other.
* **Constraint:** any fix changes persisted data for somebody. Requires a maintainer decision and
  a BSON compatibility analysis (see [BSON_CONTRACT_AUDIT.md § UUID](BSON_CONTRACT_AUDIT.md#uuid)).

### F-03 — `Option` as a collection element or map value fails on encode (Medium)

* **Status: partially resolved (TASK-017).** [ADR-003](decisions/ADR-003-optional-collection-elements.md) accepted
  on 2026-12-07. Reader milestone done for 1.1.0: `null` elements decode to `None`, values to
  `Some`, null-valued map keys stay present. **Writer milestone pending** (later release): encoding
  still fails as described below.

* **Where:** `writeOptionField` has no `Option` case; `Option` is a sealed type, so it reaches
  `registry.get(classOf[Option])` (`CaseClassBsonWriter.scala:189-205`).
* **Probe:** `ListOpt(List(Some(1), None))` and `MapOpt(Map("a" -> Some(1), "b" -> None))` fail:
  `IllegalArgumentException: No codec found for sealed trait: scala.Option`.
* **Note:** the decoder strips `Option` from the type list (`CaseClassFieldMapper.scala:87`) so
  decode semantics for this shape are also undefined.

### F-04 — Map entries borrow the type of a sibling field with the same name (High)

* **Where:** `readDocument`, `CaseClassCodecGenerator.scala:381`:
  `fieldTypeArgs.getOrElse(name, typeArgs)` — `fieldTypeArgs` is the **enclosing case class's**
  field table, and `name` is a **map key**.
* **Probe:** `case class MapKeyClash(count: String, m: Map[String, Int])`; decoding
  `{"count": "x", "m": {"count": 5, "other": 6}}` and round-tripping
  `MapKeyClash("x", Map("count" -> 5))` both fail with
  `BsonInvalidOperationException: readString can only be called when CurrentBSONType is STRING, not when CurrentBSONType is INT32`.
* **Impact:** a document the library itself wrote cannot be read back, depending on user data
  (map keys). If the sibling field had a compatible type, the value would be decoded as the wrong
  type without an error. Map keys are frequently user-controlled (tags, locales, ids).
* **Status: FIXED (TASK-003 / MSC-P0-02, uncommitted).** Root cause confirmed in the source: the
  lookup above was a leftover from an earlier design. Nested products never decode inline; they
  always go through their own codec (`classToCaseClassMap` check), so the enclosing table could
  only ever be consulted wrongly, by a map key, and at every depth (the root's table was passed
  down through `readValue`/`readArray`). Fix: the map branch reads every entry with the map's own
  `typeArgs`, and the table is no longer passed down. Evidence: 3 former `KNOWN_FAILURE` tests in
  `FindingRegressionSpec`, 1 integration test and 17 new tests in `MapValueDecodingSpec` fail
  against the unfixed decoder and pass after the fix. Encoding is unchanged; see
  [BSON_TEST_COVERAGE_MATRIX.md](BSON_TEST_COVERAGE_MATRIX.md) and
  [BUILD_BASELINE.md § TASK-003](BUILD_BASELINE.md#task-003-verification-f-04-fix).
  The compatible-type case was confirmed as well: a `java.lang.Long` inside a `Map[String, Int]`
  next to `count: Long`; `Double`, `Float`, `Short`, `Byte` and `Long` map values were affected
  the same way.

### F-05 — Narrow integer types silently truncate on decode (Medium)

* **Status: fixed for 1.1.0 (TASK-013).** [ADR-002](decisions/ADR-002-numeric-overflow.md) option A
  was approved on 2026-12-07: an out-of-range Int32 is rejected with `BsonInvalidOperationException`
  (`"300 can not be converted into a Byte."`, the driver's form) in every position; nothing wraps.
  Up to 1.0.2 the behavior below applies.

* **Where:** `CaseClassCodecGenerator.scala:273-275` — `readInt32().toByte`, `.toShort`, `.toChar`.
* **Probe:** `{"b": 300}` → `ByteField(44)`; `{"s": 70000}` → `ShortField(4464)`.
* **Inconsistency:** an `Int` field reading an out-of-range Int64 is refused (frozen by
  `ModelEvolutionCompatibilitySpec`, "refuse historical Int64 values that do not fit, rather than
  truncating them"), and `Float` is range-checked (`:277-286`). Narrow types are the exception.
* **Constraint:** making this strict turns silently-corrupted reads into failures; that is a
  behavior change requiring release-note treatment.

### F-06 — Same simple name for root and nested type breaks decoding (Medium)

* **Where:** field tables are keyed by `tpe.typeSymbol.name` (`CaseClassFieldMapper.scala:116`)
  and built root-first, nested-after into a `Map`, so a later nested entry with the same simple
  name replaces the root's; decode looks the root up by simple name
  (`CaseClassCodecGenerator.scala:229-230`).
* **Probe:** `case class Item(name: String, inner: Other.Item)` with `object Other { case class Item(a: Int) }`
  — round trip fails: `RuntimeException: Missing field: name`.

### F-07 — `@BsonEnum(nameField = …)` has no effect on the codec path (Medium)

* **Decision record (TASK-005):** [ADR-006](decisions/ADR-006-enum-representation.md), PROPOSED, not approved.

* **Where:** `CaseClassBsonWriter` never reads `@BsonEnum`; enum fields reach the registry
  (`:133-145`). On decode, `readValue` resolves the enum through the registry before
  `CaseClassFactory` sees a raw `String`/`Int` (`CaseClassCodecGenerator.scala:337-341`), so the
  annotation-aware branches at `CaseClassFactory.scala:90-146` are reached only when no enum codec
  is registered — in which case `readValue` fails first.
* **Probe:** `EnumAnnot(@BsonEnum(nameField = "code") level: Level)` with
  `forStringEnum[Level]`: encodes `{"level": "Hi"}` (the name, not `"H"`); decoding
  `{"level": "H"}` fails: `No enum value found for: H`.
* **Why tests pass:** `EnumIntegrationSpec` "@BsonEnum" cases register a **hand-written**
  `EnumValueCodecProvider[Priority, String](_.value, …)` that does the work
  (`integration/src/test/scala/.../models/EnumModels.scala:135-153`); the only direct test is
  `CaseClassFactorySpec` with a synthetic `Map`.
* **Docs:** `docs/ENUM_SUPPORT.md:272-275` says the annotation "explicitly specif[ies] which field
  to use for serialization" and `:815-830` recommends it "for clarity"; the same page also says a
  custom provider is needed. The annotation is effectively documentation-only.

### F-08 — `MongoFieldMapper` disagrees with the codec (Medium)

* **Where:** `MongoFieldMapper.scala:14-38`; overrides come from
  `AnnotationName.extractAnnotationMap` (`AnnotationName.scala:28-47`), which reads only
  `@BsonProperty`; the cache is a global `TrieMap` keyed by `Mirror.MirroredLabel` (simple name).
* **Probe:** `WithId(@BsonId id: String, @BsonProperty("n") name: String)` → codec writes
  `_id`, `MongoPath.of` returns `_id`, `MongoFieldMapper.asMap` returns `id -> id`.
  `A.Dup(x)` then `B.Dup(@BsonProperty("renamed") x)` → `asMap[B.Dup]` returns `x -> x`
  (A's cached entry); `MongoPath.of[B.Dup](_.x)` correctly returns `renamed`.
* **Exposure:** public and under MiMa, not mentioned in `README.md`; `docs/FAQ.md:46` lists it.

### F-09 — Named-argument `@BsonProperty` crashes macro expansion (Medium)

* **Where:** `AnnotationName.findAnnotationValue` matches only `Apply(_, List(Literal(StringConstant(v))))`
  and otherwise throws `MatchError` (`AnnotationName.scala:92-95`). `MongoPath.annotationName`
  and `extractAnnotationMap` have the same pattern but use `errorAndAbort`.
* **Probe:** `case class N(@BsonProperty(key = "n") name: String)` →
  `Exception occurred while executing macro expansion. scala.MatchError: Unexpected annotation expression: new …BsonProperty(key = "n")`.
* `@BsonDiscriminator(value = "x")` and `@BsonEnum(nameField = "x")` use their own matchers
  (`CaseClassMapper.scala:150-167` aborts with a message; `CaseClassFactory.scala:94-97` handles
  `NamedArg`). Not probed.

### F-10 — `BsonCodec.derived` uses an empty registry (Medium)

* **Decision record (TASK-005):** [ADR-007](decisions/ADR-007-bsoncodec-derived.md), PROPOSED, not approved.

* **Where:** `BsonCodec.scala:78-84` passes `CodecRegistries.fromCodecs()` as the base registry.
* **Probe:** `BsonCodec.derived[WithOid]` (`_id: ObjectId`) → `No codec found for type: org.bson.types.ObjectId`;
  nested case class → `No codec found for type: probe.Inner`.
* **Exposure:** public, not mentioned in README; `BsonCodecSpec` tests it only with a flat model.

### F-11 — Collection decode supports only `List`/`Seq`, `Vector`, `Set` (Medium)

* **Status: resolved for `IndexedSeq` only (TASK-016, for 1.1.0).** [ADR-004](decisions/ADR-004-collection-contracts.md)
  option A was approved on 2026-12-07: `IndexedSeq[T]` and `collection.IndexedSeq[T]` decode into a
  `Vector`. Every other kind below stays unsupported; the diagnostic for them is deferred.

* **Where:** `readArray` returns `Set`, `Vector`, or `List` (`CaseClassCodecGenerator.scala:360-363`);
  the writer accepts any `Iterable` (`CaseClassBsonWriter.scala:93-102`).
* **Probe:** `IdxSeq(Vector(1, 2))` (`xs: IndexedSeq[Int]`) encodes; decode fails:
  `Error casting field xs. Expected: scala.collection.immutable.IndexedSeq[scala.Int], Actual: …$colon$colon`.
  By the same code path `ArraySeq`, `ListSet`, `SortedSet`, mutable collections, `Iterable` are
  expected to fail or lose their type; only `IndexedSeq` was probed.

### F-12 — `Option` fields ignore a non-`None` default (contract gap)

* **Decision record (TASK-005):** [ADR-005](decisions/ADR-005-optional-constructor-defaults.md), PROPOSED, not approved.

* **Where:** the `Option` branch of `CaseClassFactory` (`CaseClassFactory.scala:59-65`) never
  consults `defaultValueOpt`.
* **Probe:** `case class OptDefault(o: Option[Int] = Some(5))`, decoding `{}` → `OptDefault(None)`.
* **Status:** behavior is consistent and may be intended ("absent means None"), but it is
  undocumented, untested for non-`None` defaults, and inconsistent with every other field kind.
  Changing it alters decoding of existing documents → maintainer decision.

### F-13 — `null` `String` field fails on encode without context (Low)

* **Probe:** `StrField(null)` → `IllegalArgumentException: value can not be null` from the
  driver writer; no model or field name. Other `null` reference fields take whichever path their
  registry codec takes.

---

## Architectural findings

### A-01 — Three implementations of the persisted-name rule

`AnnotationName.findAnnotationValue` (codec), `MongoPath.annotationName` (paths) and
`AnnotationName.extractAnnotationMap` (`MongoFieldMapper`). They already disagree (F-08, F-09).
Every future capability that needs persisted names — typed filters/updates, projections,
indexes, schema snapshots — would add a fourth copy unless this is consolidated first. See
[FUTURE_ARCHITECTURE.md § Shared metadata](FUTURE_ARCHITECTURE.md#shared-model-metadata).

### A-02 — Asymmetric write and read dispatch

The writer dispatches on the declared Scala type at compile time
(`CaseClassBsonWriter.scala:50-147`, plus the smaller nested table `:170-218`); the reader
dispatches on `(BsonType, erased Class)` at runtime (`CaseClassCodecGenerator.scala:300-341`).
Nothing forces the two tables to agree. F-01, F-02, F-03, F-05, F-11 are all instances of the
gap. A single per-type "representation" decision used by both sides would remove the class of
bug; the cheaper step is a test matrix that exercises every supported scalar in every position
(top level, `Option`, `List`, `Map` value).

### A-03 — Decode materialises `Map[String, Any]`

`decode` collects into a `mutable.Map[String, Any]`, copies it with `.toMap`
(`CaseClassCodecGenerator.scala:231-247`), then `CaseClassFactory` casts each entry. Every
primitive is boxed; the "specialized primitive readers to avoid boxing overhead" comment
(`:262-266`) does not hold. Explicit `null` becomes `0`/`false` through the cast. Changing this is
a performance project and must keep F-12/null semantics bit-for-bit unless separately approved.
No benchmark number exists to size the cost.

### A-04 — Sealed encode encodes twice

`SealedTraitCodecGenerator.scala:132-141` encodes into a temporary `BsonDocument` and replays it
through `BsonValueCodec`. Field order is preserved (discriminator first — frozen by
`SealedTraitCompatibilitySpec`), so a single-pass rewrite is possible without changing output.

### A-05 — Wasted work in registration

`register` builds a temporary registry passed to macros that mark it `@unused`
(`RegistryBuilder.scala:290-293`, `CodecProviderMacro.scala:114`). `CodecProvider.get` generates a
new codec per call (`CodecProviderMacro.scala:172-174`); the driver's provider registry caches per
class, so the practical cost is small.

### A-06 — Config captured at registration

`register` passes `b1.config` at that moment (`RegistryBuilder.scala:290-293`). A later
`.ignoreNone`/`.configure` affects only types registered after it. Not documented; easy to get
wrong in a fluent chain.

### A-07 — Custom codec precedence is implicit

`buildRegistry` orders `base, explicit codecs, derived providers` (`RegistryBuilder.scala:143-152`).
A `withCodec(new MyUuidCodec)` will **not** replace a UUID codec already in the base registry.
`README.md` §"Custom codec interoperability" says a registry codec is used but does not state the
order.

### A-08 — Unused generated tables

`CaseClassFieldMapper` recurses into nested case classes and emits their tables
(`CaseClassFieldMapper.scala:112-125`), but decode only reads the root's (nested types decode
through their own codecs). Same for `ClassToCaseFlagMap`'s recursive walk. This increases
generated code size and compile time and is the reason F-06 exists.

### A-09 — Default-method fallback regex

`CaseClassFactory.scala:224`: `""".*default.*(\d+)"""` captures only the last digit (greedy
`.*`). Reached only if the standard `$lessinit$greater$default$N` lookup fails, which it does not
on supported compilers. Latent.

### A-10 — Non-string discriminator

`SealedTraitCodecGenerator.scala:155` calls `reader.readString()`; a discriminator stored as
another BSON type produces the driver's generic `BsonInvalidOperationException` rather than the
library's discriminator diagnostics.

### A-11 — `CachedCodecRegistry` and `computeIfAbsent` (POTENTIAL)

`CachedCodecRegistry.scala:33-39` calls `underlying.get` inside `ConcurrentHashMap.computeIfAbsent`.
If constructing a codec ever looked up another class through the **same** cache instance during
that call, `ConcurrentHashMap` can throw `IllegalStateException: Recursive update`. Generated
codecs resolve nested codecs lazily, and the recursive-model specs pass, so no reproduction is
known. Needs a targeted test before any change.

### A-12 — Public surface larger than documented

Because the macro objects are public (their members partly `private[mbannour]`), MiMa protects
symbols nobody documented as API: `AnnotationName.extractAnnotationMap`,
`CaseClassBsonWriter.writeOptionField`, `EnumCodecGenerator.*`, `MongoFieldMapper`,
`CachedCodecRegistry`, the deprecated `createCodecProviderIgnoreNone/EncodeNone`. Any cleanup is a
binary-compatibility decision for 2.0, or needs deprecation in 1.x.

---

## Build, tooling and documentation findings

### B-01 — `.scalafix.conf` is invalid (CONFIRMED build)

`sbt "scalafixAll --check"` exits 1: `found option 'useScala3ImportSyntax' which wasn't expected`
and the same for `wildcardSymbol` (`.scalafix.conf:9-10`) under sbt-scalafix 0.14.10. Scalafix
is not run in CI, so this is invisible there.

### B-02 — Malformed `-Wconf` (CONFIRMED build)

The compile log shows `Failed to parse -Wconf configuration: msg=unused local definition:s,cat=unused:s`
/ `unknown category: unused`: the Compile option at `build.sbt:118` and the Test option at
`build.sbt:132` are merged into one filter list that Scala 3.3.9 rejects, so the intended
suppression does not apply.

### B-03 — Line endings (CONFIRMED build, environment)

This checkout has `core.autocrlf=true`; working-tree files are CRLF and `scalafmtCheckAll` reports
57 files "not formatted". The same check passes on a clean `core.autocrlf=false` clone of the same
commit. The repository has no `.gitattributes`, so any contributor on Windows/WSL with
`autocrlf=true` sees false format failures.

### B-04 — Stale statements

* `docs/README.md` ("Two things to know") says `RegistryBuilder` does not summon a
  `given CodecConfig`; the code honours it (`RegistryBuilder.scala:130`) and `README.md:206`
  says so.
* `.github/workflows/test.yml:59` says the published artifact is built with 3.7.x (it is 3.3.9).
* `CONTRIBUTING.md:61,77` lists 3.5.x as supported and `target/scala-3.7.1/api/` as the doc
  output; the CI matrix has no 3.5 and the default compiler is 3.3.9.
* `ROADMAP.md:156-160` leaves "Tag 1.0.0" and the artifact decision unchecked although 1.0.0 and
  1.0.1 are released on the `_3` artifact.
* `docs/ENUM_SUPPORT.md` overstates `@BsonEnum` (F-07).
* `docs/internal/SUPPORTED_TYPES_AUDIT.md` is accurate for what it covers but predates F-01..F-11.

### B-05 — Documentation is not compile-checked

There is no mdoc or equivalent. `examples/` compiles locally (`sbt examples/compile`, exit 0)
but no CI job compiles it. README and `docs/*.md` snippets are not compiled anywhere.

---

## Observations from TASK-005

Found by the TASK-005 behavior probes ([evidence](decisions/evidence/task-005/probe-output.txt);
JDK 21, driver 5.15.0, working tree with the TASK-003/004 fixes). These are **untriaged**: no
severity, no backlog task yet unless one is named. None was fixed in TASK-005, which was
documentation-only.

| ID | Observation | Evidence | Related |
|---|---|---|---|
| O-1 | `Char` in a driver-written nested collection (`List[List[Char]]`) is stored as a **string** (`[["x"]]`); everywhere else it is Int32 (`120`). Both decode. This is a position inconsistency of the F-01 kind | probe `D02 char` | ADR-002, policy principle 2 |
| O-2 | `CaseClassBsonWriter.writeOptionField` turns **every** `CodecConfigurationException` raised during encoding into `IllegalArgumentException("No codec found for type: …")`, even when the codec exists and refused (UUID with an unspecified representation). A `List` is reported as a "sealed trait" | probe `D01 enc`; `CaseClassBsonWriter.scala:200-220` | ADR-001 |
| O-3 | `docs/BSON_TYPE_MAPPING.md:50-52` says a custom `Codec[UUID]` changes the stored shape; for direct fields it does not (derivation ignores the registry). The comment at `SupportedTypeContractSpec.scala:86-87` ("still claims the Binary form") is stale: that document now says String | probe `D01 enc` STANDARD/JAVA_LEGACY direct | ADR-001, MSC-P0-10 |
| O-4 | `Filters.eq(field, uuid)` never matches a direct UUID field written by this library: it encodes Binary (configured registry) or throws (default registry), while the field is a string. Undocumented query hazard | probe `D01 query` | ADR-001 |
| O-5 | A generic case class with defaults (`GenDef[A](o: Option[A] = None, n: Int = 3)`) fails derivation with the internal message "Expected a ValDef for field A", not a "Suggestions" diagnostic. Generic models are documented as unsupported | probe compile error, recorded in the evidence file | AGENTS rule 4 |
| O-6 | `mutable.Map[String, V]` is encoded as an `Iterable` of pairs and fails (`No codec found for type: scala.Tuple2`); `Array[Int]` and `java.util.List` fail on encode; 15 other collection kinds encode and fail only on decode. All compile | probe `D04` | ADR-004 |
| O-7 | `EnumValueCodecProvider.forOrdinalEnum` decoding (`EnumCodecGenerator.fromInt(value, "")`) falls back, for a number that is not a valid ordinal, to a case whose `code` method returns it, using runtime reflection. Undocumented; a number that is both an ordinal and a code decodes as the ordinal | code reading, `EnumCodecGenerator.scala:142-165`; not probed | ADR-006 |
| O-8 | Tags `v.0.0.1`–`v.0.0.5` had no UUID case in the writer, so direct UUID fields were written by the registry codec (possibly Binary 3/4). Such 0.x documents still decode (Binary 4 always, Binary 3 with the matching representation) | `git show <tag>:…/CaseClassBsonWriter.scala` | ADR-001 |

## What was checked and found sound

Recorded so that later work does not re-investigate them:

* **Cross-module derivation without `-Yretain-trees`:** a model in a separate sbt module,
  derived from a module compiled without `-Yretain-trees`, encodes and decodes with defaults
  (probe `xmod`). The library's own `-Yretain-trees` flag is not a user requirement.
* **Opaque type over `String`:** encodes as the underlying string (probe `opaque-roundtrip`,
  encode only).
* **`java.math.BigDecimal`, `Array[Byte]`, `Instant`:** round-trip through the driver codecs with
  `MongoClient.DEFAULT_CODEC_REGISTRY` (probes). These close the "decode not covered" gaps noted in
  `docs/internal/SUPPORTED_TYPES_AUDIT.md`, but only as probes, not as repository tests.
* **`Option[Short]`, `Option[Char]`, `List[Byte]`:** round-trip (probes).
* **Discriminator machinery:** single resolution point shared by sealed and subtype codecs
  (`DiscriminatorResolver`), compile-time and build-time collision checks, frozen by specs.
* **Compile-time diagnostics:** consistently formatted, frozen by `DiagnosticContractSpec` and
  related negative-compile specs.
* **Compatibility discipline:** MiMa with no filters against 1.0.0, Scala and driver matrices,
  golden fixtures, model-evolution specs. This is the strongest part of the project.
