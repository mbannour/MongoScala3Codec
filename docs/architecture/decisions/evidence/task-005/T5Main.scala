package t5

import java.util.UUID
import scala.util.{Failure, Success, Try}
import scala.jdk.CollectionConverters.*

import org.bson.*
import org.bson.codecs.{Codec, UuidCodec, ValueCodecProvider, BsonValueCodecProvider}
import org.bson.codecs.jsr310.Jsr310CodecProvider
import org.bson.codecs.configuration.{CodecRegistries, CodecRegistry}
import org.bson.types.{Decimal128, ObjectId}
import org.mongodb.scala.MongoClient
import org.mongodb.scala.model.Filters

import _root_.io.github.mbannour.mongo.codecs.{BsonCodec, CodecConfig, CodecTestKit, EnumValueCodecProvider, RegistryBuilder}
import _root_.io.github.mbannour.mongo.codecs.RegistryBuilder.{*, given}
import t5.M.*

object T5Main:
  def chain(t: Throwable): String =
    Iterator.iterate(t)(_.getCause).takeWhile(_ != null).map(e => s"${e.getClass.getSimpleName}: ${String.valueOf(e.getMessage).take(110)}").mkString(" <- ")
  def show(t: Try[?]): String = t match
    case Success(v) => String.valueOf(v)
    case Failure(e) => "FAIL " + chain(e)
  def p(tag: String, msg: String): Unit = println(s"@@ $tag | $msg")

  val bsonDefaults: CodecRegistry = CodecRegistries.fromProviders(
    new ValueCodecProvider(), new BsonValueCodecProvider(), new Jsr310CodecProvider(),
    org.mongodb.scala.bson.codecs.IterableCodecProvider()
  )
  val driverDefault: CodecRegistry = MongoClient.DEFAULT_CODEC_REGISTRY
  def uuidCodec(r: UuidRepresentation): CodecRegistry =
    CodecRegistries.fromRegistries(CodecRegistries.fromCodecs(new UuidCodec(r)), driverDefault)

  inline def build[T <: Tuple](base: CodecRegistry): CodecRegistry = RegistryBuilder.from(base).registerAll[T].build

  def kit[T](reg: CodecRegistry, c: Class[T]) = CodecTestKit(reg.get(c))
  def enc[T](reg: CodecRegistry, c: Class[T], v: T): Try[BsonDocument] = Try(kit(reg, c).encode(v))
  def dec[T](reg: CodecRegistry, c: Class[T], d: BsonDocument): Try[T] = Try(kit(reg, c).decode(d))

  val u = UUID.fromString("123e4567-e89b-12d3-a456-426614174000")
  val std = new BsonBinary(u, UuidRepresentation.STANDARD)
  val legacy = new BsonBinary(u, UuidRepresentation.JAVA_LEGACY)

  def d1(): Unit =
    val regs = List(
      "bsonProviders" -> bsonDefaults,
      "DEFAULT_CODEC_REGISTRY" -> driverDefault,
      "UuidCodec(STANDARD)" -> uuidCodec(UuidRepresentation.STANDARD),
      "UuidCodec(JAVA_LEGACY)" -> uuidCodec(UuidRepresentation.JAVA_LEGACY),
      "withUuidRepresentation(DEFAULT,STANDARD) as base" -> CodecRegistries.withUuidRepresentation(driverDefault, UuidRepresentation.STANDARD)
    )
    for (name, base) <- regs do
      val r = build[(UDirect, UOpt, UList, UVec, USet, UMap, UOptList, UListList)](base)
      p("D01 enc", s"$name | direct ${show(enc(r, classOf[UDirect], UDirect(u)))}")
      p("D01 enc", s"$name | Option ${show(enc(r, classOf[UOpt], UOpt(Some(u))))}")
      p("D01 enc", s"$name | List ${show(enc(r, classOf[UList], UList(List(u))))}")
      p("D01 enc", s"$name | Vector ${show(enc(r, classOf[UVec], UVec(Vector(u))))}")
      p("D01 enc", s"$name | Set ${show(enc(r, classOf[USet], USet(Set(u))))}")
      p("D01 enc", s"$name | Map ${show(enc(r, classOf[UMap], UMap(Map("k" -> u))))}")
      p("D01 enc", s"$name | Option[List] ${show(enc(r, classOf[UOptList], UOptList(Some(List(u)))))}")
      p("D01 enc", s"$name | List[List] ${show(enc(r, classOf[UListList], UListList(List(List(u)))))}")
      for (vn, bv) <- List("string" -> BsonString(u.toString), "binary4" -> std, "binary3(java)" -> legacy) do
        p("D01 dec", s"$name | direct from $vn ${show(dec(r, classOf[UDirect], BsonDocument("u", bv)))}")
        p("D01 dec", s"$name | Option from $vn ${show(dec(r, classOf[UOpt], BsonDocument("u", bv)))}")
        p("D01 dec", s"$name | List from $vn ${show(dec(r, classOf[UList], BsonDocument("u", BsonArray(java.util.List.of(bv)))))}")
        p("D01 dec", s"$name | List[List] from $vn ${show(dec(r, classOf[UListList], BsonDocument("u", BsonArray(java.util.List.of(BsonArray(java.util.List.of(bv)))))))}")
      p("D01 dec", s"$name | List mixed [string, binary4] ${show(dec(r, classOf[UList], BsonDocument("u", BsonArray(java.util.List.of(BsonString(u.toString), std)))))}")
      p("D01 query", s"$name | Filters.eq(u, uuid) ${show(Try(Filters.eq("u", u).toBsonDocument(classOf[BsonDocument], r)))}")
    // Registry wrapped AFTER building (what MongoClientSettings.uuidRepresentation / withCodecRegistry do to the user's registry)
    val built = build[(UDirect, UOpt, UList)](driverDefault)
    val wrapped = CodecRegistries.withUuidRepresentation(built, UuidRepresentation.STANDARD)
    p("D01 wrapped", s"withUuidRepresentation(built,STANDARD) | direct ${show(enc(wrapped, classOf[UDirect], UDirect(u)))}")
    p("D01 wrapped", s"withUuidRepresentation(built,STANDARD) | Option ${show(enc(wrapped, classOf[UOpt], UOpt(Some(u))))}")
    p("D01 wrapped", s"withUuidRepresentation(built,STANDARD) | Filters.eq ${show(Try(Filters.eq("u", u).toBsonDocument(classOf[BsonDocument], wrapped)))}")
    p("D01 wrapped", s"withUuidRepresentation(built,STANDARD) | Filters.eq(u, uuid.toString) ${show(Try(Filters.eq("u", u.toString).toBsonDocument(classOf[BsonDocument], wrapped)))}")

  def d2(): Unit =
    val r = build[(NByte, NShort, NChar, NInt, NLong, NFloat, NDouble, NByteL, NCharL, NCharLL, NCharO, NIntL)](bsonDefaults)
    val inputs: List[(String, BsonValue)] = List(
      "i32 127" -> BsonInt32(127), "i32 128" -> BsonInt32(128), "i32 -129" -> BsonInt32(-129), "i32 300" -> BsonInt32(300),
      "i32 65535" -> BsonInt32(65535), "i32 65536" -> BsonInt32(65536), "i32 -1" -> BsonInt32(-1), "i32 70000" -> BsonInt32(70000),
      "i64 5" -> BsonInt64(5L), "i64 300" -> BsonInt64(300L), "i64 2^40" -> BsonInt64(1L << 40),
      "dbl 5.0" -> BsonDouble(5.0), "dbl 5.5" -> BsonDouble(5.5), "dbl 300.0" -> BsonDouble(300.0), "dbl NaN" -> BsonDouble(Double.NaN),
      "dbl Inf" -> BsonDouble(Double.PositiveInfinity), "dbl 1e39" -> BsonDouble(1e39), "dbl 2^60" -> BsonDouble(math.pow(2, 60)),
      "dec 5" -> BsonDecimal128(Decimal128.parse("5")), "dec 5.5" -> BsonDecimal128(Decimal128.parse("5.5")),
      "dec 300" -> BsonDecimal128(Decimal128.parse("300")),
      "str \"5\"" -> BsonString("5"), "str \"x\"" -> BsonString("x"), "bool true" -> BsonBoolean.TRUE, "null" -> BsonNull.VALUE
    )
    val targets: List[(String, BsonDocument => Try[Any])] = List(
      "Byte" -> (d => dec(r, classOf[NByte], d)), "Short" -> (d => dec(r, classOf[NShort], d)), "Char" -> (d => dec(r, classOf[NChar], d)),
      "Int" -> (d => dec(r, classOf[NInt], d)), "Long" -> (d => dec(r, classOf[NLong], d)), "Float" -> (d => dec(r, classOf[NFloat], d)),
      "Double" -> (d => dec(r, classOf[NDouble], d))
    )
    for (tn, f) <- targets; (in, bv) <- inputs do p("D02 dec", s"$tn <- $in | ${show(f(BsonDocument("v", bv)))}")
    for (in, bv) <- inputs.take(12) do
      p("D02 decList", s"List[Byte] <- [$in] | ${show(dec(r, classOf[NByteL], BsonDocument("v", BsonArray(java.util.List.of(bv)))))}")
      p("D02 decList", s"List[Int] <- [$in] | ${show(dec(r, classOf[NIntL], BsonDocument("v", BsonArray(java.util.List.of(bv)))))}")
    p("D02 char", s"direct encode 'x' | ${show(enc(r, classOf[NChar], NChar('x')))}")
    p("D02 char", s"Option[Char] encode | ${show(enc(r, classOf[NCharO], NCharO(Some('x'))))}")
    p("D02 char", s"List[Char] encode | ${show(enc(r, classOf[NCharL], NCharL(List('x'))))}")
    p("D02 char", s"List[List[Char]] encode | ${show(enc(r, classOf[NCharLL], NCharLL(List(List('x')))))}")
    p("D02 char", s"List[List[Char]] round trip | ${show(enc(r, classOf[NCharLL], NCharLL(List(List('x')))).flatMap(d => dec(r, classOf[NCharLL], d)))}")
    p("D02 char", s"direct Char <- str \"x\" | ${show(dec(r, classOf[NChar], BsonDocument("v", BsonString("x"))))}")
    p("D02 char", s"List[List[Char]] <- [[120]] | ${show(dec(r, classOf[NCharLL], BsonDocument.parse("""{"v": [[120]]}""")))}")

  def d3(): Unit =
    val r = build[(OL, OV, OS, OM, Leaf, OLeafL, OO, SomeNull)](bsonDefaults)
    p("D03", s"List[Option[Int]] encode Some only | ${show(enc(r, classOf[OL], OL(List(Some(1)))))}")
    p("D03", s"List[Option[Int]] decode [1,null] | ${show(dec(r, classOf[OL], BsonDocument.parse("""{"v":[1,null]}""")).map(x => x.v.map(e => (e: Any) match { case null => "null"; case o => s"${o}:${o.getClass.getSimpleName}" })))}")
    p("D03", s"Vector[Option[Int]] decode [1,null] | ${show(dec(r, classOf[OV], BsonDocument.parse("""{"v":[1,null]}""")).map(_.v.map(e => String.valueOf(e: Any))))}")
    p("D03", s"Set[Option[Int]] decode [1,null] | ${show(dec(r, classOf[OS], BsonDocument.parse("""{"v":[1,null]}""")).map(_.v.map(e => String.valueOf(e: Any))))}")
    p("D03", s"Map[String,Option[Int]] decode {a:1,b:null} | ${show(dec(r, classOf[OM], BsonDocument.parse("""{"v":{"a":1,"b":null}}""")).map(_.v.map((k, e) => k -> String.valueOf(e: Any))))}")
    p("D03", s"Map[String,Option[Int]] decode {} | ${show(dec(r, classOf[OM], BsonDocument.parse("""{"v":{}}""")))}")
    p("D03", s"List[Option[Leaf]] decode [{x:1},null] | ${show(dec(r, classOf[OLeafL], BsonDocument.parse("""{"v":[{"x":1},null]}""")).map(_.v.map(e => String.valueOf(e: Any))))}")
    p("D03", s"List[Option[Leaf]] encode | ${show(enc(r, classOf[OLeafL], OLeafL(List(Some(Leaf(1))))))}")
    p("D03", s"Option[Option[Int]] encode Some(Some(1)) | ${show(enc(r, classOf[OO], OO(Some(Some(1)))))}")
    p("D03", s"Option[Option[Int]] encode Some(None) | ${show(enc(r, classOf[OO], OO(Some(None))))}")
    p("D03", s"Option[Option[Int]] encode None | ${show(enc(r, classOf[OO], OO(None)))}")
    p("D03", s"Option[Option[Int]] decode {v:1} | ${show(dec(r, classOf[OO], BsonDocument.parse("""{"v":1}""")).map(x => String.valueOf(x.v: Any)))}")
    p("D03", s"Option[Option[Int]] decode {v:null} | ${show(dec(r, classOf[OO], BsonDocument.parse("""{"v":null}""")))}")
    p("D03", s"Option[String] encode Some(null) | ${show(enc(r, classOf[SomeNull], SomeNull(Some(null))))}")
    val ign = RegistryBuilder.from(bsonDefaults).ignoreNone.registerAll[(OL, OM)].build
    p("D03", s"ignoreNone List[Option[Int]] encode List(None) | ${show(enc(ign, classOf[OL], OL(List(None))))}")

  def d5(): Unit =
    for (pol, r) <- List(
        "Encode(default)" -> build[(OptDefSome, OptDefNone, OptNoDef, PlainDef, PlainNoDef, StrDef, InnerDef, OuterDef)](bsonDefaults),
        "Ignore" -> RegistryBuilder.from(bsonDefaults).ignoreNone.registerAll[(OptDefSome, OptDefNone, OptNoDef, PlainDef, PlainNoDef, StrDef, InnerDef, OuterDef)].build
      )
    do
      for (in, d) <- List("{}" -> "{}", "{o:null}" -> """{"o":null}""", "{o:7}" -> """{"o":7}""", "{o:\"x\"}" -> """{"o":"x"}""") do
        p("D05", s"$pol | OptDefSome <- $in | ${show(dec(r, classOf[OptDefSome], BsonDocument.parse(d)))}")
        p("D05", s"$pol | OptDefNone <- $in | ${show(dec(r, classOf[OptDefNone], BsonDocument.parse(d)))}")
        p("D05", s"$pol | OptNoDef <- $in | ${show(dec(r, classOf[OptNoDef], BsonDocument.parse(d)))}")
      p("D05", s"$pol | OptDefSome(None) encode | ${show(enc(r, classOf[OptDefSome], OptDefSome(None)))}")
      p("D05", s"$pol | OptDefSome(None) round trip | ${show(enc(r, classOf[OptDefSome], OptDefSome(None)).flatMap(d => dec(r, classOf[OptDefSome], d)))}")
      for (in, d) <- List("{}" -> "{}", "{n:null}" -> """{"n":null}""", "{n:\"x\"}" -> """{"n":"x"}""") do
        p("D05", s"$pol | PlainDef <- $in | ${show(dec(r, classOf[PlainDef], BsonDocument.parse(d)))}")
        p("D05", s"$pol | PlainNoDef <- $in | ${show(dec(r, classOf[PlainNoDef], BsonDocument.parse(d)))}")
      p("D05", s"$pol | StrDef <- {s:null} | ${show(dec(r, classOf[StrDef], BsonDocument.parse("""{"s":null}""")).map(x => String.valueOf(x.s)))}")
      p("D05", s"$pol | OuterDef <- {inner:{}} | ${show(dec(r, classOf[OuterDef], BsonDocument.parse("""{"inner":{}}""")))}")

  def d6(): Unit =
    val withString = RegistryBuilder.from(bsonDefaults).withProvider(EnumValueCodecProvider.forStringEnum[Level]).registerAll[(Ann, NoAnn)].build
    p("D06", s"forStringEnum | Ann(Hi) encode | ${show(enc(withString, classOf[Ann], Ann(Level.Hi)))}")
    p("D06", s"forStringEnum | NoAnn(Hi) encode | ${show(enc(withString, classOf[NoAnn], NoAnn(Level.Hi)))}")
    p("D06", s"forStringEnum | Ann <- \"H\" | ${show(dec(withString, classOf[Ann], BsonDocument.parse("""{"level":"H"}""")))}")
    p("D06", s"forStringEnum | Ann <- \"Hi\" | ${show(dec(withString, classOf[Ann], BsonDocument.parse("""{"level":"Hi"}""")))}")
    val withOrd = RegistryBuilder.from(bsonDefaults).withProvider(EnumValueCodecProvider.forOrdinalEnum[Level]).registerAll[(Ann, NoAnn)].build
    p("D06", s"forOrdinalEnum | Ann(Hi) encode | ${show(enc(withOrd, classOf[Ann], Ann(Level.Hi)))}")
    p("D06", s"forOrdinalEnum | Ann <- 1 | ${show(dec(withOrd, classOf[Ann], BsonDocument.parse("""{"level":1}""")))}")
    given Codec[String] = new org.bson.codecs.StringCodec()
    val custom = RegistryBuilder.from(bsonDefaults)
      .withProvider(EnumValueCodecProvider[Level, String](_.code, s => Level.values.find(_.code == s).get))
      .registerAll[(Ann, NoAnn)].build
    p("D06", s"documented custom provider | Ann(Hi) encode | ${show(enc(custom, classOf[Ann], Ann(Level.Hi)))}")
    p("D06", s"documented custom provider | Ann <- \"H\" | ${show(dec(custom, classOf[Ann], BsonDocument.parse("""{"level":"H"}""")))}")
    val none = Try(RegistryBuilder.from(bsonDefaults).registerAll[(Ann, NoAnn)].build)
    p("D06", s"no enum provider | build | ${show(none.map(_ => "built"))}")
    none.foreach { r =>
      p("D06", s"no enum provider | Ann(Hi) encode | ${show(enc(r, classOf[Ann], Ann(Level.Hi)))}")
      p("D06", s"no enum provider | Ann <- \"H\" | ${show(dec(r, classOf[Ann], BsonDocument.parse("""{"level":"H"}""")))}")
    }

  def d7(): Unit =
    given CodecConfig = CodecConfig()
    def k[T](c: Codec[T]) = CodecTestKit(c)
    val flat = BsonCodec.derived[DFlat].toCodec
    val v = DFlat("a", 1, Some(2), List("x"), Map("k" -> 3), u)
    p("D07", s"flat (String, Int, Option[Int], List[String], Map, UUID) encode | ${show(Try(k(flat).encode(v)))}")
    p("D07", s"flat round trip | ${show(Try(k(flat).decode(k(flat).encode(v))))}")
    p("D07", s"ObjectId encode | ${show(Try(k(BsonCodec.derived[DOid].toCodec).encode(DOid(new ObjectId("507f1f77bcf86cd799439011")))))}")
    p("D07", s"ObjectId decode | ${show(Try(k(BsonCodec.derived[DOid].toCodec).decode(BsonDocument.parse("""{"_id":{"$oid":"507f1f77bcf86cd799439011"}}"""))))}")
    p("D07", s"nested encode | ${show(Try(k(BsonCodec.derived[DOuter].toCodec).encode(DOuter(DInner(1)))))}")
    p("D07", s"nested decode | ${show(Try(k(BsonCodec.derived[DOuter].toCodec).decode(BsonDocument.parse("""{"inner":{"x":1}}"""))))}")
    p("D07", s"Instant encode | ${show(Try(k(BsonCodec.derived[DInstant].toCodec).encode(DInstant(java.time.Instant.EPOCH))))}")
    p("D07", s"enum encode | ${show(Try(k(BsonCodec.derived[DEnum].toCodec).encode(DEnum(Level.Hi))))}")
    val viaRegistry = RegistryBuilder.from(driverDefault).registerAll[(DOid, DInner, DOuter)].build
    p("D07", s"same models via RegistryBuilder: ObjectId | ${show(enc(viaRegistry, classOf[DOid], DOid(new ObjectId("507f1f77bcf86cd799439011"))))}")
    p("D07", s"same models via RegistryBuilder: nested | ${show(enc(viaRegistry, classOf[DOuter], DOuter(DInner(1))))}")


  def d3b(): Unit =
    val r = build[(OL, OM, NChar)](bsonDefaults)
    p("D03b", s"List[Option[Int]] <- [1,null] raw | ${show(dec(r, classOf[OL], BsonDocument.parse("""{"v":[1,null]}""")).map(x => x.v.asInstanceOf[List[Any]].map(e => if e == null then "null" else s"$e:${e.getClass.getSimpleName}")))}")
    p("D03b", s"Map[String,Option[Int]] <- {a:1,b:null} raw | ${show(dec(r, classOf[OM], BsonDocument.parse("""{"v":{"a":1,"b":null}}""")).map(x => x.v.asInstanceOf[Map[String, Any]].map((k, e) => k -> (if e == null then "null" else s"$e:${e.getClass.getSimpleName}"))))}")
    p("D03b", s"List[Option[Int]] <- [1] then .head.isDefined | ${show(dec(r, classOf[OL], BsonDocument.parse("""{"v":[1]}""")).map(_.v.head.isDefined))}")
    p("D03b", s"Char <- \"xy\" | ${show(dec(r, classOf[NChar], BsonDocument.parse("""{"v":"xy"}""")))}")
    p("D03b", s"Char <- \"\" | ${show(dec(r, classOf[NChar], BsonDocument.parse("""{"v":""}""")))}")

  def main(args: Array[String]): Unit =
    println(s"@@ env | java ${System.getProperty("java.version")}")
    for (n, f) <- List("d1" -> (() => d1()), "d2" -> (() => d2()), "d3" -> (() => d3()), "d5" -> (() => d5()), "d6" -> (() => d6()), "d7" -> (() => d7()), "d3b" -> (() => d3b())) do
      try f() catch case e: Throwable => p("SECTION-ERROR", s"$n ${chain(e)}")
end T5Main
