package t7.skill

import java.util.UUID

import _root_.io.github.mbannour.mongo.codecs.RegistryBuilder
import _root_.io.github.mbannour.mongo.codecs.RegistryBuilder.*
import org.mongodb.scala.MongoClient
import org.bson.{BsonReader, BsonWriter}
import org.bson.codecs.{Codec, DecoderContext, EncoderContext}

class MyUuidCodec extends Codec[UUID]:
  def encode(w: BsonWriter, v: UUID, c: EncoderContext): Unit = w.writeString(v.toString)
  def decode(r: BsonReader, c: DecoderContext): UUID = UUID.fromString(r.readString())
  def getEncoderClass: Class[UUID] = classOf[UUID]

// SKILL.md "Minimal integration"
object Minimal:
  case class Address(street: String, city: String)
  case class User(name: String, address: Address)

  val registry = RegistryBuilder
    .from(MongoClient.DEFAULT_CODEC_REGISTRY)
    .registerAll[(Address, User)] // nested types too
    .build

// references/integration.md
object Integration:
  case class Address(street: String, city: String)
  case class User(name: String, address: Address)
  val registry = RegistryBuilder
    .from(MongoClient.DEFAULT_CODEC_REGISTRY) // or the registry the application already uses
    .registerAll[(Address, User)]
    .build
  val settings = org.mongodb.scala.MongoClientSettings.builder().codecRegistry(registry).build()

  import org.bson.codecs.configuration.CodecRegistries.{fromCodecs, fromProviders, fromRegistries}

  val base = fromRegistries(fromCodecs(new MyUuidCodec()), MongoClient.DEFAULT_CODEC_REGISTRY)

  sealed trait Animal
  case class Dog(name: String) extends Animal
  case class Cat(lives: Int) extends Animal
  case class Pet(animal: Animal)

  val petRegistry = RegistryBuilder
    .from(MongoClient.DEFAULT_CODEC_REGISTRY)
    .registerSealed[Animal] // the trait and every concrete subtype
    .register[Pet]
    .build

  import _root_.io.github.mbannour.mongo.codecs.EnumValueCodecProvider

  enum Priority:
    case Low, High
  case class Task(priority: Priority)

  val enumBase = fromRegistries(MongoClient.DEFAULT_CODEC_REGISTRY, fromProviders(EnumValueCodecProvider.forStringEnum[Priority]))
  val taskRegistry = RegistryBuilder.from(enumBase).register[Task].build

  case class Inner(city: String)
  case class Owner(address: Option[Inner])
  import _root_.io.github.mbannour.fields.MongoPath
  import _root_.io.github.mbannour.fields.MongoPath.syntax.?
  val path = MongoPath.of[Owner](_.address.?.city)

  // builder operations listed in integration.md
  val all = RegistryBuilder.from(MongoClient.DEFAULT_CODEC_REGISTRY)
    .registerIf[Inner](true).withCodecs(new MyUuidCodec()).withProviders().encodeNone.ignoreNone
    .configure(_.withDiscriminatorField("_t")).registerSealedAll[Tuple1[Animal]]
  val merged = (all ++ RegistryBuilder.from(MongoClient.DEFAULT_CODEC_REGISTRY)).build

// references/verification.md template
object Verification:
  import _root_.io.github.mbannour.mongo.codecs.CodecTestKit
  import org.bson.BsonDocument

  case class Address(street: String, city: String)
  case class User(name: String, address: Address, tags: List[String] = Nil, nickname: Option[String] = None)

  def main(args: Array[String]): Unit =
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
    println("@@ skill verification template | passed")
    println("@@ skill MongoPath | " + Integration.path)
    println("@@ skill pet | " + CodecTestKit(Integration.petRegistry.get(classOf[Integration.Pet])).encode(Integration.Pet(Integration.Dog("Rex"))).toJson)
    println("@@ skill task | " + CodecTestKit(Integration.taskRegistry.get(classOf[Integration.Task])).encode(Integration.Task(Integration.Priority.High)).toJson)
    println("@@ numeric types compared | " + (org.bson.BsonInt32(1) == org.bson.BsonInt64(1)))
  end main
end Verification
