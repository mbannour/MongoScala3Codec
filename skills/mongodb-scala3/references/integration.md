# Integration recipes

All snippets use APIs available since **1.0.1** (latest release: **1.0.2**). Add the imports shown once per
file.

```scala
import io.github.mbannour.mongo.codecs.RegistryBuilder
import io.github.mbannour.mongo.codecs.RegistryBuilder.*
import org.mongodb.scala.MongoClient
```

## Dependency

sbt:

```scala
libraryDependencies += "io.github.mbannour" %% "mongoscala3codec" % "1.0.2"
```

scala-cli: `//> using dep io.github.mbannour::mongoscala3codec:1.0.2`

Maven / Gradle / Mill coordinate: `io.github.mbannour:mongoscala3codec_3:1.0.2`.

The library depends only on `org.mongodb.scala:mongo-scala-bson_3`. The application keeps its own
driver dependency (for example `"org.mongodb.scala" %% "mongo-scala-driver" % "5.15.0"`); a newer
driver in the application is selected by dependency resolution. Tested drivers: 5.7.0, 5.9.2,
5.12.0, 5.15.0.

## Registry

```scala
val registry = RegistryBuilder
  .from(MongoClient.DEFAULT_CODEC_REGISTRY) // or the registry the application already uses
  .registerAll[(Address, User)]
  .build
```

Builder operations (1.0.1): `register[T]`, `registerAll[(A, B)]`, `registerSealed[T]`,
`registerSealedAll[(A, B)]`, `registerIf[T](cond)`, `withCodec(c)`, `withCodecs(…)`,
`withProvider(p)`, `withProviders(…)`, `ignoreNone`, `encodeNone`,
`configure(_.withDiscriminatorField("…"))`, `withConfig(config)`, `a ++ b`, `build`.

Use the registry wherever the application configures codecs, for example
`database.withCodecRegistry(registry)` or
`MongoClientSettings.builder().codecRegistry(registry)`.

**Precedence.** The first registry part that has a codec for a class wins: the base registry,
then `withCodec` codecs, then providers and derived codecs in call order. A codec meant to
replace one the driver already provides (`UUID`, `java.lang.Float`, `Instant`, …) must go **in
front of the base**:

```scala
import org.bson.codecs.configuration.CodecRegistries.{fromCodecs, fromProviders, fromRegistries}

val base = fromRegistries(fromCodecs(new MyUuidCodec()), MongoClient.DEFAULT_CODEC_REGISTRY)
```

Derivation writes primitives, `String` and a direct `UUID` field itself, so a registry codec never
changes those fields.

## `None`

`encodeNone` (default) writes `null`; `ignoreNone` omits the field. Both read back as `None`. A
`given CodecConfig` in scope at `RegistryBuilder.from` is used; builder calls after `from`
override it. Match the existing documents: switching changes only new writes.

## Sealed hierarchies

```scala
sealed trait Animal
case class Dog(name: String) extends Animal
case class Cat(lives: Int) extends Animal
case class Pet(animal: Animal)

val petRegistry = RegistryBuilder
  .from(MongoClient.DEFAULT_CODEC_REGISTRY)
  .registerSealed[Animal] // the trait and every concrete subtype
  .register[Pet]
  .build
// {"animal": {"_type": "Dog", "name": "Rex"}}
```

Discriminator: field `_type` by default, value = simple class name, written first. Override the
value per subtype with `@BsonDiscriminator("…")`, the field with
`.configure(_.withDiscriminatorField("…"))`. Changing either for existing data is breaking.

## Scala 3 enums

Enum codecs come from a provider in the **base** registry:

```scala
import io.github.mbannour.mongo.codecs.EnumValueCodecProvider

enum Priority:
  case Low, High
case class Task(priority: Priority)

val enumBase = fromRegistries(MongoClient.DEFAULT_CODEC_REGISTRY, fromProviders(EnumValueCodecProvider.forStringEnum[Priority]))
val taskRegistry = RegistryBuilder.from(enumBase).register[Task].build
// {"priority": "High"}
```

`forStringEnum` stores the case name (prefer it). `forOrdinalEnum` stores the ordinal, so
inserting or reordering cases silently changes historical meaning. For a custom value use
`EnumValueCodecProvider[E, V](toValue, fromValue)` with a `given Codec[V]` (for example
`given Codec[String] = new org.bson.codecs.StringCodec()`). `@BsonEnum(nameField = …)` has **no
effect** on the stored value.

## Annotations

- `@BsonProperty("name")` (`org.mongodb.scala.bson.annotations.BsonProperty`) pins the stored field
  name. Positional argument only; `@BsonProperty(key = "…")` crashes macro expansion.
- `@BsonId` (`io.github.mbannour.bson.macros.BsonId`) stores the field as `_id`. A field called `id`
  without it is stored as `"id"`.
- `@BsonIgnore` (`io.github.mbannour.bson.macros.BsonIgnore`) omits the field; it needs a
  constructor default, which decoding restores.

## Custom codecs

A `Codec[T]` from anywhere registers with `withCodec` (or in the base, see precedence). If the
registry has a codec for a field's class, derivation uses it, even for a case class.

## Field paths

`io.github.mbannour.fields.MongoPath.of[User](_.address.city)` returns the stored path
(`"address.city"`), following `@BsonProperty` and `@BsonId`, for use in the driver's `Filters`,
`Updates`, `Sorts` and `Projections`. Use `MongoPath.syntax.?` to step through an `Option`. Do not
use `MongoFieldMapper` for paths: it ignores `@BsonId`.

## `BsonCodec.derived`

`BsonCodec.derived[T]` (needs a `given CodecConfig`) builds a codec against an **empty** registry.
Use it only for case classes whose fields are primitives, `String`, a direct `UUID`, or
`Option`/collections/maps of primitives and `String`. Anything needing a registry codec (`ObjectId`,
`Instant`, enums, nested case classes, a `UUID` inside `Option`/collections/maps) fails on first
encode. Use `RegistryBuilder` otherwise.

## Migrating from the driver's `Macros`

The official driver's `Macros.createCodecProvider[T]()` (Scala 2, and Scala 3 since 5.7.0) writes:

- the sealed discriminator as `_t` (value: simple class name). Use
  `.configure(_.withDiscriminatorField("_t"))` to keep reading existing documents;
- `None` as `null` (`createCodecProvider`) or omitted (`createCodecProviderIgnoreNone`). Match it
  with `encodeNone` / `ignoreNone`;
- every field through the registry. A direct `UUID` field therefore becomes a **string** after
  migration instead of the driver's Binary form, and this cannot be configured. Existing Binary
  subtype 4 values still decode. Report it as a representation change.

Assert real (synthetic copies of) stored documents with `assertDecode` before switching.
