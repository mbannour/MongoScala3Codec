---
name: mongodb-scala3
description: Integrate MongoScala3Codec into a Scala 3 application that uses the official MongoDB driver. Use for Scala 3 MongoDB BSON codec derivation, case class / nested model / sealed trait / Scala 3 enum serialization, CodecRegistry configuration, custom Codec precedence, migrating from the driver's Macros.createCodecProvider or Scala 2 BSON macros, and verifying stored BSON with hand-written fixtures (CodecTestKit).
license: Apache-2.0
compatibility: Scala 3.3.1+ with sbt, Mill or scala-cli; official MongoDB Scala/Java driver 5.7.0+; JDK 11+. Network access to Maven Central and GitHub for dependency resolution and docs.
metadata:
  library: "io.github.mbannour:mongoscala3codec_3"
  latest-release: "1.0.1"
  repository: "https://github.com/mbannour/MongoScala3Codec"
---

# MongoScala3Codec integration

MongoScala3Codec derives `org.bson.codecs.Codec[T]` instances for Scala 3 models at compile time
and returns an ordinary `CodecRegistry` for the official MongoDB driver. It is a library for
consumer applications; it does not replace the driver.

Coordinates (latest release, verify on Maven Central before use):
`"io.github.mbannour" %% "mongoscala3codec" % "1.0.1"`. A separate artifact named
`mongoscala3codecs` (with an **s**) holds only one early milestone, `0.0.1-M1` (2024). Do not use it.

## Rules

- Use only APIs documented for the **installed** version (step 4). Never invent methods, overloads
  or configuration keys. Code on the `main` branch or marked *unreleased* is not in the artifact.
- Add the dependency only when step 5 justifies it. Do not add other dependencies for it.
- Keep the application's driver, client wrapper and effect system (Futures, Cats Effect, ZIO, …).
  The library only produces a `CodecRegistry`.
- Never change persisted field names, discriminator field/values, enum representations or UUID
  representations of existing data without saying so explicitly and getting approval.
- Verify BSON against documents written by hand, not only round trips. Never claim compilation or
  tests passed unless you ran them and saw them pass.
- Native BSON only: no JSON intermediary between models and the driver.

## Workflow

1. **Inspect the build** (`build.sbt`, `build.mill`/`build.sc`, `project.scala`): Scala version,
   MongoDB driver artifacts and versions, test framework.
2. **Check compatibility.** Scala 3.3.1 or later is required. Use the native Scala 3 driver
   (`mongo-scala-driver` / `mongo-scala-bson` `_3`, 5.7.0 or later). Never mix `_2.13` MongoDB
   artifacts with `_3` ones.
3. **Check for an existing integration:** grep for `mongoscala3codec`, `RegistryBuilder`,
   `Macros.createCodecProvider`, hand-written `Codec[`, `CodecProvider`, `withCodecRegistry`.
4. **Read the docs for the installed version.** Released docs live at the git tag:
   `https://github.com/mbannour/MongoScala3Codec/blob/v<version>/README.md` (for example
   `v1.0.1`). [references/compatibility-risks.md](references/compatibility-risks.md) records
   what differs between 1.0.1 and the unreleased `main` branch.
5. **Decide whether the library is needed.** The official driver (Scala 3, 5.7.0+) already has
   `Macros.createCodecProvider[T]()`. Prefer MongoScala3Codec when the task needs what it adds:
   compile-time diagnostics for unsupported fields, discriminated sealed hierarchies with a
   configurable field, Scala 3 enum codecs (`EnumValueCodecProvider`), `@BsonId`/`@BsonIgnore`,
   `MongoPath` field paths, or `CodecTestKit`. If the project already uses another codec approach
   for stored data, migrating is a data-compatibility change. Do step 13 before proposing it.
6. **Add the dependency** (see [references/integration.md](references/integration.md#dependency)).
7. **Model the data** with supported shapes: case classes (no type parameters), sealed traits with
   case-class subtypes, Scala 3 enums, `Option`, immutable `List`/`Seq`/`Vector`/`Set`,
   `Map[String, V]`. Check every field type against
   [references/compatibility-risks.md](references/compatibility-risks.md).
8. **Configure the registry** on top of the registry the application already uses (usually
   `MongoClient.DEFAULT_CODEC_REGISTRY`). Add enum providers and codecs that must override driver
   codecs to the **base**; see [references/integration.md](references/integration.md#registry).
9. **Derive and register** every model, including nested field types and sealed hierarchies
   (`registerSealed`). Pass the registry to the database or collection the code already uses.
10. **Compile** with the project's own build command and fix diagnostics; MongoScala3Codec compile
    errors name the model, the field and a fix.
11. **Write BSON fixtures** with `CodecTestKit`: `assertBson` against a hand-written document,
    `assertDecode` on documents shaped like the stored ones, then `assertRoundTrip`. See
    [references/verification.md](references/verification.md).
12. **Run the relevant tests** and report the actual results.
13. **Report risks:** every position from the checklist that applies (UUID, `Option`/null and
    defaults, `Float` in containers, collection kinds, enums, discriminators, custom codec
    precedence), each representation that differs from existing data, and anything unsupported.

## Minimal integration

```scala
import io.github.mbannour.mongo.codecs.RegistryBuilder
import io.github.mbannour.mongo.codecs.RegistryBuilder.*
import org.mongodb.scala.MongoClient

case class Address(street: String, city: String)
case class User(name: String, address: Address)

val registry = RegistryBuilder
  .from(MongoClient.DEFAULT_CODEC_REGISTRY)
  .registerAll[(Address, User)] // nested types too
  .build

// existing code: database.withCodecRegistry(registry).getCollection[User]("users")
```

## References

- [references/integration.md](references/integration.md): dependency, registry recipes, sealed
  traits, enums, custom codecs, driver usage, migration from driver macros.
- [references/verification.md](references/verification.md): BSON fixtures with `CodecTestKit`.
- [references/compatibility-risks.md](references/compatibility-risks.md): behaviors to check
  before writing or migrating data, with exact error messages.
- Troubleshooting (all messages):
  https://github.com/mbannour/MongoScala3Codec/blob/main/docs/TROUBLESHOOTING.md
