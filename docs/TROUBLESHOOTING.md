# Troubleshooting

Integration failures and the exact messages they produce. Every message below was reproduced
against the published **1.0.1** and **1.0.2** artifacts (JDK 21, Scala 3.3.9,
driver 5.15.0). Where the two differ, both are given. Class names in messages are shortened to
`…Model`.

Fixes listed here do not change what is already stored, unless the entry explicitly says so. When a fix
*would* change the stored representation, that is stated, because documents already in the
collection keep their old shape.

For questions rather than errors, see [FAQ.md](FAQ.md). For the stored shape of every type, see
[BSON_TYPE_MAPPING.md](BSON_TYPE_MAPPING.md).

---

## Reading the two kinds of "no codec" message

| Message | Where it comes from | Meaning |
|---|---|---|
| `CodecConfigurationException: Can't find a codec for CodecCacheKey{clazz=class …Model, types=null}.` | the driver's registry, from `registry.get(classOf[Model])` or a collection operation | the **model itself** is not in the registry |
| `IllegalArgumentException: No codec found for type: …Field` (cause: `CodecConfigurationException …`) | a derived codec, while encoding a **field** | the registry has no codec for a field's type, or that codec refused the value; read the cause |
| `IllegalArgumentException: No codec found for sealed trait: …Type` | the same, for a field whose type is a sealed trait, a Scala 3 `enum`, `Option`, or a `List` | as above; the wording says "sealed trait" for any sealed type |

A derived codec looks field codecs up **when it encodes**, not when the registry is built. A
missing registration for a field type therefore builds fine and fails on the first write. Test
every model with `CodecTestKit` (see [README § Testing codecs](../README.md#testing-codecs-with-codectestkit))
so this happens in a unit test, not in production.

---

## Registration

### The model is not registered

```
org.bson.codecs.configuration.CodecConfigurationException: Can't find a codec for CodecCacheKey{clazz=class …Plain, types=null}.
```

Register it on the builder whose registry the collection uses, and make sure the collection uses
that registry (`database.withCodecRegistry(registry)` or `collection.withCodecRegistry(registry)`):

```scala
val registry = RegistryBuilder.from(MongoClient.DEFAULT_CODEC_REGISTRY).register[Plain].build
```

### A nested case class is not registered

`register[Outer]` alone builds a registry; the first encode of `Outer(Inner(1))` fails:

```
java.lang.IllegalArgumentException: No codec found for type: …Inner
  <- CodecConfigurationException: Can't find a codec for CodecCacheKey{clazz=class …Inner, types=null}.
```

Register every case class that appears as a field type, at any depth:

```scala
RegistryBuilder.from(MongoClient.DEFAULT_CODEC_REGISTRY).registerAll[(Inner, Outer)].build
```

### A sealed trait field

A field typed as a sealed trait, with only the containing model registered:

```
java.lang.IllegalArgumentException: No codec found for sealed trait: …Animal
```

Register the hierarchy with `registerSealed`, which also registers every concrete subtype.
`register[Animal]` is a compile error: `MongoScala3Codec cannot derive a codec for 'Animal': it is a
sealed trait, not a case class.`

```scala
RegistryBuilder.from(MongoClient.DEFAULT_CODEC_REGISTRY).registerSealed[Animal].register[Pet].build
// {"animal": {"_type": "Dog", "name": "Rex"}}
```

### A Scala 3 enum field

Without an enum provider in the registry:

```
java.lang.IllegalArgumentException: No codec found for sealed trait: …Level
```

Add a provider to the **base** registry. Choose the mode deliberately: it is the stored
representation.

```scala
import org.bson.codecs.configuration.CodecRegistries.{fromProviders, fromRegistries}

val base = fromRegistries(MongoClient.DEFAULT_CODEC_REGISTRY, fromProviders(EnumValueCodecProvider.forStringEnum[Level]))
val registry = RegistryBuilder.from(base).register[WithEnum].build // {"level": "Hi"}
```

`forOrdinalEnum` stores positions, which change meaning when cases are inserted or reordered. See
[README § Scala 3 enums](../README.md#scala-3-enums). `@BsonEnum(nameField = …)` does not change the
stored value; only the provider does ([ENUM_SUPPORT.md](ENUM_SUPPORT.md#using-bsonenum-annotation)).

---

## Registry precedence

**Symptom:** a codec you added is not used, or a type the driver handles refuses to encode even
though you supplied a codec for it.

`build` consults, in order: the base registry, then `withCodec` codecs, then providers and derived
codecs in call order. The first match wins. A `withCodec` codec for a class the base already
handles (`UUID`, `java.lang.Float`, `Instant`, …) is shadowed. Example: a custom `Codec[UUID]` added
with `withCodec`, then a `List[UUID]` field, under the default registry:

```
java.lang.IllegalArgumentException: No codec found for type: java.util.UUID
```

The driver's own UUID codec was found first and refused. Put your codec in front of the base:

```scala
import org.bson.codecs.configuration.CodecRegistries.{fromCodecs, fromRegistries}

val base = fromRegistries(fromCodecs(new MyUuidCodec()), MongoClient.DEFAULT_CODEC_REGISTRY)
val registry = RegistryBuilder.from(base).register[Event].build
```

**This changes what new writes store** for every position that codec covers. Documents already in
the collection keep their old shape, so make sure the codec can still read them.

A registry codec never changes a *direct* field of a type that derivation writes itself
(primitives, `String`, a direct `UUID`). See
[README § Which codec wins](../README.md#which-codec-wins).

---

## UUID

### `Option[UUID]`, `List[UUID]` or `Map[String, UUID]` fails on encode

```
java.lang.IllegalArgumentException: No codec found for type: java.util.UUID
  <- CodecConfigurationException: The uuidRepresentation has not been specified, so the UUID cannot be encoded.
```

A codec was found; it refused because `MongoClient.DEFAULT_CODEC_REGISTRY` sets no UUID
representation. These positions are written by the registry's UUID codec, whereas a direct `UUID`
field is written by derivation as a **string**. Configure a representation:

```scala
import org.bson.UuidRepresentation
import org.bson.codecs.configuration.CodecRegistries

val base = CodecRegistries.withUuidRepresentation(MongoClient.DEFAULT_CODEC_REGISTRY, UuidRepresentation.STANDARD)
// Option[UUID] -> {"u": {"$binary": {"base64": "…", "subType": "04"}}}
```

The result is mixed: direct fields are strings, container elements are Binary. This is the
current behavior, not a recommendation. Before choosing, check how existing documents store UUIDs.
Reading accepts the string form and Binary subtype 4 in every position.

### A query on a UUID field finds nothing

`Filters.eq("id", uuid)` encodes `uuid` with the registry's UUID codec (Binary, or an exception
without a configured representation). A direct UUID field written by this library is a string, so
the filter never matches. Compare with the string:

```scala
Filters.eq("id", uuid.toString)
```

---

## Optional fields, defaults and nulls

| Stored document | Field declaration | Result |
|---|---|---|
| field absent | `o: Option[Int]`, with or without a default (even `= Some(5)`) | `None`. The default is **not** applied to `Option` fields |
| `null` | `o: Option[Int]` | `None` |
| field absent | `n: Int = 7` | `7` |
| field absent | `n: Int` (no default) | `RuntimeException: Missing field: n` |
| `null` | `n: Int`, with or without a default | `0`. The default is not applied to `null` |
| `null` | `s: String` | Scala `null` |
| `"x"` | `n: Int` | `BsonInvalidOperationException: Invalid numeric type, found: STRING` |

`encodeNone` (default) writes `None` as `null`; `ignoreNone` omits the field. Both read back as
`None`, so switching changes only new writes. A `given CodecConfig` in scope where
`RegistryBuilder.from` is called is used (since 1.0.0); builder calls after `from` override it.

On encode, a `null` `String` field fails with `IllegalArgumentException: value can not be null`,
which does not name the field.

---

## Collections and containers

### `Error casting field …` on read

```
java.lang.RuntimeException: Error casting field v. Expected: scala.collection.immutable.ArraySeq[scala.Int], Actual: scala.collection.immutable.$colon$colon
```

Only immutable `List`, `Seq`, `Vector`, `Set` (and `Iterable`, `collection.Seq`) round-trip; in
1.0.2 an `IndexedSeq` field fails with this message too (*unreleased, 1.1.0:* `IndexedSeq` and
`collection.IndexedSeq` decode, into a `Vector`). Other kinds encode but cannot be decoded. Declare
the field as one of the supported kinds. The stored array is the same, so existing documents are
unaffected.

### `No codec found for sealed trait: scala.Option`

An `Option` *element*: `List[Option[T]]` or `Map[String, Option[T]]`. Not supported on encode.
Model the absence differently, for example by filtering out `None` values or by using a wrapper
case class with an `Option` field.

Reading is a separate matter. In 1.0.2, a stored `[1, null]` decodes into raw elements that fail on
first use (`ClassCastException`). *Unreleased (1.1.0):* it decodes to `List(Some(1), None)`, and a
`null` map value to `key -> None` (reader only; encoding still fails). Once a later release can
write these shapes, upgrade and recompile every reader to 1.1.0 or later first.

### `No codec found for type: float` (1.0.1)

`Float` inside `Option`, a collection or a `Map` value fails on encode in 1.0.1. Fixed in 1.0.2
(after a clean recompilation): these positions are then written as BSON doubles. On 1.0.1, you
can register a codec for the **primitive** `float` class that writes a double. It produces exactly
the documents 1.0.2 writes by default, so upgrading later does not change them:

```scala
import org.bson.{BsonReader, BsonWriter}
import org.bson.codecs.{Codec, DecoderContext, EncoderContext}

object FloatAsDouble extends Codec[Float]:
  def encode(w: BsonWriter, v: Float, c: EncoderContext): Unit = w.writeDouble(v.toDouble)
  def decode(r: BsonReader, c: DecoderContext): Float = r.readDouble().toFloat
  def getEncoderClass: Class[Float] = classOf[Float] // the primitive float class

RegistryBuilder.from(MongoClient.DEFAULT_CODEC_REGISTRY).withCodec(FloatAsDouble).register[Measurement].build
```

`withCodec` works here because no driver registry has a codec for primitive `float`. A codec for
`java.lang.Float` does not help with these positions.

The fix is in the codec code the macros generate into your project, so it applies once the models
are **recompiled from clean** (`sbt clean compile`) against 1.0.2. A library compiled against 1.0.1
keeps 1.0.1 behavior for the
codecs it derived, even when 1.0.2 is on the classpath. On 1.0.2, a provider that throws while the
`float` codec is looked up still fails the write with this message, followed by the provider's own
exception as the cause: only a registry that reports no `float` codec gets the BSON double.

### Map values decoded with the wrong type (1.0.1)

In 1.0.1, if a map key equals the name of another field of the same model, that entry is decoded
with the other field's type. Example: a `count: String` field next to `m: Map[String, Int]`
holding the key `"count"`:

```
BsonInvalidOperationException: readString can only be called when CurrentBSONType is STRING, not when CurrentBSONType is INT32.
```

Fixed in 1.0.2. Encoding was never affected, so stored documents
are correct and decode once upgraded and the models recompiled (the decoder is generated into your
code). On 1.0.1, avoid map keys equal to sibling field names.

---

## Unsupported field types

Rejected at compile time, with a message naming the model and field:

```
MongoScala3Codec cannot derive a codec for 'MI': field 'm' has an unsupported type: Map keys must be String, but the key type is 'Int'.
MongoScala3Codec cannot derive a codec for 'TU': field 't' has unsupported type 'Tuple2[Int, String]'.
```

Compile, then fail on the first encode, because no codec exists:

```
java.lang.IllegalArgumentException: No codec found for type: scala.math.BigDecimal
```

Use `java.math.BigDecimal` (Decimal128) instead of `scala.math.BigDecimal`; `scala.math.BigInt`,
`Either` and `Array[T]` (other than `Array[Byte]`) have no codec either. Generic case classes and
case objects as sealed subtypes are not supported. See
[README § Limitations](../README.md#limitations).

`Byte`, `Short` and `Char` fields truncate out-of-range stored Int32 values on read in 1.0.2
(`300` → `44` for a `Byte`) instead of failing. Do not store values that do not fit.

### `300 can not be converted into a Byte.` (unreleased, 1.1.0)

```
BsonInvalidOperationException: 300 can not be converted into a Byte.
```

(or `… into a Short.`, `… into a Char.`). Since 1.1.0 a stored number outside the range of a
`Byte` (−128…127), `Short` (−32768…32767) or `Char` (0…65535) field is rejected instead of being
silently wrapped into a different value; the driver already rejected the same number stored as
Int64, Double or Decimal128 with this message. This library never writes such values, so the
document was written by another program, edited by hand, or written before the field was narrowed
(for example from `Int` to `Byte`). The library does not migrate or repair it. Find the affected
documents, then either widen the field type back or correct the data. For a `Byte` field `b`:

```javascript
db.coll.find({ $or: [ { b: { $lt: -128 } }, { b: { $gt: 127 } } ] })
```

Use −32768/32767 for a `Short` field and 0/65535 for a `Char` field. The query finds values stored
directly, in an `Option`, or as elements of a top-level `List`, `Vector` or `Set` (MongoDB applies
each comparison to every array element). It does **not** search nested collections
(`List[List[Byte]]`) or `Map` values; check those in the application, by decoding each document
and logging the failures.

During a rolling upgrade, instances still running 1.0.x code return the wrapped value for the same
document while upgraded instances fail on it.

---

## `BsonCodec.derived`

```
java.lang.IllegalArgumentException: No codec found for type: org.bson.types.ObjectId
```

`BsonCodec.derived[T]` builds the codec against an empty registry. It works for case classes whose
fields derivation writes itself (primitives, `String`, a direct `UUID` field, and
`Option`/collections/maps of primitives and `String`). Any field that needs a registry codec
(`ObjectId`, `Instant`, `java.math.BigDecimal`, enums, other case classes, and a `UUID` inside an
`Option`, collection or map) fails on first encode. Use `RegistryBuilder` for such models. It needs
a `given CodecConfig` in scope; non-case types are rejected at compile time with a suggestion to
use `RegistryBuilder`.

---

## Field names and paths

- **`@BsonProperty` must be positional.** `@BsonProperty("email_address")` works;
  `@BsonProperty(key = "email_address")` crashes macro expansion with
  `scala.MatchError: Unexpected annotation expression`.
- **`_id`:** only `@BsonId` (or a field literally named `_id`) maps to `_id`. A field called `id`
  is stored as `"id"`.
- **Paths for queries:** use `MongoPath.of[T](_.field)`, which follows `@BsonProperty` and
  `@BsonId`. `MongoFieldMapper` ignores `@BsonId` and caches by simple class name, so it can
  disagree with the codec.
- **Same simple name:** a model that contains a nested type with its own simple name (`Item`
  holding `Other.Item`) fails to decode (`Missing field: …`). Rename one of the types.
- **Missing discriminator after an update:** see
  [FAQ.md](FAQ.md#issue-bsoninvalidoperationexception-missing-discriminator-field-_type-after-updatesset).

---

## Versions

| Problem | Cause and fix |
|---|---|
| `conflicting cross-version suffixes` | the build mixes the Scala 2.13 MongoDB artifacts with Scala 3 ones. Use the native Scala 3 driver, `"org.mongodb.scala" %% "mongo-scala-driver"` 5.7.0 or later, with no `CrossVersion.for3Use2_13` |
| `TASTy signature has wrong version` or similar when compiling | the compiler is older than the one the artifact needs. The published artifact is built with Scala 3.3.9 and is tested from Scala 3.3.1 |
| Unexpected behavior with an untested driver | tested drivers: 5.7.0, 5.9.2, 5.12.0, 5.15.0. Newer 5.x versions are expected to work but are not claimed |
| Behavior differs from this page | check the version: this page describes 1.0.1 and 1.0.2; differences are marked |
