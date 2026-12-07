# Behaviors to check before writing or migrating data

Measured on the published **1.0.1** and **1.0.2** artifacts (driver 5.15.0). Rows marked *1.0.2*
describe changes released in 1.0.2. Do not rely on them with 1.0.1.

## UUID

| Position | Stored as | Default registry (`MongoClient.DEFAULT_CODEC_REGISTRY`) |
|---|---|---|
| direct `u: UUID` | string (written by derivation; registry codecs and UUID representation settings do not change it) | works |
| `Option[UUID]`, `List`/`Vector`/`Set[UUID]`, `Map[String, UUID]` | the registry's UUID codec: Binary subtype 4 (`STANDARD`) or 3 (`JAVA_LEGACY`) | fails: `IllegalArgumentException: No codec found for type: java.util.UUID` ← `The uuidRepresentation has not been specified, so the UUID cannot be encoded.` |

- Configure a representation only after checking existing data:
  `CodecRegistries.withUuidRepresentation(base, UuidRepresentation.STANDARD)`.
- Reading accepts a canonical string and Binary subtype 4 everywhere.
- `Filters.eq("u", uuid)` never matches a string-stored direct field; use `uuid.toString`.

## `Option`, defaults and `null`

- A missing field or `null` reads as `None` for every `Option` field, **even with a default such as
  `= Some(x)`**.
- A non-`Option` field with a default gets it when the field is absent, not when it is `null`.
  `null` reads as `0` for numbers and Scala `null` for references.
- A missing field without a default fails: `RuntimeException: Missing field: <name>`.
- `encodeNone` (default) writes `null`; `ignoreNone` omits. Pick what existing documents use.
- A `null` `String` value fails on encode: `IllegalArgumentException: value can not be null`.

## `Float` inside `Option`, collections and `Map` values

- 1.0.1: fails on encode, `No codec found for type: float`, unless the registry has a codec for
  the **primitive** `float` class (`getEncoderClass = classOf[Float]`), which then writes it. A
  primitive-`float` codec that writes `writeDouble(v.toDouble)` produces the same documents as
  1.0.2.
- *1.0.2*: BSON double (the binary widening, `0.1f` → `0.10000000149011612`) when the registry
  reports no primitive-`float` codec. A registered primitive-`float` codec is still used, and a
  provider that throws during that lookup still fails the write, both as in 1.0.1.
- The change is in macro-generated code: it applies only to models compiled against the new
  version. Recompile; a dependency compiled against 1.0.1 keeps 1.0.1 behavior.
- A codec for `java.lang.Float` affects only nested collections (`Option[List[Float]]`) and
  decoding.
- A direct `Float` field is always a double.

## Collections

- Round-trip: immutable `List`, `Seq`, `Vector`, `Set`, `Iterable`, `Map[String, V]`.
- Encode but fail on decode (`Error casting field …`): `ArraySeq`, `LazyList`, `Queue`, sorted/other
  sets, `TreeMap`/`ListMap`/`SortedMap`, mutable collections; also `IndexedSeq` in 1.0.2
  (unreleased 1.1.0 decodes `IndexedSeq` into a `Vector`).
- Fail on encode: `mutable.Map`, `Array[T]` except `Array[Byte]`, `java.util.List`, and `Option`
  elements (`List[Option[T]]`, `Map[String, Option[T]]`: `No codec found for sealed trait:
  scala.Option`). Reading them: 1.0.2 yields raw, ill-typed elements; unreleased 1.1.0 decodes
  `null` → `None` and values → `Some` (reader only, still no encode).
- `Map` keys must be `String` (compile error otherwise).
- 1.0.1: a map value whose key equals a sibling field's name is decoded with that field's type
  (`readString can only be called when CurrentBSONType is STRING, …`). Fixed in 1.0.2.

## Enums and discriminators

- Enum fields need `EnumValueCodecProvider` in the base registry; otherwise
  `No codec found for sealed trait: <Enum>`.
- `@BsonEnum(nameField = …)` does not change the stored value. Only the provider does.
- `forOrdinalEnum`: ordinals shift when cases are inserted or reordered. When decoding a number
  that is not a valid ordinal, it falls back to a case whose `code` member equals it.
- Sealed discriminator: `_type`, simple class name, unless configured or annotated. The driver's own
  `Macros` use `_t`.

## Registry and codecs

- A nested case class that is not registered fails on the first encode, not when the registry is
  built: `No codec found for type: <Nested>`.
- A sealed-trait field needs `registerSealed[Trait]`; `register[Trait]` is a compile error.
- `withCodec` is shadowed by a codec the base registry already has for the same class; put the
  codec in front of the base.
- `BsonCodec.derived` resolves nothing from a registry (`ObjectId`, `Instant`, enums, nested
  classes and a `UUID` inside `Option`/collections/maps fail). Use `RegistryBuilder`.

## Other limits

- `Byte`/`Short`/`Char` truncate out-of-range stored Int32 values on read in 1.0.2 (`300` → `44`);
  unreleased 1.1.0 rejects them with `BsonInvalidOperationException`. `Char` is stored as Int32.
- `scala.math.BigDecimal`, `BigInt`, `Either` have no codec (runtime failure); use
  `java.math.BigDecimal`.
- Not supported: generic case classes, case objects as sealed subtypes, tuples (compile error),
  case classes declared inside methods (compile error).
- A model containing a nested type with the same simple name as itself fails to decode.
- `@BsonProperty` must be positional: `@BsonProperty("n")`.
