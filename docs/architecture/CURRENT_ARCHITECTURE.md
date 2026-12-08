# Current architecture

> **Audited revision:** `43aeb95a288c4bec11fd7ef8ed17cfab6f13d0ac` (tag `v1.0.1`, branch `main`), audited 2026-12-06.
> Every statement below was taken from source code, tests or build files at that revision. File
> references are `path:line` and line numbers are for that revision. Where behavior was measured
> rather than read, the measurement is in [BUILD_BASELINE.md](BUILD_BASELINE.md#behavior-probes).
>
> This is a maintainer document. For user-facing explanation see [../HOW_IT_WORKS.md](../HOW_IT_WORKS.md),
> which was written before the 1.0 contract review and is less precise. Where the two disagree, this file
> is based on the code.

## 1. Shape of the project

| Item | Value | Evidence |
|---|---|---|
| Build | sbt 1.12.15, single published module + 3 unpublished | `project/build.properties`, `build.sbt` |
| Published artifact | `io.github.mbannour:mongoscala3codec_3` | `build.sbt:81-82` (`name := "MongoScala3Codec"` → normalized module name) |
| Compiler for the published artifact | Scala 3.3.9 (3.3 LTS), `-Xtarget:11` | `build.sbt:11`, `build.sbt:122-125` |
| CI compiler matrix | 3.3.1, 3.3.9, 3.4.2, 3.6.3, 3.7.1, 3.7.4, 3.8.0 × JDK 11/17/19/21 (3.8.0 not on JDK 11) | `build.sbt:51-59`, `.github/workflows/test.yml` `test` job |
| Only runtime dependency | `org.mongodb.scala %% mongo-scala-bson 5.17.0` (brings `org.mongodb:bson`) | `build.sbt:31-33`, `build.sbt:100-105` |
| Driver matrix (CI) | 5.7.0 (floor), 5.9.2, 5.12.0, 5.15.0 (default) | `.github/workflows/test.yml` `driver-compatibility` job |
| Binary-compatibility baseline | MiMa against 1.0.0, no filters | `build.sbt:43`, `build.sbt:142-149` |
| Unpublished modules | `integration` (Testcontainers, `mongo:6.0.19`), `benchmarks` (JMH), `examples` | `build.sbt:152-208` |
| Production source | 25 files, 4,455 lines under `src/main/scala/io/github/mbannour/` | `wc -l` at the audited revision |

No module split exists: derivation, registry building, enum support, field paths and the test kit
all ship in the one artifact. Three untracked directories (`dsl/`, `dsl-testkit/`, `repository/`)
exist in the working tree but contain only ignored `target/` output; they are remnants of an
earlier DSL experiment (commit `ede6afd`, on branch `reposition-post-driver-5.7`, not on `main`).

### Packages

| Package | Role | Public surface |
|---|---|---|
| `io.github.mbannour.mongo.codecs` | Codec generation, registry builder, config, test kit | `RegistryBuilder`, `CodecConfig`, `NoneHandling`, `DiscriminatorStrategy`, `CodecProviderMacro`, `SealedCodecProviderMacro`, `EnumValueCodecProvider`, `BsonCodec`, `CachedCodecRegistry`, `CodecTestKit`, `DiscriminatorResolver` (object public, members `private[mbannour]`), `CaseClassCodecGenerator`/`SealedTraitCodecGenerator` (objects public, entry points `private[codecs]`) |
| `io.github.mbannour.bson.macros` | Compile-time model inspection, annotations | Annotations `BsonId`, `BsonIgnore`, `BsonDiscriminator`, `BsonEnum`; objects `AnnotationName`, `CaseClassMapper`, `CaseClassFieldMapper`, `CaseClassFactory`, `CaseClassBsonWriter`, `ClassToCaseFlagMap`, `EnumCodecGenerator`, `PathDependentTypes` (mostly `private[mbannour]` members, but the objects and some members such as `EnumCodecGenerator.fromString`, `AnnotationName.extractAnnotationMap`, `CaseClassBsonWriter.writeOptionField` are public and therefore under MiMa) |
| `io.github.mbannour.fields` | Field paths | `MongoPath.of`, `MongoPath.syntax.{?, each}`, `MongoFieldMapper`, `MongoFieldResolver` |

`@BsonProperty` is **not** defined here: the library reads the Scala driver's
`org.mongodb.scala.bson.annotations.BsonProperty` (`AnnotationName.scala:5`).

## 2. How a codec is derived

Derivation is **Scala 3 quoted macros over `quotes.reflect`**, not `scala.deriving.Mirror`.
(`Mirror` is used only by `MongoFieldMapper`, see §9.) There is no type-class derivation chain:
nested types are resolved **at runtime through the `CodecRegistry`**, not at compile time through
givens.

### 2.1 Entry points

```
RegistryBuilder.register[T]                       RegistryBuilder.scala:290-294
  └─ CodecProviderMacro.createCodecProvider[T]     CodecProviderMacro.scala:52-57, impl :111-176
       └─ CodecProvider.get(clazz, registry)       :172-174  (new codec on every call)
            └─ CaseClassCodecGenerator.generateCodec[T](config, registry)   CaseClassCodecGenerator.scala:30-33

RegistryBuilder.registerSealed[T]                  RegistryBuilder.scala:326-344
  ├─ SealedCodecProviderMacro.createProvider[T]    SealedCodecProviderMacro.scala:64-148
  │    └─ SealedTraitCodecGenerator.generateSealedCodec[T]   SealedTraitCodecGenerator.scala:43-188
  └─ SealedCodecProviderMacro.createSubclassProviders[T]     :174-237
       └─ one CodecProviderMacro.createCodecProvider per case-class subtype, with writeDiscriminator = true

BsonCodec.derived[T]                               BsonCodec.scala:55-85
  └─ CaseClassCodecGenerator.generateCodec[T](cfg, CodecRegistries.fromCodecs())   ← empty base registry
```

`registerAll[(A, B, ...)]`, `registerSealedAll`, `just`, `withTypes`, `registerIf` are tuple /
convenience wrappers over the two primary paths (`RegistryBuilder.scala:154-206`, `:373-454`).

### 2.2 Compile-time work (per derived case class `T`)

The generated `Codec[T]` (`CaseClassCodecGenerator.scala:137-397`) is assembled from five
macro-generated pieces:

| Piece | Produced by | Content | Consumed at |
|---|---|---|---|
| Validation | `CaseClassCodecGenerator.scala:62-135`, `PathDependentTypes.rejectIfPathDependent`, `ClassToCaseFlagMap.validateFieldType` (`ClassToCaseFlagMap.scala:42-76`), `CaseClassFieldMapper.flattenTypeArgs` (`CaseClassFieldMapper.scala:60-88`), `CaseClassMapper.validatedCaseClassSymbols` | Compile errors for non-case classes, `@BsonId`+`@BsonIgnore`, `@BsonIgnore` without default, multiple `@BsonId`, non-`String` map keys, tuples, types without `ClassTag` (generic parameters), path-dependent types, duplicate/empty discriminators | compile time |
| Writer | `CaseClassBsonWriter.writeCaseClassDataImpl` (`CaseClassBsonWriter.scala:23-151`) | A straight-line block, one write per non-ignored case field, dispatched on the **declared Scala type** | `encode` |
| Field type table | `CaseClassFieldMapper.createClassFieldTypeArgsMap` (`CaseClassFieldMapper.scala:22-180`) | `Map[simpleClassName, Map[persistedFieldName, List[Class[?]]]]`, the field type flattened into erased runtime classes, `Option` removed, primitives boxed | `decode` |
| Case/sealed flag table | `ClassToCaseFlagMap.classToCaseClassMap` (`ClassToCaseFlagMap.scala:11-130`) | `Map[Class[?], Boolean]` for every type reachable from `T` | `decode` (`readDocument`) |
| Constructor | `CaseClassFactory.getInstance` (`CaseClassFactory.scala:12-190`) | Calls the primary constructor from a `Map[String, Any]`, applying defaults, `Option`, enum and nested handling | end of `decode` |
| Subtype metadata | `CaseClassMapper.caseClassSubtypes` (`CaseClassMapper.scala:47-48`, `:246-277`) | `List[SubtypeDiscriminator(simpleName, fullName, annotated, runtimeClass)]` | runtime discriminator resolution |

### 2.3 Encoding a case class

`encode` (`CaseClassCodecGenerator.scala:192-224`):

1. A `null` root throws `BsonInvalidOperationException` (`:193-196`).
2. `writeStartDocument`; if the codec is a sealed subtype codec (`writeDiscriminator = true`) the
   discriminator is written first (`:208`).
3. `CaseClassBsonWriter.writeCaseClassData` writes each field (`CaseClassBsonWriter.scala:40-148`).
   The dispatch is a **compile-time match on the declared field type**:

   | Declared type | Write | Line |
   |---|---|---|
   | `String` | `writeString` | `:51-54` |
   | `Int`, `Byte`, `Short`, `Char` | `writeInt32` (`Char` as code point) | `:55-70` |
   | `Long` | `writeInt64` | `:63-64` |
   | `Double`, `Float` | `writeDouble` (`Float` widened) | `:57-60` |
   | `Boolean` | `writeBoolean` | `:61-62` |
   | `java.util.UUID` | `writeString(uuid.toString)` | `:71-72` |
   | `Option[t]` | `Some` → `writeOptionField(t)`; `None` → `writeNull` iff `NoneHandling.Encode`, else omitted | `:73-81` |
   | `Map[String, t]` | embedded document, each value via `writeOptionField(t)` | `:82-92` |
   | `Iterable[t]` | array, each element via `writeOptionField(t)` | `:93-102` |
   | sealed type | `registry.get(declaredClass).encode` | `:116-132` |
   | anything else | `registry.get(value.getClass).encode` | `:133-145` |

   `writeOptionField` (`:153-219`) — used for `Option` contents, map values and collection
   elements — has its **own, smaller** table: `String, Int, Double, Boolean, Long, Byte, Short,
   Char`, `Float` (added in TASK-004; since TASK-006 it first asks the registry, once per generated
   codec, for a primitive-`float` codec and uses it if present, as v1.0.1 did; otherwise it writes
   the same widening as the direct field), then
   `registry.get(classTag.runtimeClass)`. It has no `UUID`, no `Option`, and no nested
   `Map`/`Iterable` case; those go to the registry, so nested collections are written by the
   driver's collection codecs. This asymmetry is the root cause of findings F-02 and F-03, and was
   the root cause of F-01 (fixed), in [TECHNICAL_AUDIT.md](TECHNICAL_AUDIT.md).
4. Non-case values whose class is not in the discriminator map fall back to
   `getCodec(clazz)` (`CaseClassCodecGenerator.scala:218-221`).

### 2.4 Decoding a case class

`decode` (`CaseClassCodecGenerator.scala:226-248`) is **table-driven at runtime**:

1. Look up the root's field table by **simple class name** (`:229-230`).
2. For each BSON field: the configured discriminator field is skipped (`:238`); a field not in
   the table is skipped (`:241`) — this is the "unknown fields are ignored" behavior; otherwise
   `readValue` decodes it into a `mutable.Map[String, Any]` (`:243-244`).
3. `readValue` (`:293-341`) dispatches on **(current `BsonType`, expected erased class)**:
   `DOCUMENT` → `readDocument`; `ARRAY` → `readArray`; `NULL` → `null` for every target type;
   fast paths for Int32/Int64/Double/Boolean/String and narrowed Byte/Short/Char/Float; `STRING`
   into `UUID` → `UUID.fromString`; everything else → `registry.get(boxedClass).decode`.
4. `readArray` (`:344-365`) builds a `ListBuffer` and returns `Set` if the target is a `Set`,
   `Vector` if a `Vector`, otherwise `List`.
5. `readDocument` delegates to the registry for case/sealed classes (and for any type without type
   arguments); otherwise it decodes a `Map[String, Any]`, reading **every entry with the map's own
   value-type list** (`typeArgs.head` / `typeArgs.tail`, taken once before the loop). Until TASK-003
   it resolved each entry by `fieldTypeArgs.getOrElse(entryName, typeArgs)`, i.e. it consulted the
   enclosing case class's field table by the map key (F-04, fixed). The root's field table is now
   used only in `decode` itself, for the root's own fields; it is no longer passed to
   `readValue`/`readArray`/`readDocument`.
6. `CaseClassFactory.getInstance` (`CaseClassFactory.scala:12-190`) builds the instance:
   `Option` fields map absent/`null` to `None` and never consult a default (`:59-65`); nested
   case classes and other fields use the constructor default when the key is absent, or throw
   `RuntimeException("Missing field: …")` / `("Field: … not found")`; values are cast with
   `asInstanceOf`, so a BSON `null` in a non-`Option` primitive field becomes `0`/`false`.

Default values are read from the companion's `$lessinit$greater$default$N` methods
(`CaseClassFactory.scala:208-237`), so they are evaluated per decode, not cached.

### 2.5 Sealed hierarchies

* **Encode** (`SealedTraitCodecGenerator.scala:107-144`): resolve the discriminator from the
  runtime class, get the subtype codec from the registry, encode the value **into a temporary
  `BsonDocument`**, then write the discriminator followed by every temp entry except the
  discriminator via `BsonValueCodec`. Every sealed encode therefore encodes twice.
* **Decode** (`:146-184`): mark the reader, scan for the discriminator field (must be a BSON
  string — `readString`), reset, look the class up, delegate to the subtype codec, which skips
  the discriminator field by name. Missing or unknown discriminators raise
  `BsonInvalidOperationException` listing the known values.
* **Discriminator values** are resolved **at runtime** from compile-time metadata by
  `DiscriminatorResolver.discriminatorOf` (`DiscriminatorResolver.scala:24-30`):
  `@BsonDiscriminator` value, else `SimpleName` / `FullyQualifiedName` / `Custom(mapping)`
  (unmapped subtypes fall back to the simple name). `discriminatorMap` (`:44-74`) rejects empty
  and colliding values while the codec is constructed; the macro rejects duplicate default
  values at compile time (`CaseClassMapper.scala:176-211`).
* Subtype codecs registered by `registerSealed` write the discriminator themselves
  (`SealedCodecProviderMacro.scala:216`), so `Updates.set(field, subtypeValue)` stays decodable.

### 2.6 Enums

Scala 3 enums are **not derived**. They need an explicit provider:
`EnumValueCodecProvider.forStringEnum[E]` (name via `toString`/`valueOf`),
`forOrdinalEnum[E]` (ordinal, with an int "code" reflection fallback), or
`EnumValueCodecProvider[E, V](toValue, fromValue)` (`EnumValueCodecProvider.scala:26-106`).
`CodecProviderMacro` refuses an enum with a diagnostic pointing at these
(`CodecProviderMacro.scala:131-134`). `EnumCodecGenerator` uses Java reflection
(`getClass.getMethod`) for the custom-field variants. `@BsonEnum` is only read by
`CaseClassFactory` and has no effect on the codec path (F-07).

## 3. Codec registration and resolution

`RegistryBuilder` is an opaque type over an immutable `State(base, config, providers, codecs,
cachedRegistry)` (`RegistryBuilder.scala:88-113`). `build` composes
(`RegistryBuilder.scala:143-152`):

```
fromRegistries(base, fromCodecs(explicit codecs…), fromProviders(derived providers…))
```

Consequences, all **implicit** (no dedicated documentation):

* **Precedence is base → explicit codecs → derived providers.** A `withCodec` cannot override a
  codec the base registry already supplies for the same class. A user codec does beat derivation
  for the same case class (tested: `CustomCodecCompatibilitySpec`, `SupportedTypeContractSpec`
  "A field whose type has a user-supplied codec").
* **Config is captured at `register` time** (`RegistryBuilder.scala:290-293`): `configure` /
  `ignoreNone` after a `register` does not change the already-registered provider.
* `register` builds a temporary registry (`getOrBuildRegistry`, `:136-141`) that is passed to the
  macro but marked `@unused` there (`CodecProviderMacro.scala:114`, `SealedCodecProviderMacro.scala:89`).
  Nested lookups always use the registry the driver passes to `CodecProvider.get`, so all
  providers of one built registry resolve each other — this is what makes mutual recursion work.
* Inside each generated codec, nested lookups go through a per-codec `CachedCodecRegistry`
  (`CaseClassCodecGenerator.scala:162-187`) over `fromRegistries(registry, fromCodecs(this))`.
  `CachedCodecRegistry` (`CachedCodecRegistry.scala:23-44`) caches `get(Class)` in a
  `ConcurrentHashMap`; `get(Class, CodecRegistry)` bypasses the cache.
* `from(base)` / `newBuilder` take a `using CodecConfig` with a default, so a `given CodecConfig`
  in scope is honoured (`RegistryBuilder.scala:130`, `:570`).

## 4. Custom codecs and generated codecs

A field whose declared type is not in the writer's table is encoded with
`registry.get(value.getClass)` and decoded with `registry.get(boxedClass)`. This "registry
fallback" is the single extension point; it is how `ObjectId`, `java.time.*`, `Decimal128`,
`Array[Byte]`, enums and user codecs participate. It is also why an unsupported field type
compiles and fails on first encode (`docs/internal/SUPPORTED_TYPES_AUDIT.md`, "Known diagnostic
defects" 3).

`BsonCodec[T]` (`BsonCodec.scala:19-97`) is a thin wrapper with `toCodec`, `fromCodec`, `imap`.
`BsonCodec.derived` passes an **empty** registry, so a model with any registry-resolved field
(ObjectId, nested case class, `Instant`) fails at encode (F-10, probe-verified).

## 5. Options, nulls, missing fields, defaults

| Situation | Encode | Decode | Where |
|---|---|---|---|
| `Some(v)` | value | — | `CaseClassBsonWriter.scala:73-79` |
| `None`, `NoneHandling.Encode` (default) | explicit BSON `null` | — | `:80`, `CodecConfig.scala:25` |
| `None`, `NoneHandling.Ignore` | field omitted | — | `:80` |
| `Option` field absent or `null` | — | `None` (constructor default **not** consulted) | `CaseClassFactory.scala:59-65` |
| Non-`Option` field absent, default exists | — | default | `CaseClassFactory.scala:149-162` |
| Non-`Option` field absent, no default | — | `RuntimeException("Missing field: x")` | `:164-178` |
| Non-`Option` field explicitly `null` | — | `null` for reference types, `0`/`false` for primitives (default not applied) | `CaseClassCodecGenerator.scala:305-307` + cast; tested in `ModelEvolutionCompatibilitySpec` |
| `@BsonIgnore` field | never written | never read; default always applied | `CaseClassBsonWriter.scala:38`, `CaseClassCodecGenerator.scala:107-121` |
| `null` reference field value | `String` → driver `IllegalArgumentException("value can not be null")` without field name; others → registry codec behavior | — | probe `null-string-encode` |

## 6. Persisted field names

The persisted name of a constructor parameter is: `_id` if annotated `@BsonId`; else the
`@BsonProperty` value; else the Scala parameter name. This rule is implemented **three times**:

| Consumer | Implementation | `@BsonId` | `@BsonProperty(key = …)` named form |
|---|---|---|---|
| Codecs (writer, field table, factory) | `AnnotationName.findAnnotationValue` (`AnnotationName.scala:76-109`) | ✓ | macro crash: `MatchError` (`:95`) |
| `MongoPath.of` | `MongoPath.annotationName` (`MongoPath.scala:151-158`) | ✓ | compile error (`errorAndAbort`) |
| `MongoFieldMapper` | `AnnotationName.extractAnnotationMap` (`AnnotationName.scala:28-47`) | ✗ (returns Scala name) | compile error |

See finding A-01 / F-08 in [TECHNICAL_AUDIT.md](TECHNICAL_AUDIT.md).

## 7. Errors and unsupported types

* **Compile time:** shape errors are reported with `report.errorAndAbort` and a "Suggestions"
  block naming the model, field and type. These messages are frozen by
  `DiagnosticContractSpec`, `UnsupportedFieldTypeSpec`, `NegativeTestSpec` and others using
  `scala.compiletime.testing.typeCheckErrors`.
* **Runtime:** mixed exception types — `BsonInvalidOperationException` (null root, sealed
  decode), `IllegalArgumentException` ("No codec found for type: …", discriminator resolution),
  plain `RuntimeException` (missing field, cast failure, enum decode),
  `CodecConfigurationException` from the driver when unwrapped. There is no library exception
  hierarchy and no structured (machine-readable) error payload; the field path of a failure is
  included only for top-level missing/cast errors.

## 8. Testing utilities

`CodecTestKit[T]` (`CodecTestKit.scala:43-112`) is public and takes **any** `org.bson.codecs.Codec[T]`:
`encode`, `decode`, `assertBson` (compares `BsonDocument` equality — order-insensitive,
BSON-type-sensitive), `assertDecode`, `assertRoundTrip`. A further ~20 helpers are
`private[mbannour]` (`roundTrip`, `deepDiff`, `diff`, `bsonEquivalent`, `bsonDeepContains`,
`codecSymmetryProperty`, …, `CodecTestKit.scala:127-663`) and are used only by this repository's
tests. Golden JSON fixtures live in `src/test/resources/golden/` and are checked by
`GoldenBsonStructureSpec` / `GoldenResourcesSpec`; the compatibility specs under
`src/test/scala/.../compatibility/` freeze representations with hand-written `BsonDocument`s.

## 9. Field paths

* `MongoPath.of[T](_.a.b)` (`MongoPath.scala:82-180`) walks the selector lambda's `Select` chain
  at compile time and maps each constructor parameter to its persisted name; `.?` and `.each`
  are transparent hops. It returns a `String`; there are no typed filters or updates on `main`.
  It does not reject paths to `@BsonIgnore` fields.
* `MongoFieldMapper` (`MongoFieldMapper.scala:11-64`) derives a flat `Map[scalaPath, mongoPath]`
  with `Mirror`; it caches results in a global `TrieMap` keyed by the **simple** type label
  (`:12-20`). It is public, undocumented, and diverges from the codec (F-08).

## 10. Performance-relevant implementation choices

| Choice | Where | Effect |
|---|---|---|
| Straight-line generated writer, no reflection | `CaseClassBsonWriter.scala` | Encoding of case-class fields is direct |
| Runtime decode via `Map[String, Any]` + boxing + casts | `CaseClassCodecGenerator.scala:231-247`, `CaseClassFactory` | One mutable map, one immutable copy, boxed primitives per decoded document; the "avoid boxing" comment at `:262-266` does not hold because values are stored in `Map[String, Any]` |
| Sealed encode via temporary `BsonDocument` | `SealedTraitCodecGenerator.scala:132-141` | Every sealed value is encoded twice and the intermediate tree allocated |
| Sealed decode via mark/reset scan | `:148-159` | Two passes over the discriminator prefix |
| Per-codec `CachedCodecRegistry` | `CaseClassCodecGenerator.scala:179` | Avoids repeated provider lookups |
| New codec instance per `CodecProvider.get` | `CodecProviderMacro.scala:172-174` | Mitigated by the driver's own per-class cache |
| Reflection in enum custom-field lookup | `EnumCodecGenerator` | `getMethod`/`invoke` per value |

No benchmark result is recorded in the repository; `docs/BENCHMARKS.md` describes how to run
JMH, and this audit did not run benchmarks (see [BUILD_BASELINE.md](BUILD_BASELINE.md)).
