package io.github.mbannour.examples

import io.github.mbannour.bson.macros.BsonId
import io.github.mbannour.mongo.codecs.{CodecTestKit, RegistryBuilder}
import io.github.mbannour.mongo.codecs.RegistryBuilder.*
import org.bson.BsonDocument
import org.bson.codecs.Codec
import org.bson.types.ObjectId
import org.mongodb.scala.MongoClient
import org.mongodb.scala.bson.annotations.BsonProperty

/** Quick start without a database: derive codecs, build a registry, encode, decode, and check the stored BSON against a document written by
  * hand.
  *
  * Run from the repository root (no MongoDB server needed):
  * {{{
  * sbt "examples/runMain io.github.mbannour.examples.QuickStartExample"
  * }}}
  *
  * Uses only APIs available in the published 1.0.1 release.
  */
object QuickStartExample:

  case class Address(street: String, city: String)

  case class User(
      @BsonId id: ObjectId,
      @BsonProperty("email_address") email: String,
      address: Address,
      tags: List[String] = Nil,
      nickname: Option[String] = None
  )

  def main(args: Array[String]): Unit =
    // 1. One registry for the application: the driver's defaults plus the derived codecs.
    //    Address is a field type of User, so it is registered too.
    val registry = RegistryBuilder
      .from(MongoClient.DEFAULT_CODEC_REGISTRY)
      .registerAll[(Address, User)]
      .build

    // 2. The derived codec is an ordinary org.bson.codecs.Codec[User].
    val codec: Codec[User] = registry.get(classOf[User])
    val kit = CodecTestKit(codec)

    val user = User(
      id = new ObjectId("665f1c2e8f1b2a3c4d5e6f70"),
      email = "ada@example.com",
      address = Address("12 Analytical St", "London"),
      tags = List("admin")
    )

    // 3. The document expected in MongoDB, written by hand rather than produced by the codec.
    //    @BsonId moves `id` to `_id`; @BsonProperty pins the stored name; None is written as null by default.
    val expected = BsonDocument.parse(
      """{
        |  "_id": {"$oid": "665f1c2e8f1b2a3c4d5e6f70"},
        |  "email_address": "ada@example.com",
        |  "address": {"street": "12 Analytical St", "city": "London"},
        |  "tags": ["admin"],
        |  "nickname": null
        |}""".stripMargin
    )

    kit.assertBson(user, expected) // encodes to exactly this document (field order is not compared)
    kit.assertDecode(expected, user) // this stored document decodes to this value
    kit.assertRoundTrip(user) // the value survives encode + decode

    // 4. A document written before `tags` and `nickname` existed still decodes: absent fields take their defaults.
    val older = BsonDocument.parse(
      """{"_id": {"$oid": "665f1c2e8f1b2a3c4d5e6f70"}, "email_address": "ada@example.com",
        | "address": {"street": "12 Analytical St", "city": "London"}}""".stripMargin
    )
    kit.assertDecode(older, user.copy(tags = Nil))

    println(s"Encoded: ${kit.encode(user).toJson}")
    println("QuickStartExample: all BSON assertions passed")
  end main
end QuickStartExample
