# Capability matrix

> **Audited revision:** `43aeb95a288c4bec11fd7ef8ed17cfab6f13d0ac` (tag `v1.0.1`), 2026-12-06.
>
> Status is assigned from source and tests, never from README or ROADMAP claims alone.
> `IMPLEMENTED` = implemented and covered by repository tests for the stated scope.
> `PARTIALLY_IMPLEMENTED` = works for part of the shape space, or works but lacks tests, or has a
> confirmed defect. `PLANNED` = appears in `ROADMAP.md` with no code on `main`.
> `NOT_IMPLEMENTED` = no code and no plan. `UNKNOWN` = not verifiable from the repository.
>
> Test paths are abbreviated: `unit/` = `src/test/scala/io/github/mbannour/`,
> `compat/` = `unit/mongo/codecs/compatibility/`, `it/` = `integration/src/test/scala/io/github/mbannour/`.
> Main paths are under `src/main/scala/io/github/mbannour/`. Finding IDs refer to
> [TECHNICAL_AUDIT.md](TECHNICAL_AUDIT.md).

| Capability | Status | Source | Tests | Notes |
|---|---|---|---|---|
| Primitive types (`String, Int, Long, Double, Float, Boolean, Byte, Short, Char`) as direct fields | IMPLEMENTED | `bson/macros/CaseClassBsonWriter.scala:51-70`; `mongo/codecs/CaseClassCodecGenerator.scala:309-327` | `unit/mongo/codecs/SupportedTypeContractSpec.scala`, `compat/ScalarTypeCompatibilitySpec.scala` | `Char`→Int32 code point, `Float`→Double, `Byte`/`Short`→Int32 |
| Primitives inside `Option` / collections / map values | PARTIALLY_IMPLEMENTED | `CaseClassBsonWriter.scala:153-219` | `compat/OptionCompatibilitySpec.scala`, `compat/CollectionCompatibilitySpec.scala` (String/Int) | `Float` failed on encode (F-01, fixed in TASK-004, uncommitted; tested by `regression/BsonPositionMatrixSpec` and `regression/FloatContainerSpec`); others probed OK |
| MongoDB-specific BSON types (`ObjectId`, `Decimal128` via `java.math.BigDecimal`, `Array[Byte]`→Binary, `java.util.Date`, JSR-310 via `Jsr310CodecProvider`) | IMPLEMENTED (by delegation) | registry fallback `CaseClassBsonWriter.scala:133-145`, `CaseClassCodecGenerator.scala:337-341` | `SupportedTypeContractSpec` (ObjectId, `Array[Byte]`, `java.math.BigDecimal` encode), `compat/BsonIdCompatibilitySpec.scala` | The library writes none of these itself; correctness is the driver codec's. Decode of `BigDecimal`/`Array[Byte]`/`Instant` only probe-verified |
| `java.util.UUID` | PARTIALLY_IMPLEMENTED | `CaseClassBsonWriter.scala:71-72`; `CaseClassCodecGenerator.scala:330-335` | `SupportedTypeContractSpec` ("ObjectId and UUID") | Direct field → string; `Option`/collection → registry codec, fails with default registry (F-02) |
| `scala.math.BigDecimal`, `BigInt` | NOT_IMPLEMENTED | — | `SupportedTypeContractSpec` ("derive but fail on encode") | Compiles, fails on encode; documented in README |
| Case classes | IMPLEMENTED | `mongo/codecs/CaseClassCodecGenerator.scala`, `bson/macros/CaseClassFactory.scala` | `unit/mongo/codecs/CaseClassCodecGeneratorSpec.scala`, `compat/UserCompatibilitySpec.scala`, `PropertyBasedCodecSpec.scala`, `it/mongo/codecs/CodecProviderIntegrationSpec.scala` | |
| Nested case classes | IMPLEMENTED | registry delegation `CaseClassCodecGenerator.scala:375` | `compat/NestedCaseClassCompatibilitySpec.scala` | Nested types must be registered. Same simple name as root breaks decode (F-06) |
| Collections (`List`, `Seq`, `Vector`, `Set`) | IMPLEMENTED | `CaseClassBsonWriter.scala:93-102`; `CaseClassCodecGenerator.scala:344-365` | `compat/CollectionCompatibilitySpec.scala`, `SupportedTypeContractSpec` | `Set` order not preserved |
| `IndexedSeq[T]`, `collection.IndexedSeq[T]` | IMPLEMENTED (1.1.0, unreleased) | `regression/IndexedSeqDecodingSpec`, position matrix | ADR-004 | Decodes as `Vector` (F-11 fixed for these two declared types) |
| Other `Iterable`s (`ArraySeq`, `LazyList`, `Queue`, mutable, sorted) | PARTIALLY_IMPLEMENTED | same | none | Encode OK, decode fails (F-11; unsupported in 1.x) |
| `Array[T]`, `T ≠ Byte` | NOT_IMPLEMENTED | — | `SupportedTypeContractSpec` ("derive but fail on encode") | |
| Maps (`Map[String, V]`) | PARTIALLY_IMPLEMENTED | `CaseClassBsonWriter.scala:82-92`; `CaseClassCodecGenerator.scala:368-394` | `compat/CollectionCompatibilitySpec.scala` | Keys colliding with sibling field names decoded wrongly (F-04, fixed in TASK-003, uncommitted); `Option` values fail (F-03) |
| Non-`String` map keys | NOT_IMPLEMENTED (rejected) | `bson/macros/CaseClassFieldMapper.scala:63-71` | `SupportedTypeContractSpec` ("fail to compile") | Deliberate compile error |
| `Option` as collection element / map value | PARTIALLY_IMPLEMENTED (reader in 1.1.0, unreleased; writer pending) | `CaseClassCodecGenerator.readOptionalElement`; `CaseClassFieldMapper.flattenTypeArgs` | `regression/OptionElementDecodingSpec`, `OptionElementIntegrationSpec` | ADR-003 (F-03): `null` ↔ `None`; encode still fails |
| Optional fields | IMPLEMENTED | `CaseClassBsonWriter.scala:73-81`; `CaseClassFactory.scala:59-65` | `compat/OptionCompatibilitySpec.scala`, `GivenCodecConfigSpec.scala`, `CodecConfigSpec.scala` | `NoneHandling.Encode` (null, default) / `Ignore` (omit). `Option` inside collections fails (F-03) |
| Missing fields | IMPLEMENTED | `CaseClassFactory.scala:59-65`, `:149-180` | `compat/SchemaEvolutionCompatibilitySpec.scala`, `compat/ModelEvolutionCompatibilitySpec.scala` | Option → `None`; default → default; otherwise error naming the field |
| Null handling | IMPLEMENTED (semantics frozen, arguably surprising) | `CaseClassCodecGenerator.scala:305-307` | `compat/ModelEvolutionCompatibilitySpec.scala` ("explicit stored null…") | Explicit null → `None` for Option, `null`/`0` otherwise, default not applied |
| Default constructor values | PARTIALLY_IMPLEMENTED | `CaseClassFactory.scala:208-237` | `compat/ConstructorDefaultCompatibilitySpec.scala`, `ModelEvolutionCompatibilitySpec` | Applied when absent; ignored for `Option` fields with non-`None` default (F-12) |
| Sealed traits / classes | IMPLEMENTED | `mongo/codecs/SealedTraitCodecGenerator.scala`, `SealedCodecProviderMacro.scala`, `DiscriminatorResolver.scala` | `SealedTraitCodecSpec.scala`, `compat/SealedTraitCompatibilitySpec.scala`, `PropertyBasedAdtSpec.scala`, `it/mongo/codecs/SealedTraitIntegrationSpec.scala` | Case-class subtypes only; multi-level hierarchies flatten |
| Scala 3 enums | IMPLEMENTED (explicit provider) | `mongo/codecs/EnumValueCodecProvider.scala`, `bson/macros/EnumCodecGenerator.scala` | `EnumValueCodecProviderSpec.scala`, `NestedEnumSpec.scala`, `it/mongo/codecs/EnumIntegrationSpec.scala` | String or ordinal; not derived automatically |
| `@BsonEnum(nameField)` | PARTIALLY_IMPLEMENTED | `CaseClassFactory.scala:90-146` | `unit/bson/macros/CaseClassFactorySpec.scala` (synthetic map only) | No effect on the codec path (F-07) |
| Recursive models | IMPLEMENTED | registry-mediated lazy lookup | `compat/RecursiveCompatibilitySpec.scala` | Through `Option`/`List`, mutual and sealed recursion; unwrapped self-reference unsupported |
| Generic models (`Box[T]`) | NOT_IMPLEMENTED (rejected) | `bson/macros/ClassToCaseFlagMap.scala:62-74` | `SupportedTypeContractSpec` ("A generic case class") | Controlled compile error |
| Custom codecs | IMPLEMENTED | registry fallback; `RegistryBuilder.withCodec(s)/withProvider(s)` | `compat/CustomCodecCompatibilitySpec.scala`, `RegistryBuilderEnhancementsSpec.scala`, `it/mongo/codecs/RegistryBuilderIntegrationSpec.scala` | Precedence base → codecs → providers is implicit (A-07) |
| Field annotations (`@BsonProperty`, `@BsonId`, `@BsonIgnore`, `@BsonDiscriminator`) | IMPLEMENTED | `bson/macros/AnnotationName.scala`, `CaseClassMapper.scala` | `compat/BsonPropertyCompatibilitySpec.scala`, `BsonIdCompatibilitySpec.scala`, `BsonIgnoreCompatibilitySpec.scala`, `AnnotationCompositionCompatibilitySpec.scala`, `DiscriminatorValueCompatibilitySpec.scala`, `BsonIdValidationSpec.scala`, `BsonIgnoreValidationSpec.scala` | Named-argument `@BsonProperty(key = …)` crashes the macro (F-09) |
| Field naming policies (snake_case etc.) | NOT_IMPLEMENTED | — | — | Only per-field `@BsonProperty` |
| Discriminator handling | IMPLEMENTED | `DiscriminatorResolver.scala`, `CodecConfig.scala` (`discriminatorField`, `DiscriminatorStrategy`) | `DiscriminatorStrategySpec.scala`, `DuplicateDiscriminatorSpec.scala`, `EmptyDiscriminatorSpec.scala`, `BsonDiscriminatorSpec.scala` | `SimpleName` / `FullyQualifiedName` / `Custom`; annotation outranks strategy |
| Unknown fields | IMPLEMENTED (ignored) | `CaseClassCodecGenerator.scala:241` | `compat/SchemaEvolutionCompatibilitySpec.scala` | No strict mode (`UnknownFieldStrategy` is only on the roadmap) |
| Schema evolution | PARTIALLY_IMPLEMENTED | behavior of the above | `compat/ModelEvolutionCompatibilitySpec.scala` (37 test cases) | Behavior is frozen by tests; no migration helpers, no versioning |
| Typed field paths | IMPLEMENTED | `fields/MongoPath.scala` | `unit/fields/MongoPathSpec.scala`, `BsonIdPathSpec.scala`, `it/fields/MongoPathIntegrationSpec.scala` | Returns `String`; does not reject `@BsonIgnore` fields |
| Field-name map (`MongoFieldMapper`) | PARTIALLY_IMPLEMENTED | `fields/MongoFieldMapper.scala` | `unit/fields/FieldNameMongoFieldResolverSpec.scala` | Ignores `@BsonId`, cache collisions (F-08); undocumented |
| Typed filters | PLANNED | — (prior attempt on branch `reposition-post-driver-5.7`, commit `ede6afd`, not on `main`) | — | `ROADMAP.md` v1.1 |
| Typed updates | PLANNED | — (same branch) | — | `ROADMAP.md` v1.1 |
| Typed projections / sorts / indexes | PLANNED | — | — | `ROADMAP.md` v1.3 |
| Codec testing | IMPLEMENTED | `mongo/codecs/CodecTestKit.scala:43-114` | `CodecTestKitApiSpec.scala`, `CodecTestKitSpec.scala`, `it/mongo/codecs/CodecTestKitIntegrationSpec.scala` | Public part: 5 methods; richer helpers are `private[mbannour]` |
| Independent codec verification (arbitrary `Codec[T]`) | PARTIALLY_IMPLEMENTED | `CodecTestKit.apply(codec: Codec[T])` | `CodecTestKitApiSpec.scala` | Accepts any codec; no structured report, no fixture format, no field-order check, no non-document roots |
| Property-based codec laws | PARTIALLY_IMPLEMENTED (test-internal) | `CodecTestKit.codecSymmetryProperty` (`private[mbannour]`) | `PropertyBasedCodecSpec.scala`, `PropertyBasedAdtSpec.scala`, `CodecPropertySpec.scala` | Not offered to users; `CodecLaws` is on the roadmap (v1.2) |
| Golden BSON fixtures | IMPLEMENTED (test-internal) | `src/test/resources/golden/*.json` | `GoldenBsonStructureSpec.scala`, `GoldenResourcesSpec.scala`, `compat/*` | Fixtures are repository-internal, not a published format |
| BSON schema generation (MongoDB `$jsonSchema`) | NOT_IMPLEMENTED | — | — | |
| Schema snapshots / compatibility checks | NOT_IMPLEMENTED | — | — | Compatibility is asserted by hand-written specs only |
| Historical document compatibility | PARTIALLY_IMPLEMENTED (test-internal) | — | `compat/ModelEvolutionCompatibilitySpec.scala`, `BsonPropertyCompatibilitySpec` | Library's own guarantees are frozen; users get no tooling for their models beyond `CodecTestKit.assertDecode` |
| Structured / machine-readable diagnostics | NOT_IMPLEMENTED | — | `DiagnosticContractSpec.scala` freezes human-readable text | |
| CLI / sbt plugin / CI integrations | NOT_IMPLEMENTED | — | — | |
| AI agent integration (`AGENTS.md`, `llms.txt`, Skills) | NOT_IMPLEMENTED before this audit | `AGENTS.md`/`CLAUDE.md` added by this audit | — | See [AI_READINESS.md](AI_READINESS.md) |
| Effect-system integrations | NOT_IMPLEMENTED (by design) | — | — | `ROADMAP.md` "What we are not building" |
| Benchmarks | IMPLEMENTED (no published results) | `benchmarks/src/main/scala/io/github/mbannour/bench/CodecRoundTripBench.scala` | CI compiles only | 5 round-trip benchmarks; no recorded numbers |
