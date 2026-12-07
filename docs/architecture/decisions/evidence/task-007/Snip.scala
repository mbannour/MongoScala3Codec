package t7

import java.util.UUID

import _root_.io.github.mbannour.mongo.codecs.{CodecConfig, CodecTestKit, EnumValueCodecProvider, NoneHandling, RegistryBuilder}
import _root_.io.github.mbannour.mongo.codecs.RegistryBuilder.*
import org.bson.{BsonReader, BsonWriter}
import org.bson.codecs.{Codec, DecoderContext, EncoderContext, StringCodec}
import org.bson.codecs.configuration.CodecRegistries.{fromCodecs, fromProviders, fromRegistries}
import org.mongodb.scala.MongoClient

/** Documentation snippets introduced in TASK-007, compiled and run as written. */
object SnipModels:
  enum Level(val code: String):
    case Low extends Level("L")
    case High extends Level("H")
  case class Task(level: Level)
  case class Nick(name: String, nickname: Option[String])
  case class Event(id: UUID, tags: List[UUID])

  class MyUuidCodec extends Codec[UUID]:
    def encode(w: BsonWriter, v: UUID, c: EncoderContext): Unit = w.writeString("custom:" + v)
    def decode(r: BsonReader, c: DecoderContext): UUID = UUID.fromString(r.readString().stripPrefix("custom:"))
    def getEncoderClass: Class[UUID] = classOf[UUID]

object Snip:
  import SnipModels.*

  def main(args: Array[String]): Unit =
    // README "Custom enum values and @BsonEnum"
    given Codec[String] = new StringCodec()
    val levels = EnumValueCodecProvider[Level, String](
      _.code,
      code => Level.values.find(_.code == code).getOrElse(throw new IllegalArgumentException(code))
    )
    val enumReg = RegistryBuilder.from(fromRegistries(MongoClient.DEFAULT_CODEC_REGISTRY, fromProviders(levels))).register[Task].build
    println("@@ snip enum provider | " + CodecTestKit(enumReg.get(classOf[Task])).encode(Task(Level.High)).toJson)

    // A given CodecConfig in scope configures RegistryBuilder.from
    locally {
      given CodecConfig = CodecConfig(noneHandling = NoneHandling.Ignore)
      val r = RegistryBuilder.from(MongoClient.DEFAULT_CODEC_REGISTRY).register[Nick].build
      println("@@ snip given CodecConfig Ignore | " + CodecTestKit(r.get(classOf[Nick])).encode(Nick("n", None)).toJson)
    }
    val rDefault = RegistryBuilder.from(MongoClient.DEFAULT_CODEC_REGISTRY).register[Nick].build
    println("@@ snip no given (default) | " + CodecTestKit(rDefault.get(classOf[Nick])).encode(Nick("n", None)).toJson)

    // README "Which codec wins": a codec in front of the base
    val u = UUID.fromString("123e4567-e89b-12d3-a456-426614174000")
    val base = fromRegistries(fromCodecs(new MyUuidCodec()), MongoClient.DEFAULT_CODEC_REGISTRY)
    val registry = RegistryBuilder.from(base).register[Event].build
    println("@@ snip uuid codec in front of base | " + CodecTestKit(registry.get(classOf[Event])).encode(Event(u, List(u))).toJson)
    // ...and the same codec via withCodec (after the base)
    val viaWith = RegistryBuilder.from(MongoClient.DEFAULT_CODEC_REGISTRY).withCodec(new MyUuidCodec()).register[Event].build
    println("@@ snip uuid codec via withCodec | " + scala.util.Try(CodecTestKit(viaWith.get(classOf[Event])).encode(Event(u, List(u))).toJson))
  end main
end Snip

object SnipEnum:
  enum StatusCode(val code: Int):
    case Success extends StatusCode(200)
    case Created extends StatusCode(201)
    case BadRequest extends StatusCode(400)
    case NotFound extends StatusCode(404)
    case ServerError extends StatusCode(500)
  case class ApiResponse(status: StatusCode)
  case class Tagged(@_root_.io.github.mbannour.bson.macros.BsonEnum(nameField = "code") status: StatusCode)

  def main(args: Array[String]): Unit =
    import org.bson.BsonDocument
    import org.bson.codecs.IntegerCodec
    def reg(p: org.bson.codecs.configuration.CodecProvider) =
      RegistryBuilder.from(fromRegistries(MongoClient.DEFAULT_CODEC_REGISTRY, fromProviders(p))).registerAll[(ApiResponse, Tagged)].build
    val ord = reg(EnumValueCodecProvider.forOrdinalEnum[StatusCode])
    val k = CodecTestKit(ord.get(classOf[ApiResponse]))
    println("@@ ordinal encode NotFound | " + k.encode(ApiResponse(StatusCode.NotFound)).toJson)
    println("@@ ordinal decode 404 | " + scala.util.Try(k.decode(BsonDocument.parse("""{"status": 404}"""))))
    println("@@ ordinal decode 3 | " + scala.util.Try(k.decode(BsonDocument.parse("""{"status": 3}"""))))
    val str = reg(EnumValueCodecProvider.forStringEnum[StatusCode])
    println("@@ string encode NotFound | " + CodecTestKit(str.get(classOf[ApiResponse])).encode(ApiResponse(StatusCode.NotFound)).toJson)
    println("@@ string + @BsonEnum(code) encode | " + CodecTestKit(str.get(classOf[Tagged])).encode(Tagged(StatusCode.NotFound)).toJson)
    given Codec[Int] = new IntegerCodec().asInstanceOf[Codec[Int]]
    val statusByCode = EnumValueCodecProvider[StatusCode, Int](
      _.code,
      c => StatusCode.values.find(_.code == c).getOrElse(throw new IllegalArgumentException(s"Unknown code: $c"))
    )
    val byCode = CodecTestKit(reg(statusByCode).get(classOf[ApiResponse]))
    println("@@ byCode encode | " + byCode.encode(ApiResponse(StatusCode.NotFound)).toJson + " decode " + byCode.decode(BsonDocument.parse("""{"status": 404}""")))
end SnipEnum

object SnipTrouble:
  case class Measurement(values: List[Float], last: Option[Float], byKey: Map[String, Float], d: Float)
  case class Clash(count: String, m: Map[String, Int])

  object FloatAsDouble extends Codec[Float]:
    def encode(w: BsonWriter, v: Float, c: EncoderContext): Unit = w.writeDouble(v.toDouble)
    def decode(r: BsonReader, c: DecoderContext): Float = r.readDouble().toFloat
    def getEncoderClass: Class[Float] = classOf[Float]

  def main(args: Array[String]): Unit =
    import org.bson.{BsonDocument, BsonType}
    import org.mongodb.scala.model.{Filters, Updates}
    val reg = RegistryBuilder.from(MongoClient.DEFAULT_CODEC_REGISTRY).withCodec(FloatAsDouble).register[Measurement].build
    val k = CodecTestKit(reg.get(classOf[Measurement]))
    val m = Measurement(List(1.5f), Some(0.1f), Map("k" -> 2.25f), 1.5f)
    val doc = k.encode(m)
    println("@@ FloatAsDouble encode | " + doc.toJson + " | roundtrip " + (k.decode(doc) == m))
    val c = CodecTestKit(RegistryBuilder.from(MongoClient.DEFAULT_CODEC_REGISTRY).register[Clash].build.get(classOf[Clash]))
    println("@@ F-04 decode | " + scala.util.Try(c.decode(BsonDocument.parse("""{"count": "x", "m": {"count": 5}}"""))))
    val f = Filters.`type`("theme", BsonType.NULL); val u = Updates.unset("theme")
    println("@@ FAQ filter | " + f.toBsonDocument(classOf[BsonDocument], MongoClient.DEFAULT_CODEC_REGISTRY).toJson + " " + u)
end SnipTrouble
