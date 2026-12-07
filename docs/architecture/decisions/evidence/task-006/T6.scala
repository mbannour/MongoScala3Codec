package t6

import scala.util.{Failure, Success, Try}
import org.bson.*
import org.bson.codecs.{Codec, DecoderContext, EncoderContext}
import org.bson.codecs.configuration.{CodecConfigurationException, CodecRegistries, CodecRegistry}
import org.mongodb.scala.MongoClient
import _root_.io.github.mbannour.mongo.codecs.RegistryBuilder

object M:
  final case class FDirect(v: Float)
  final case class FOpt(v: Option[Float])
  final case class FList(v: List[Float])
  final case class FVec(v: Vector[Float])
  final case class FSet(v: Set[Float])
  final case class FMap(v: Map[String, Float])
  final case class FOptList(v: Option[List[Float]])
  final case class FListList(v: List[List[Float]])
  final case class FMapList(v: Map[String, List[Float]])
  final case class FInner(f: Float)
  final case class FOuter(v: FInner)
  final case class FOptInner(v: Option[FInner])
  final case class FListInner(v: List[FInner])
  final case class FSib(count: String, v: Map[String, Float])

/** Custom codecs whose output is visibly different from the library default (BSON double). */
object C:
  /** Registered under the PRIMITIVE class `float` (Scala `classOf[Float]`), the natural way to write a Scala `Codec[Float]`. */
  object PrimString extends Codec[Float]:
    def encode(w: BsonWriter, v: Float, c: EncoderContext): Unit = w.writeString("F:" + v)
    def decode(r: BsonReader, c: DecoderContext): Float = r.readString().stripPrefix("F:").toFloat
    def getEncoderClass: Class[Float] = classOf[Float]
  /** Registered under the BOXED class `java.lang.Float`. */
  object BoxedString extends Codec[java.lang.Float]:
    def encode(w: BsonWriter, v: java.lang.Float, c: EncoderContext): Unit = w.writeString("B:" + v)
    def decode(r: BsonReader, c: DecoderContext): java.lang.Float = java.lang.Float.valueOf(r.readString().drop(2).toFloat)
    def getEncoderClass: Class[java.lang.Float] = classOf[java.lang.Float]
  /** The "workaround" codec: primitive class, writes a double like the library does. */
  object PrimDouble extends Codec[Float]:
    def encode(w: BsonWriter, v: Float, c: EncoderContext): Unit = w.writeDouble(v.toDouble)
    def decode(r: BsonReader, c: DecoderContext): Float = r.readDouble().toFloat
    def getEncoderClass: Class[Float] = classOf[Float]
  /** Intentionally rejects every value. */
  object PrimReject extends Codec[Float]:
    def encode(w: BsonWriter, v: Float, c: EncoderContext): Unit = throw new IllegalStateException("custom float codec rejects " + v)
    def decode(r: BsonReader, c: DecoderContext): Float = throw new IllegalStateException("custom float codec rejects decode")
    def getEncoderClass: Class[Float] = classOf[Float]
  /** Rejects with the driver's configuration exception type (the type the library's writer historically re-wrapped). */
  object PrimRejectCce extends Codec[Float]:
    def encode(w: BsonWriter, v: Float, c: EncoderContext): Unit = throw new CodecConfigurationException("custom float codec refuses " + v)
    def decode(r: BsonReader, c: DecoderContext): Float = throw new CodecConfigurationException("custom float codec refuses decode")
    def getEncoderClass: Class[Float] = classOf[Float]

object T6:
  import M.*
  def chain(t: Throwable): String =
    Iterator.iterate(t)(_.getCause).takeWhile(_ != null).map(e => s"${e.getClass.getSimpleName}: ${String.valueOf(e.getMessage).take(90)}").mkString(" <- ")
  def show(t: Try[?]): String = t match
    case Success(v) => String.valueOf(v)
    case Failure(e) => "FAIL " + chain(e)

  val driver: CodecRegistry = MongoClient.DEFAULT_CODEC_REGISTRY
  inline def models(b: RegistryBuilder): CodecRegistry =
    b.registerAll[(FDirect, FOpt, FList, FVec, FSet, FMap, FOptList, FListList, FMapList, FInner, FOuter, FOptInner, FListInner, FSib)].build

  def scenarios: List[(String, CodecRegistry)] = List(
    "S0 default (no custom codec)" -> models(RegistryBuilder.from(driver)),
    "S1 PrimString via withCodec" -> models(RegistryBuilder.from(driver).withCodec(C.PrimString)),
    "S2 PrimString in base, before driver" -> models(RegistryBuilder.from(CodecRegistries.fromRegistries(CodecRegistries.fromCodecs(C.PrimString), driver))),
    "S3 BoxedString via withCodec" -> models(RegistryBuilder.from(driver).withCodec(C.BoxedString)),
    "S4 BoxedString in base, before driver" -> models(RegistryBuilder.from(CodecRegistries.fromRegistries(CodecRegistries.fromCodecs(C.BoxedString), driver))),
    "S5 PrimString+BoxedString in base" -> models(RegistryBuilder.from(CodecRegistries.fromRegistries(CodecRegistries.fromCodecs(C.PrimString, C.BoxedString), driver))),
    "S6 PrimDouble via withCodec" -> models(RegistryBuilder.from(driver).withCodec(C.PrimDouble)),
    "S7 PrimReject via withCodec" -> models(RegistryBuilder.from(driver).withCodec(C.PrimReject)),
    "S8 PrimRejectCce via withCodec" -> models(RegistryBuilder.from(driver).withCodec(C.PrimRejectCce))
  )

  def enc[T](reg: CodecRegistry, v: T): Try[BsonDocument] = Try {
    val codec = reg.get(v.getClass.asInstanceOf[Class[T]])
    val d = new BsonDocument()
    codec.encode(new BsonDocumentWriter(d), v, EncoderContext.builder().build())
    d
  }
  def dec[T](reg: CodecRegistry, c: Class[T], d: BsonDocument): Try[T] =
    Try(reg.get(c).decode(new BsonDocumentReader(d), DecoderContext.builder().build()))

  def arr(vs: BsonValue*): BsonArray = new BsonArray(java.util.List.of(vs*))
  def doc(k: String, v: BsonValue): BsonDocument = new BsonDocument(k, v)

  /** (position, value, class, shape: element BSON value => stored field document) */
  val positions: List[(String, Any, Class[?], BsonValue => BsonDocument)] = List(
    ("direct", FDirect(1.5f), classOf[FDirect], x => doc("v", x)),
    ("Option", FOpt(Some(1.5f)), classOf[FOpt], x => doc("v", x)),
    ("List", FList(List(1.5f)), classOf[FList], x => doc("v", arr(x))),
    ("Vector", FVec(Vector(1.5f)), classOf[FVec], x => doc("v", arr(x))),
    ("Set", FSet(Set(1.5f)), classOf[FSet], x => doc("v", arr(x))),
    ("Map", FMap(Map("k" -> 1.5f)), classOf[FMap], x => doc("v", doc("k", x))),
    ("Option[List]", FOptList(Some(List(1.5f))), classOf[FOptList], x => doc("v", arr(x))),
    ("List[List]", FListList(List(List(1.5f))), classOf[FListList], x => doc("v", arr(arr(x)))),
    ("Map[List]", FMapList(Map("k" -> List(1.5f))), classOf[FMapList], x => doc("v", doc("k", arr(x)))),
    ("nested case class", FOuter(FInner(1.5f)), classOf[FOuter], x => doc("v", doc("f", x))),
    ("Option[case class]", FOptInner(Some(FInner(1.5f))), classOf[FOptInner], x => doc("v", doc("f", x))),
    ("List[case class]", FListInner(List(FInner(1.5f))), classOf[FListInner], x => doc("v", arr(doc("f", x)))),
    ("Map beside sibling 'count'", FSib("x", Map("count" -> 1.5f)), classOf[FSib], x => new BsonDocument("count", new BsonString("x")).append("v", doc("count", x)))
  )

  def main(args: Array[String]): Unit =
    println(s"@@ env | java ${System.getProperty("java.version")}")
    for (sn, reg) <- scenarios do
      println(s"@@ registry | $sn | float -> ${show(Try(reg.get(classOf[Float]).getClass.getName))} | java.lang.Float -> ${show(Try(reg.get(classOf[java.lang.Float]).getClass.getName))}")
      for (pn, v, c, shape) <- positions do
        val e = enc(reg, v)
        val rt = e.flatMap(d => dec(reg, c.asInstanceOf[Class[Any]], d))
        println(s"@@ enc | $sn | $pn | ${e.fold(x => "FAIL " + chain(x), _.toJson)} | roundtrip ${show(rt)}")
        for (in, bv) <- List("F-string" -> new BsonString("F:1.5"), "B-string" -> new BsonString("B:1.5"), "double" -> new BsonDouble(1.5)) do
          println(s"@@ dec | $sn | $pn | from $in | ${show(dec(reg, c.asInstanceOf[Class[Any]], shape(bv)))}")
end T6
