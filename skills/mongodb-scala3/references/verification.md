# Verifying the stored BSON

`io.github.mbannour.mongo.codecs.CodecTestKit` (published since 1.0.0) drives any
`org.bson.codecs.Codec[T]`, derived or hand-written, without a database or a test framework.
Assertions throw `AssertionError`, so they work inside ScalaTest, MUnit, specs2, weaver and others.

| Call | Question it answers |
|---|---|
| `CodecTestKit(codec)` | build a kit for one codec, usually `registry.get(classOf[T])` |
| `kit.assertBson(value, expected)` | does `value` encode to exactly this document? |
| `kit.assertDecode(document, expected)` | does a stored document decode to this value? |
| `kit.assertRoundTrip(value)` | does `value` survive encode + decode? |
| `kit.encode(value)` / `kit.decode(document)` | inspect without asserting |

## Fixture rules

1. **Write expected documents by hand** (`BsonDocument.parse("""{…}""")`), never from the codec's own
   output: an encoder and decoder that share a mistake still round-trip.
2. **For existing collections, use the stored shape.** Copy the structure of real documents, with
   synthetic values (no production data), and assert that they decode with `assertDecode`. Also
   assert that new values encode to the same shape with `assertBson`.
3. **Cover the risky positions** from [compatibility-risks.md](compatibility-risks.md) that the
   model uses: `_id`, renamed fields, `None`, defaults, UUIDs, enums, discriminators, `Float` in
   containers, maps.
4. **Old documents:** add a fixture without fields added later, to prove that defaults fill them.
5. `assertBson` compares the documents as `BsonDocument` values: field **order** is not compared,
   and numeric BSON types are (`1` as Int32 is not `1` as Int64 or `1.0`).

## Template

```scala
import io.github.mbannour.mongo.codecs.{CodecTestKit, RegistryBuilder}
import io.github.mbannour.mongo.codecs.RegistryBuilder.*
import org.bson.BsonDocument
import org.mongodb.scala.MongoClient

case class Address(street: String, city: String)
case class User(name: String, address: Address, tags: List[String] = Nil, nickname: Option[String] = None)

// Use the application's real registry, not a copy built for the test.
val registry = RegistryBuilder.from(MongoClient.DEFAULT_CODEC_REGISTRY).registerAll[(Address, User)].build
val kit = CodecTestKit(registry.get(classOf[User]))

val user = User("Ada", Address("12 Analytical St", "London"), List("admin"))
val stored = BsonDocument.parse(
  """{"name": "Ada", "address": {"street": "12 Analytical St", "city": "London"}, "tags": ["admin"], "nickname": null}"""
)

kit.assertBson(user, stored)    // the shape written to MongoDB
kit.assertDecode(stored, user)  // the shape read back
kit.assertRoundTrip(user)

// A document written before `tags` and `nickname` existed:
kit.assertDecode(
  BsonDocument.parse("""{"name": "Ada", "address": {"street": "12 Analytical St", "city": "London"}}"""),
  user.copy(tags = Nil)
)
```

Put these calls inside the project's existing test framework (for example a ScalaTest `in { … }`
block or an MUnit `test("…") { … }`), then run the project's test command and report the real
result.

A complete runnable version (no database):
https://github.com/mbannour/MongoScala3Codec/blob/main/examples/src/main/scala/io/github/mbannour/examples/QuickStartExample.scala
