package t7

import java.util.UUID

import scala.compiletime.testing.typeCheckErrors
import scala.util.Try

import _root_.io.github.mbannour.mongo.codecs.{BsonCodec, CodecConfig, CodecTestKit, EnumValueCodecProvider, RegistryBuilder}
import _root_.io.github.mbannour.mongo.codecs.RegistryBuilder.*
import org.bson.BsonDocument
import org.bson.codecs.configuration.CodecRegistries
import org.bson.types.ObjectId
import org.mongodb.scala.MongoClient

object M:
  case class Inner(x: Int)
  case class Outer(inner: Inner)
  case class Plain(name: String, n: Int)
  enum Level:
    case Lo, Hi
  case class WithEnum(level: Level)
  case class OptUuid(u: Option[UUID])
  case class DirectUuid(u: UUID)
  case class WithOid(_id: ObjectId, name: String)
  case class Idx(v: IndexedSeq[Int])
  case class ListOpt(v: List[Option[Int]])
  case class FloatOpt(f: Option[Float])
  case class Req(n: Int, s: String)
  case class OptDef(o: Option[Int] = Some(5), n: Int = 7)
  sealed trait Animal
  case class Dog(name: String) extends Animal
  case class Cat(lives: Int) extends Animal
  case class Pet(animal: Animal)
  case class BigD(v: BigDecimal)

object D7:
  import M.*
  val base = MongoClient.DEFAULT_CODEC_REGISTRY

  def show(label: String)(body: => Any): Unit =
    val r = Try(body).toEither match
      case Right(v) => s"OK ${v}"
      case Left(e)  =>
        val chain = Iterator.iterate[Throwable](e)(_.getCause).takeWhile(_ != null).map(t => s"${t.getClass.getName}: ${t.getMessage}").mkString(" <- ")
        s"FAIL $chain"
    println(s"@@ $label | $r")

  def main(args: Array[String]): Unit =
    show("outer registered, inner not: get") { RegistryBuilder.from(base).register[Outer].build.get(classOf[Outer]) ; "codec built" }
    show("outer registered, inner not: encode") { CodecTestKit(RegistryBuilder.from(base).register[Outer].build.get(classOf[Outer])).encode(Outer(Inner(1))).toJson }
    show("outer + inner registered: encode") { CodecTestKit(RegistryBuilder.from(base).registerAll[(Inner, Outer)].build.get(classOf[Outer])).encode(Outer(Inner(1))).toJson }
    show("model not registered: registry.get") { RegistryBuilder.from(base).register[Inner].build.get(classOf[Plain]) }
    show("enum without provider: encode") { CodecTestKit(RegistryBuilder.from(base).register[WithEnum].build.get(classOf[WithEnum])).encode(WithEnum(Level.Hi)).toJson }
    show("enum with forStringEnum: encode") {
      val b = CodecRegistries.fromRegistries(base, CodecRegistries.fromProviders(EnumValueCodecProvider.forStringEnum[Level]))
      CodecTestKit(RegistryBuilder.from(b).register[WithEnum].build.get(classOf[WithEnum])).encode(WithEnum(Level.Hi)).toJson
    }
    val u = UUID.fromString("123e4567-e89b-12d3-a456-426614174000")
    show("direct UUID default registry: encode") { CodecTestKit(RegistryBuilder.from(base).register[DirectUuid].build.get(classOf[DirectUuid])).encode(DirectUuid(u)).toJson }
    show("Option[UUID] default registry: encode") { CodecTestKit(RegistryBuilder.from(base).register[OptUuid].build.get(classOf[OptUuid])).encode(OptUuid(Some(u))).toJson }
    show("Option[UUID] STANDARD: encode") {
      val b = CodecRegistries.withUuidRepresentation(base, org.bson.UuidRepresentation.STANDARD)
      CodecTestKit(RegistryBuilder.from(b).register[OptUuid].build.get(classOf[OptUuid])).encode(OptUuid(Some(u))).toJson
    }
    show("BsonCodec.derived with ObjectId: encode") {
      given CodecConfig = CodecConfig()
      CodecTestKit(BsonCodec.derived[WithOid].toCodec).encode(WithOid(new ObjectId("665f1c2e8f1b2a3c4d5e6f70"), "a")).toJson
    }
    show("BsonCodec.derived with Plain: encode") {
      given CodecConfig = CodecConfig()
      CodecTestKit(BsonCodec.derived[Plain].toCodec).encode(Plain("a", 1)).toJson
    }
    show("IndexedSeq: encode") { CodecTestKit(RegistryBuilder.from(base).register[Idx].build.get(classOf[Idx])).encode(Idx(Vector(1))).toJson }
    show("IndexedSeq: decode") { CodecTestKit(RegistryBuilder.from(base).register[Idx].build.get(classOf[Idx])).decode(BsonDocument.parse("""{"v": [1]}""")) }
    show("List[Option[Int]]: encode") { CodecTestKit(RegistryBuilder.from(base).register[ListOpt].build.get(classOf[ListOpt])).encode(ListOpt(List(Some(1), None))).toJson }
    show("Option[Float]: encode") { CodecTestKit(RegistryBuilder.from(base).register[FloatOpt].build.get(classOf[FloatOpt])).encode(FloatOpt(Some(1.5f))).toJson }
    show("missing required field: decode") { CodecTestKit(RegistryBuilder.from(base).register[Req].build.get(classOf[Req])).decode(BsonDocument.parse("""{"s": "a"}""")) }
    show("wrong BSON type: decode") { CodecTestKit(RegistryBuilder.from(base).register[Req].build.get(classOf[Req])).decode(BsonDocument.parse("""{"n": "x", "s": "a"}""")) }
    show("null on Int field: decode") { CodecTestKit(RegistryBuilder.from(base).register[Req].build.get(classOf[Req])).decode(BsonDocument.parse("""{"n": null, "s": null}""")) }
    show("Option default Some(5), absent: decode") { CodecTestKit(RegistryBuilder.from(base).register[OptDef].build.get(classOf[OptDef])).decode(BsonDocument.parse("{}")) }
    show("sealed field via register only: encode") { CodecTestKit(RegistryBuilder.from(base).register[Pet].build.get(classOf[Pet])).encode(Pet(Dog("Rex"))).toJson }
    show("sealed field with registerSealed: encode") { CodecTestKit(RegistryBuilder.from(base).registerSealed[Animal].register[Pet].build.get(classOf[Pet])).encode(Pet(Dog("Rex"))).toJson }
    show("scala BigDecimal: encode") { CodecTestKit(RegistryBuilder.from(base).register[BigD].build.get(classOf[BigD])).encode(BigD(BigDecimal(1))).toJson }
    // Compile-time diagnostics, first line only.
    def firstLine(errs: List[scala.compiletime.testing.Error]) = errs.map(_.message.linesIterator.next()).mkString(" || ")
    println("@@ compile: Map[Int, String] field | " + firstLine(typeCheckErrors("""case class MI(m: Map[Int, String]); RegistryBuilder.from(base).register[MI].build""")))
    println("@@ compile: register sealed trait with register | " + firstLine(typeCheckErrors("""RegistryBuilder.from(base).register[M.Animal].build""")))
    println("@@ compile: tuple field | " + firstLine(typeCheckErrors("""case class TU(t: (Int, String)); RegistryBuilder.from(base).register[TU].build""")))
  end main
end D7
