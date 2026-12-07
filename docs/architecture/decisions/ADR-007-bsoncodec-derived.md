# ADR-007 — `BsonCodec.derived`

* **Identifier:** ADR-007 (decision D-07, finding F-10)
* **Status:** PROPOSED — not approved; only the maintainer can approve.
* **Date:** 2026-12-06 (TASK-005)
* **Policy principles applied:** 7, 9, 11 of [BSON_COMPATIBILITY_POLICY.md](../BSON_COMPATIBILITY_POLICY.md)

## Context

`BsonCodec[T]` (`BsonCodec.scala:19-38`) is a public trait with `encode`, `decode`, `encoderClass`
and `toCodec`. Its companion has `apply`, `fromCodec`, the `imap` extension, and
`inline def derived[T](using ClassTag[T], CodecConfig): BsonCodec[T]` (`:55`). All of them exist in
v1.0.0, so they are under the 1.x MiMa baseline. The scaladoc says the trait offers "a more
functional and composable alternative to directly working with MongoDB codecs". The README and the
user docs do not mention `BsonCodec`.

## Confirmed current behavior

Probe lines `D07` ([evidence](evidence/task-005/probe-output.txt)), `given CodecConfig = CodecConfig()`:

| Model | `BsonCodec.derived[T].toCodec` | Same model via `RegistryBuilder.from(DEFAULT_CODEC_REGISTRY)` |
|---|---|---|
| `DFlat(name: String, n: Int, o: Option[Int], l: List[String], m: Map[String, Int], u: UUID)` | encodes `{"name": "a", "n": 1, "o": 2, "l": ["x"], "m": {"k": 3}, "u": "123e…"}` and round-trips | (same) |
| `DOid(_id: ObjectId)` | fails: `No codec found for type: org.bson.types.ObjectId`; decode fails too | `{"_id": {"$oid": …}}` |
| `DOuter(inner: DInner)` | fails: `No codec found for type: …DInner` (encode and decode) | `{"inner": {"x": 1}}` (with `DInner` registered) |
| `DInstant(t: java.time.Instant)` | fails: `No codec found for type: java.time.Instant` | (works with JSR-310 in the base) |
| `DEnum(level: Level)` | fails: `No codec found for sealed trait: …Level` | works with an enum provider |

Mechanism: `derivedImpl` (`BsonCodec.scala:58-85`) calls the **same generator** as
`RegistryBuilder` (`CaseClassCodecGenerator.generateCodec[T](cfg, registry)`) but passes
`CodecRegistries.fromCodecs()`, an empty registry (`:81`). Every field that derivation does not
write itself is looked up in that empty registry and fails. Derivation writes primitives, `String`,
`UUID`, and `Option`/collections/maps of those itself. Annotations (`@BsonProperty`, `@BsonId`,
`@BsonIgnore`), `NoneHandling` and discriminator configuration come from the same generator and
`CodecConfig`, so they agree with `RegistryBuilder` for case classes. `derived` rejects non-case
types at compile time with a "Suggestions" diagnostic that recommends `RegistryBuilder`. Sealed
hierarchies are therefore unsupported. There is no `given CodecConfig` default, so a caller (or a
`derives BsonCodec` clause) must provide one.

## Historical persisted representation

For models that work (flat scalar models), the output is identical to `RegistryBuilder`, because the
generator is the same. Models with registry-resolved fields never encoded, so no documents exist.

## Existing documented contract

Scaladoc only ("Create a BsonCodec using inline macro derivation for case classes"). No limitation
is documented.

## Existing tested behavior

* `BsonCodecSpec.scala:127-…`: `derived` for flat case classes (`Person(name, age)`).
* `FindingRegressionSpec` "F-10 [DECISION_REQUIRED]": 2 pending tests (ObjectId, nested). Their
  candidate is "it encodes".

## Official driver behavior

Not applicable. The resulting `Codec[T]` (via `toCodec`) is an ordinary driver codec.

## Options considered

* **A. Correct `derived` in place** by giving it a non-empty default base registry (the bson-level
  providers available in the core's dependency, `mongo-scala-bson`: `ValueCodecProvider`,
  `BsonValueCodecProvider`, `Jsr310CodecProvider`, Scala `IterableCodecProvider`). ObjectId and
  `Instant` start working; nested case classes **still fail**, because they must be registered. It
  embeds a library-chosen registry policy that users cannot see or change.
* **B. Unify internally**: `derived` builds through `RegistryBuilder`. This has the same nested-type
  problem as A, and `RegistryBuilder` needs a base registry anyway, so it is A with extra machinery.
* **C. Additive registry-aware entry point**, for example
  `inline def derivedWith[T](registry: CodecRegistry)(using ClassTag[T], CodecConfig): BsonCodec[T]`,
  calling the same generator with the caller's registry. Existing `derived` unchanged, but documented.
* **D. Deprecate `derived`** in favor of `RegistryBuilder` (or C), keeping it binary-compatible until
  a major release.

## Recommended option

**Document now; then C; D optional after C.** A and B are not recommended.

## Rationale

* The two entry points already share one generator. The only divergence is the registry, so
  convergence means making the registry explicit, not merging code. This agrees with the brief's
  preference ("preserve the existing public API and converge on one coherent derivation contract").
* A fixes `ObjectId` but not nested models, the most common non-flat case. It would also introduce
  a hidden, library-chosen base registry with no `UUID` representation and no enum providers, a
  second source of configuration-dependent behavior (policy principle 8). It solves only part of the
  problem, and implicitly.
* C is explicit, additive, MiMa-safe, and covers every case `RegistryBuilder` covers, provided the
  caller's registry holds the nested codecs.
* Removing `derived` is not considered: it is public in 1.0.0, and undocumented is not the same as
  unused.

## Compatibility analysis

| Dimension | Document | C | D |
|---|---|---|---|
| Source | none | none (new name) | deprecation warning (fatal under `-Werror`) |
| Binary | none | additive; MiMa green | none |
| Write / read / forward / query | none | none: same generator, and only previously failing models change | none |
| Operational | none | none | none |
| Semantic | none | none | none |

## Migration requirements

None. Users of models with registry-resolved fields move to `derivedWith(registry)` or
`RegistryBuilder`. Both produce the same BSON for the same model and configuration.

## Risks

* Name choice. An overload named `derived` could interfere with `derives BsonCodec` clause
  resolution. Whether Scala 3 accepts overloaded `derived` members in `derives` clauses was not
  verified, hence a distinct name.
* C's codec is fixed to the registry passed at creation. `RegistryBuilder` providers receive the
  registry the driver passes at lookup time, which matters under
  `MongoClientSettings.uuidRepresentation` wrapping (ADR-001). This must be documented. For
  registry-sensitive types, `RegistryBuilder` remains the recommended path.

## Open questions

1. Name of the new entry point (`derivedWith`, `derivedFrom`, …)?
2. Should the README document `BsonCodec` at all, or keep it a secondary API? The recommendation is a
   short section stating its scope and the registry rule.
3. Deprecate `derived` (D) after C ships? This depends on whether `derives BsonCodec` is a supported
   use. Currently it requires a user-provided `given CodecConfig`.

## Implementation scope (when approved)

* Step 1 (patch): scaladoc of `derived` states that only fields derivation writes itself are
  supported and names the alternatives; one README paragraph.
* Step 2 (minor): `derivedWith[T](registry)` in `BsonCodec.scala`, reusing `derivedImpl` with the
  registry as an argument. No change to `derived`.
* Non-goals: sealed-hierarchy support in `BsonCodec`; a default registry; changing `RegistryBuilder`.

## Required regression tests

* Rewrite the 2 F-10 pending tests: `derived` keeps failing on ObjectId and nested models with the
  documented message (contract), and `derivedWith(registry)` encodes ObjectId, `Instant` and a nested
  model, producing BSON **identical** to the `RegistryBuilder` codec for the same model (assert
  equality of the two encodings).
* Annotations (`@BsonProperty`, `@BsonId`, `@BsonIgnore`) and `ignoreNone` produce identical output
  through both entry points.
* MiMa green.

## Acceptance criteria

* For every model in the D-07 probe set, `derivedWith` produces the same document as `RegistryBuilder`.
* `derived` behavior is unchanged and documented.

## Proposed release classification

Step 1: **patch**. Step 2: **minor** (new public API). D: **minor** (deprecation); removal **major**.
