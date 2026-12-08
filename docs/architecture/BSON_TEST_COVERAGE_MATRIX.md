# BSON test coverage matrix

What the regression suite added by MSC-P0-01 actually executes, and with what result. Every status
below comes from a test that ran (commands and totals in [§ Verification](#verification)); cells
that no test executes are marked `NOT_TESTED` and are not counted as covered.

Measured on revision `43aeb95` (v1.0.1) plus the uncommitted test code, Scala 3.3.9,
`mongo-scala-bson` / driver 5.17.0, JDK 21.

**Updated by TASK-003 (MSC-P0-02):** F-04 is fixed in production code (uncommitted). Its four
former `KNOWN_FAILURE` tests are now ordinary passing tests marked `[FIXED]`, and
`MapValueDecodingSpec` (§ 2a) was added. Every other status is unchanged and was re-verified by the
TASK-003 runs ([BUILD_BASELINE.md § TASK-003](BUILD_BASELINE.md#task-003-verification-f-04-fix)).

**Updated by TASK-004 (MSC-P0-03):** F-01 is fixed in production code (uncommitted). Its 10 matrix
cells and its integration test are now ordinary passing tests, and `FloatContainerSpec` (§ 2b) and
one integration test were added. Every other status is unchanged
([BUILD_BASELINE.md § TASK-004](BUILD_BASELINE.md#task-004-verification-f-01-fix)).

**Updated by TASK-006:** the TASK-004 fix had stopped using a registered primitive-`float` codec;
that v1.0.1 behavior is restored. `FloatCustomCodecCompatibilitySpec` (§ 2c) and one integration
test were added, and one `FloatContainerSpec` test that asserted the TASK-004 behavior was replaced
(§ 2b, area I). No matrix cell status changed
([BUILD_BASELINE.md § TASK-006](BUILD_BASELINE.md#task-006-verification-float-custom-codec-repair)).

## Statuses

| Status | Meaning | How the test behaves |
|---|---|---|
| `PASS` | The behavior is correct and asserted. | Ordinary test. |
| `KNOWN_FAILURE` | A confirmed invariant violation (finding in [TECHNICAL_AUDIT.md](TECHNICAL_AUDIT.md)). The assertion states the correct behavior. | Pending, **pinned to the observed failure** (exception type and message fragments). An unrelated failure fails the test; a fix makes it fail with "F-xx no longer reproduces" until the marker is removed. |
| `DECISION_REQUIRED` | Correct behavior is not yet defined; the assertion states a **candidate** from [BSON_COMPATIBILITY_DECISIONS.md](BSON_COMPATIBILITY_DECISIONS.md), not a contract. | Same pinned-pending mechanism. |
| `UNSUPPORTED` | The library documents the shape as unsupported. | — (no cell in this suite currently has this status) |
| `NOT_TESTED` | No test in this suite executes the cell. | — |

The pinned-pending mechanism is `KnownDefects.knownDefect` (`src/test/scala/.../regression/KnownDefects.scala`),
self-tested by `KnownDefectsSpec`. It replaces the `pendingUntilFixed` approach first planned in the
backlog, because `pendingUntilFixed` accepts *any* exception and so would hide a new, unrelated failure.

## 1. Scalar × position matrix (`BsonPositionMatrixSpec`)

Each cell is three independent tests:

* **E** — encode: `CodecTestKit.encode(value)` equals a `BsonDocument` built by hand from `org.bson`
  value classes (never produced by the codec under test);
* **D** — decode: a hand-written fixture document decodes to the expected value (fixtures use
  *two* distinct values for collections and maps, so decoding is not checked only on one element);
* **R** — round trip: `decode(encode(v)) == v`.

Base registry: `RegressionRegistries.driverDefaults` — `ValueCodecProvider`, `BsonValueCodecProvider`,
`Jsr310CodecProvider`, Scala `IterableCodecProvider`; the same providers as
`MongoClient.DEFAULT_CODEC_REGISTRY`, which is not on the unit test classpath. The integration spec
repeats the decisive cells with the real default registry (§ 4).

Expected BSON type per scalar (written independently in the spec): String → string; Int, Byte,
Short, Char → int32; Long → int64; Double, Float → double; Boolean → boolean; UUID → string (direct);
ObjectId → objectId; `java.math.BigDecimal` → decimal128; `Instant` → date.

| Scalar | direct | `Option[T]` | `List[T]` | `Vector[T]` | `Set[T]` | `Map[String, T]` |
|---|---|---|---|---|---|---|
| String | PASS | PASS | PASS | PASS | PASS | PASS |
| Int | PASS | PASS | PASS | PASS | PASS | PASS |
| Long | PASS | PASS | PASS | PASS | PASS | PASS |
| Double | PASS | PASS | PASS | PASS | PASS | PASS |
| Float | PASS | PASS (E, R were KNOWN_FAILURE F-01 until TASK-004) | PASS (same) | PASS (same) | PASS (same) | PASS (same) |
| Boolean | PASS | PASS | PASS | PASS | PASS | PASS |
| Byte | PASS | PASS | PASS | PASS | PASS | PASS |
| Short | PASS | PASS | PASS | PASS | PASS | PASS |
| Char | PASS | PASS | PASS | PASS | PASS | PASS |
| UUID | PASS | E, R: DECISION_REQUIRED F-02; D: PASS (from string) | same | same | same | same |
| ObjectId | PASS | PASS | PASS | PASS | PASS | PASS |
| `java.math.BigDecimal` | PASS | PASS | PASS | PASS | PASS | PASS |
| `Instant` | PASS | PASS | PASS | PASS | PASS | PASS |

"PASS" means E, D and R all pass. For UUID containers the encode test asserts only that encoding
succeeds; it has no expected document, because the representation is undecided (D-01).

Additional collection kinds (justification: `Seq` is the most common declared type; `IndexedSeq` is
the probed failure F-11):

| Scalar | `Seq[T]` | `IndexedSeq[T]` |
|---|---|---|
| Int | PASS | PASS (D, R fixed in TASK-016; formerly KNOWN_FAILURE F-11) |
| String | PASS | PASS (D, R fixed in TASK-016; formerly KNOWN_FAILURE F-11) |

Nested combinations (justification: each exercises a different reader path — nested arrays, nested
documents, case classes inside containers). All E/D/R:

| Shape | Status |
|---|---|
| `Option[List[Int]]` | PASS |
| `Option[Map[String, Int]]` | PASS |
| `List[List[Int]]` | PASS |
| `List[Map[String, Int]]` | PASS |
| `Map[String, List[Int]]` | PASS |
| `Map[String, Map[String, Int]]` | PASS |
| `Option[case class]` | PASS |
| `List[case class]` | PASS |
| `Map[String, case class]` | PASS |

Not covered by the matrix (`NOT_TESTED` here): other scalars (`BigInt`, `scala.BigDecimal`,
`LocalDate` and other java.time types, `Array[Byte]` in containers), `None` encode semantics beyond
`Option[T]` direct fields (covered by existing `OptionCompatibilitySpec`), collection kinds other
than the ones above (`ArraySeq`, `SortedSet`, `ListSet`, mutable collections, `Iterable`), map keys
other than `String`, sealed hierarchies and enums inside containers (covered elsewhere for some
shapes, not re-verified here).

## 2. Findings (`FindingRegressionSpec`)

| Finding | Test(s) | Status |
|---|---|---|
| F-01 Float in containers | matrix cells above (10); reference: direct Float is BSON double | **PASS — fixed in TASK-004** (formerly KNOWN_FAILURE); more in § 2b |
| F-02 UUID by position | matrix cells (10); STANDARD registry: direct = string PASS, decode Binary 4 into `Option[UUID]` PASS, one BSON type in every position | DECISION_REQUIRED (references PASS) |
| F-03 Option in containers | round trip `List[Option[Int]]` / `Map[String, Option[Int]]` with and without `None` (4): **KNOWN_FAILURE** (writer pending); decode `[1, null]` and `{a:1, b:null}` (2): **PASS — fixed in TASK-017**; `OptionElementDecodingSpec` (reader only: ordered kinds, `Set`, maps with null-valued keys and F-04 sibling keys, element types, numeric safety, nesting, product-field isolation, malformed values, custom codecs, `Option[Option[T]]`, writer unchanged); `OptionElementIntegrationSpec` against MongoDB | **PARTIAL** (reader PASS; ADR-003 accepted) |
| F-04 map key = sibling field | encode PASS; decode fixture, round trip, compatible-type variant (runtime class must be `java.lang.Integer` inside `Map[String, Int]`) | **PASS — fixed in TASK-003** (formerly KNOWN_FAILURE); more in § 2a |
| F-05 narrowing | boundaries of Byte/Short/Char decode and round trip (4) PASS; reject out-of-range (6 Byte, 4 Short, 3 Char, 1 `List[Byte]`) with exception type and message, each naming the value 1.0.2 produced; `NumericNarrowingSpec`: boundaries accepted and out-of-range rejected in 9 positions per type (direct, `Option`, `List`, `Vector`, `Set`, map value, `List[List]`, `Map[String, List]`, `Option[List]`) with leaf runtime classes checked, non-Int32 paths and encoding unchanged | **PASS — fixed in TASK-013** (formerly DECISION_REQUIRED; ADR-002 accepted) |
| F-06 same simple name | encode PASS; decode fixture, round trip | KNOWN_FAILURE (encode PASS) |
| F-07 `@BsonEnum(nameField)` | round trip via `forStringEnum` PASS; encode `"H"`, decode `"H"` | DECISION_REQUIRED (reference PASS) |
| F-08 `MongoFieldMapper` | codec and `MongoPath` use `_id` PASS; mapper contains `_id`; cache, both lookup orders | KNOWN_FAILURE (reference PASS) |
| F-09 named `@BsonProperty` | positional form derives, encodes, paths PASS; named form: `register`, `MongoPath.of`, `MongoFieldMapper.asMap` (via `typeCheckErrors`) | KNOWN_FAILURE (reference PASS) |
| F-10 `BsonCodec.derived` | ObjectId field, nested case class | DECISION_REQUIRED |
| F-11 `IndexedSeq` decode | matrix cells (4); `IndexedSeqDecodingSpec`: empty/single/multiple/duplicates/order, the three declared forms (runtime class `Vector`), `String`/`Float`/case-class elements, `Option`/`List`/`Map` nesting and `IndexedSeq[List]` (inner classes checked), numeric narrowing inside, encodings unchanged, `ArraySeq`/`ArrayBuffer`/`mutable.IndexedSeq` still failing with the old message | **PASS — fixed in TASK-016** (formerly KNOWN_FAILURE; ADR-004 accepted) |
| F-12 Option default | non-Option default applied PASS; explicit null → None PASS; absent → `Some(5)` | DECISION_REQUIRED (references PASS) |
| F-13 null String | diagnostic names the model | KNOWN_FAILURE |

Observed during this task (recorded in [ADR-003](decisions/ADR-003-optional-collection-elements.md), decision D-03):
decoding `[1, null]` into `List[Option[Int]]` does not fail — it yields a `List` holding a raw `1`
and `null`, violating the static type; the same holds for `Map[String, Option[Int]]`. And for F-04
with a type-compatible sibling (`count: Long`), the map value was silently decoded as a
`java.lang.Long` inside a `Map[String, Int]` (fixed in TASK-003).

### 2a. F-04 coverage added by TASK-003 (`MapValueDecodingSpec`)

All 26 tests PASS on the fixed decoder. Expected documents are hand-built. "Before" means the same
test run against the unfixed `CaseClassCodecGenerator.scala` from `43aeb95`.

| Area | Tests | Before the fix |
|---|---|---|
| A. Incompatible sibling type: product, `List[String]`, `Boolean` siblings | 2 encode, 3 decode/round trip | encode passed; decode failed |
| B. Compatible sibling type: runtime class of `Map[String, Long/Double/Float/Short/Byte]` values next to `Int`/`Long`/`Double` siblings | 4 decode, 1 encode | decode returned the sibling's boxed type (e.g. `java.lang.Integer` in `Map[String, Long]`, `java.lang.Double` in `Map[String, Float]`); encode passed |
| C. Encoding unchanged | every area has an encode test against a hand-built document | passed (encoding is not touched) |
| D. Historical documents | every decode test uses a hand-built document, i.e. exactly what 1.0.1 writes (encoding is identical) | failed; now decodes, so no migration is needed |
| E. Nested maps: `Map[String, Map]`, `Map[String, List]`, `List[Map]`, `Option[Map]`, with keys equal to field names at each depth | 1 encode, 2 decode/round trip | encode passed; decode failed |
| F. Products as map values, including a `@BsonProperty`-renamed field whose BSON name is also a key and a sibling | 1 encode, 2 decode/round trip | encode passed; decode failed |
| G. Maps inside nested products (direct, in `List`, as map values), keys equal to inner and outer field names | 1 encode, 2 decode/round trip | encode passed; decode failed |
| H. Custom codecs: a non-case value type, and a case class whose only codec is hand-written | 1 encode, 2 decode | encode passed; decode failed (key collision) |
| J. Malformed values: a wrong BSON type is rejected for colliding and ordinary keys; the driver's lossless Int64→Int conversion is kept; lossy Int64/Double rejected | 4 | colliding-key rejection **was silently accepted** (a `String` inside `Map[String, Int]`) and the colliding-key conversion failed; ordinary-key behavior passed before and after |

### 2b. F-01 coverage added by TASK-004 (`FloatContainerSpec`)

All 25 tests pass on the fixed writer. "Before" means the same test run in a clone whose
`CaseClassBsonWriter.scala` is the `43aeb95` version, with every other change of this tree applied.
Expected doubles are literals (`0.1f` → `0.10000000149011612`, `Float.MinPositiveValue` →
`1.401298464324817e-45`, `Float.MaxValue` → `3.4028234663852886e38`) and are compared by raw bits
where the sign of zero or NaN matters.

| Area | Tests | Before the fix |
|---|---|---|
| A. Direct field reference: 8 finite edge values bit for bit; NaN, ±Infinity encode and decode | 2 | passed (unchanged) |
| B. `Option[Float]`: `Some` exact BSON for the edge values; round trip bit for bit incl. non-finite; `None` policy (null by default, omitted with `ignoreNone`, both read as `None`); hand-written decode to `java.lang.Float` | 4 | 2 failed (`No codec found for type: float`); `None` policy and decode passed |
| C. `List`/`Vector`/`Seq`/`Set`: exact arrays; negative zero by bits; empty collections; hand-written decode with runtime class; round trip bit for bit | 5 | 3 failed; empty collections and decode passed |
| D. `Map[String, Float]`: exact document; empty map; round trip with runtime class; key equal to a `Double` sibling (with F-04) | 4 | 3 failed; empty map passed |
| E. Nested: `Option[List]`, `List[Map]`, `Map[String, List]`, `List[List]` exact BSON and round trip; a case class holding Float containers inside another model | 4 | nested collections **passed** (written by the driver's collection codecs); the case class holder failed (2) |
| H. Established decoding: non-float doubles round to the nearest Float; out-of-range doubles rejected; Int32 element read through the registry's Float codec | 3 | passed (decoder untouched) |
| I. Custom codecs: a registered `float` or `java.lang.Float` codec does not change a direct field; a primitive-`float` codec writes `Option`/`List`/`Map` positions (`"p1.5"`, as in v1.0.1; revised in TASK-006, which replaced the TASK-004 test that asserted the double); a `java.lang.Float` codec leaves them as doubles and still applies to nested-collection elements | 4 | (TASK-006 revision) the primitive-codec test fails on the TASK-004 writer, passes on v1.0.1 and on the repaired writer |

Existing difference recorded, not changed: a `java.lang.Float` codec in the registry is ignored for
direct fields and single-level containers, which derivation writes, but applies to elements of
nested collections, which the driver's collection codecs write. The writer treats the other
scalars (`Int`, `Long`, `Double`, …) the same way, so the same split is expected for them, but this
task tested it for `Float` only. Whether that should be unified is a policy question for the
decision review, not part of F-01.


### 2c. Custom `Float` codec compatibility added by TASK-006 (`FloatCustomCodecCompatibilitySpec`)

19 tests, expected documents written by hand. Codecs: a primitive-`float` codec writing `"p<v>"`, a
`java.lang.Float` codec writing `"b<v>"`, one that throws its own exception, one that throws
`CodecConfigurationException`. The same spec was compiled against three library trees
([evidence](decisions/evidence/task-006/spec-by-revision.txt)).

| Area | Tests | v1.0.1 | TASK-004 | Repaired |
|---|---|---|---|---|
| A. Default registry: doubles in every single-level position; positions that always encoded; `float` looked up at most once per codec (TASK-008: replaced by "once per field write, through the provider contract, nothing remembered") | 3 | 2 fail (encode failed; lookup per element) | pass | pass |
| B. Primitive codec (base and `withCodec`): `Option`/`List`/`Vector`/`Set`/`Map` written by it; direct field and nested collections unchanged; nested case class | 3 | pass | 2 fail | pass |
| C. Historical decoding: `"p1.5"` documents decode with a `java.lang.Float` codec; round trip with both codecs; primitive-only decode fails as before; doubles readable | 4 | pass | 1 fail (round trip) | pass |
| D. Precedence: `java.lang.Float` codec leaves single-level positions as doubles, applies to nested collections from the base, is shadowed via `withCodec`; both codecs keep their own positions | 4 | 1 fail (single-level positions did not encode) | 1 fail (both codecs) | pass |
| E. Intentional failures: own exception propagates; CCE wrapped as `IAE("No codec found for type: float")` with cause; direct field unaffected | 3 | pass | 2 fail | pass |
| F. Map sibling isolation (F-04 with the primitive codec): encode through the codec; decode as `V` | 2 | 1 fail (F-04 decode) | 1 fail (encode) | pass |
| Totals | 19 | 15 pass, 4 fail | 12 pass, 7 fail | 19 pass |
| Integration: primitive + boxed codecs, server round trip, raw document `"p1.5"` / nested `"b1.5"` / direct double (`DefaultRegistryRegressionSpec`) | 1 | — | — | pass |
### 2d. `Float` lookup failures and lookup scope added by TASK-008 (`FloatLookupFailureSpec`)

16 tests. A scripted provider answers only for the primitive `float` class, with a codec, `null`
or an exception on its n-th lookup; expected documents are written by hand.

| Area | Tests | TASK-006 tree | TASK-008 |
|---|---|---|---|
| R-A. Provider throws `CodecConfigurationException`: every single-level position and a nested case class fail with v1.0.1's `IAE` and the provider's cause; every later write fails again; direct field never looks up; empty collection/map/`None` never look up; one lookup before failing | 6 | 3 fail (double written; failure remembered) | pass |
| Other exception from the provider propagates unwrapped | 1 | pass | pass |
| Transient answers: failure then codec; failure then `null`; `null` then codec | 3 | 3 fail (first answer remembered) | pass |
| Contract answers: `null` → doubles; codec → its output; a supplied codec that refuses → its exception | 3 | pass | pass |
| R-B. One provider lookup per field write (plus one cached resolution of a found codec); independent registries alternately; 8 threads × 50 writes through one codec for absent / present / failing | 3 | 2 fail | pass |
| Totals | 16 | 13 run there: 5 pass, 8 fail ([evidence](decisions/evidence/task-008/spec-before-after.txt)) | 16 pass |

### F-09 isolation

The named-argument form makes the macro throw a `MatchError` during expansion. Scala 3 reports an
exception thrown inside a macro as an ordinary compile error at the expansion site, so
`scala.compiletime.testing.typeCheckErrors` captures it and returns it as a value; the test module
compiles normally and only these tests are affected. The model declaration itself compiles; only
derivation from it fails. Verified on Scala 3.3.9 (and the matrix runs listed below). Limitation: a
failure of the compiler itself (as opposed to an exception in macro code) would not be captured
and would fail compilation of the test module — loudly, not silently.

## 3. Helper self-test (`KnownDefectsSpec`)

Five tests, all PASS: matched failure → pending; passing body → failure naming the finding; other
exception type → rethrown; same type, other message → rethrown; match through the cause chain.

## 4. Driver default registry and server round trip (`integration/.../DefaultRegistryRegressionSpec`)

Uses `MongoClient.DEFAULT_CODEC_REGISTRY` and a `mongo:6.0.19` container.

| Test | Status |
|---|---|
| All 13 scalars as direct fields: server round trip, and stored BSON type of each field read back raw | PASS |
| Nested containers (`Option[List]`, `List[List]`, `Map[String, List]`, `Map[String, Map]`): server round trip | PASS |
| F-02 direct UUID encodes as string | PASS |
| F-02 `Option[UUID]` insert/find | DECISION_REQUIRED (pinned: `No codec found for type: java.util.UUID`) |
| F-01 `List[Float]` insert/find | **PASS — fixed in TASK-004** (formerly KNOWN_FAILURE, pinned: `No codec found for type: float`) |
| F-01 `Option`/`List`/`Set`/`Map` of Float: stored types read back raw (double, widened `0.1f`, `-0.0` by bits, `Float.MaxValue`), server round trip, `java.lang.Float` elements (added in TASK-004) | PASS |
| F-04 insert then find, map key = sibling field | **PASS — fixed in TASK-003** (formerly KNOWN_FAILURE, pinned: `readString can only be called when CurrentBSONType is STRING`) |
| F-04 insert then find, compatible sibling type (`count: Long`): map value is a `java.lang.Integer` (added in TASK-003) | PASS |

## 5. Behavior probes of BUILD_BASELINE

Every row of [BUILD_BASELINE.md § Behavior probes](BUILD_BASELINE.md#behavior-probes) maps to an
executed test, except:

* *cross-module derivation without `-Yretain-trees`* — `NOT_TESTED` here; it needs a second sbt
  module, which this task may not add. It was verified only by the TASK-001 scratch probe.

## Verification

Run locally on 2026-12-06 (WSL2 Linux, JDK 21, Docker available). **No CI run was performed.**

| Command | Exit | Result |
|---|---|---|
| `sbt clean compile Test/compile` | 0 | — |
| `CI=true sbt compile Test/compile` (`-Werror`) | 0 | — |
| `sbt test` (Scala 3.3.9, driver 5.15.0), final tree | 0 | 862 succeeded, 0 failed, 62 pending (before: 592 succeeded, 0 pending) |
| `sbt integrationTests/test` (mongo:6.0.19) | 0 | 138 succeeded, 0 failed, 3 pending (before: 135) |
| `sbt mimaReportBinaryIssues` | 0 | no issues |
| `sbt "++3.3.1" test` | 0 | 860 succeeded, 62 pending¹ |
| `sbt "++3.8.0" test` | 0 | 860 succeeded, 62 pending¹ |
| `sbt -Dmongodb.version=5.7.0 test` (classpath: `bson-5.7.0.jar`) | 0 | 860 succeeded, 62 pending¹ |
| `scalafmtCheckAll scalafmtSbtCheck` in an LF clone with the new files | 0 | — |

¹ Run before the last two reference tests (`Array[Byte]` decode, opaque type) were added; those two
ran only on 3.3.9 / driver 5.15.0.

Per suite (final tree): `BsonPositionMatrixSpec` 249 + 24 pending; `FindingRegressionSpec` 16 + 38
pending; `KnownDefectsSpec` 5; `DefaultRegistryRegressionSpec` 3 + 3 pending.

The table above is the TASK-002 run. **After TASK-003** (F-04 fixed): `sbt test` gives 891 passed and
59 pending; `integrationTests/test` gives 140 passed and 2 pending. Per suite: `BsonPositionMatrixSpec`
249 + 24 pending (unchanged); `FindingRegressionSpec` 19 + 35 pending; `MapValueDecodingSpec` 26;
`KnownDefectsSpec` 5; `DefaultRegistryRegressionSpec` 5 + 2 pending. Commands, JDKs and the
Scala/driver matrix are in [BUILD_BASELINE.md § TASK-003](BUILD_BASELINE.md#task-003-verification-f-04-fix).

Not run: the full CI matrix (Scala 3.3.1–3.8.0 × drivers 5.7.0–5.15.0); only the cells above.
`integrationTests/scalafmtCheckAll` (not part of the CI gate) fails on the pre-existing
`SealedTraitIntegrationSpec.scala`, unchanged from `43aeb95`; the new integration spec is formatted.
