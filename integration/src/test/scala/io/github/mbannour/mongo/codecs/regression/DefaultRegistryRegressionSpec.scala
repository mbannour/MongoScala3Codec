package io.github.mbannour.mongo.codecs.regression

import java.time.Instant
import java.util.UUID

import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal

import com.dimafeng.testcontainers.{ForAllTestContainer, MongoDBContainer}
import org.bson.codecs.{Codec, DecoderContext, EncoderContext}
import org.bson.codecs.configuration.{CodecRegistries, CodecRegistry}
import org.bson.types.{Decimal128, ObjectId}
import org.bson.{BsonDocument, BsonDouble, BsonInt32, BsonReader, BsonString, BsonType, BsonWriter}
import org.mongodb.scala.*
import org.mongodb.scala.model.Filters
import org.scalatest.concurrent.ScalaFutures
import org.scalatest.exceptions.TestPendingException
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.time.{Millis, Seconds, Span}

import io.github.mbannour.mongo.codecs.{CodecTestKit, RegistryBuilder}
import io.github.mbannour.mongo.codecs.RegistryBuilder.{*, given}

object DefaultRegistryRegressionModels:
  final case class AllScalars(
      _id: ObjectId,
      s: String,
      i: Int,
      l: Long,
      d: Double,
      f: Float,
      b: Boolean,
      by: Byte,
      sh: Short,
      c: Char,
      u: UUID,
      oid: ObjectId,
      dec: java.math.BigDecimal,
      t: Instant
  )
  final case class Nested(
      _id: ObjectId,
      optList: Option[List[Int]],
      listList: List[List[Int]],
      mapList: Map[String, List[Int]],
      mapMap: Map[String, Map[String, Int]]
  )
  final case class UuidDirect(_id: ObjectId, v: UUID)
  final case class UuidOption(_id: ObjectId, v: Option[UUID])
  final case class FloatList(_id: ObjectId, v: List[Float])
  final case class FloatContainers(_id: ObjectId, o: Option[Float], l: List[Float], s: Set[Float], m: Map[String, Float])
  final case class MapKeyClash(_id: ObjectId, count: String, m: Map[String, Int])
  final case class MapKeyClashCompatible(_id: ObjectId, count: Long, m: Map[String, Int])
  final case class FloatCustom(_id: ObjectId, d: Float, o: Option[Float], l: List[Float], m: Map[String, Float], ll: List[List[Float]])

  /** An application codec for the primitive `float` class (TASK-006). It writes a tagged string so that its use is visible. */
  object PrimitiveFloatTag extends Codec[Float]:
    override def encode(writer: BsonWriter, value: Float, ctx: EncoderContext): Unit = writer.writeString(s"p$value")
    override def decode(reader: BsonReader, ctx: DecoderContext): Float = reader.readString().drop(1).toFloat
    override def getEncoderClass: Class[Float] = classOf[Float]

  /** The matching codec for `java.lang.Float`, which decoding and the driver's nested collection codecs look up. */
  object BoxedFloatTag extends Codec[java.lang.Float]:
    override def encode(writer: BsonWriter, value: java.lang.Float, ctx: EncoderContext): Unit = writer.writeString(s"b$value")
    override def decode(reader: BsonReader, ctx: DecoderContext): java.lang.Float = java.lang.Float.valueOf(reader.readString().drop(1))
    override def getEncoderClass: Class[java.lang.Float] = classOf[java.lang.Float]
end DefaultRegistryRegressionModels

/** Regression checks that need what the unit module cannot have: `MongoClient.DEFAULT_CODEC_REGISTRY` (it lives in mongo-scala-driver) and
  * a real server round trip. The unit-module matrix (`BsonPositionMatrixSpec`) uses an equivalent registry assembled from `org.bson`
  * providers; this spec confirms that the findings reproduce identically with the driver's own default.
  *
  * Statuses follow `docs/architecture/BSON_TEST_COVERAGE_MATRIX.md`. This module does not see the unit module's test classes, so the
  * `knownDefect` marker is repeated here in minimal form, with the same three outcomes (recorded failure → pending; other failure →
  * rethrown; pass → fail).
  */
class DefaultRegistryRegressionSpec extends AnyFlatSpec with ForAllTestContainer with Matchers with ScalaFutures:
  import DefaultRegistryRegressionModels.*

  implicit val defaultPatience: PatienceConfig = PatienceConfig(timeout = Span(60, Seconds), interval = Span(500, Millis))

  override val container: MongoDBContainer = MongoDBContainer("mongo:6.0.19")

  private lazy val client: MongoClient = MongoClient(s"mongodb://${container.containerIpAddress}:${container.mappedPort(27017)}")

  private val base: CodecRegistry = MongoClient.DEFAULT_CODEC_REGISTRY

  private lazy val registry: CodecRegistry =
    RegistryBuilder
      .from(base)
      .registerAll[(AllScalars, Nested, UuidDirect, UuidOption, FloatList, FloatContainers, MapKeyClash, MapKeyClashCompatible)]
      .build

  private def collection[T](name: String)(using ct: scala.reflect.ClassTag[T]): MongoCollection[T] =
    client.getDatabase("regression_db").withCodecRegistry(registry).getCollection[T](name)

  private lazy val customFloatRegistry: CodecRegistry =
    RegistryBuilder
      .from(CodecRegistries.fromRegistries(CodecRegistries.fromCodecs(PrimitiveFloatTag, BoxedFloatTag), base))
      .register[FloatCustom]
      .build

  private def raw(name: String): MongoCollection[BsonDocument] =
    client.getDatabase("regression_db").getCollection[BsonDocument](name)

  private def knownDefect(findingId: String, message: String*)(body: => Any): Unit =
    val failure =
      try
        body
        None
      catch
        case p: TestPendingException => throw p
        case NonFatal(e)             => Some(e)
    failure match
      case None => fail(s"$findingId no longer reproduces: the assertion now passes. Replace knownDefect with the plain assertion.")
      case Some(e) if Iterator.iterate[Throwable](e)(_.getCause).takeWhile(_ != null).exists { t =>
            val m = String.valueOf(t.getMessage); message.forall(m.contains)
          } =>
        pending
      case Some(e) => throw e
  end knownDefect

  "Direct scalar fields [REFERENCE]" should "survive a server round trip with the documented BSON types under the driver default registry" in {
    val value = AllScalars(
      new ObjectId(),
      "s",
      Int.MaxValue,
      Long.MaxValue,
      -0.25,
      1.5f,
      true,
      Byte.MinValue,
      Short.MaxValue,
      'é',
      UUID.fromString("123e4567-e89b-12d3-a456-426614174000"),
      new ObjectId("507f1f77bcf86cd799439011"),
      new java.math.BigDecimal("12.34"),
      Instant.ofEpochMilli(-5000)
    )
    collection[AllScalars]("scalars").insertOne(value).toFuture().futureValue
    collection[AllScalars]("scalars").find(Filters.equal("_id", value._id)).head().futureValue shouldBe value

    val stored = raw("scalars").find(Filters.equal("_id", value._id)).head().futureValue
    Map(
      "s" -> BsonType.STRING,
      "i" -> BsonType.INT32,
      "l" -> BsonType.INT64,
      "d" -> BsonType.DOUBLE,
      "f" -> BsonType.DOUBLE,
      "b" -> BsonType.BOOLEAN,
      "by" -> BsonType.INT32,
      "sh" -> BsonType.INT32,
      "c" -> BsonType.INT32,
      "u" -> BsonType.STRING,
      "oid" -> BsonType.OBJECT_ID,
      "dec" -> BsonType.DECIMAL128,
      "t" -> BsonType.DATE_TIME
    ).foreach { (field, expected) => withClue(field)(stored.get(field).getBsonType shouldBe expected) }
    stored.getDecimal128("dec").getValue shouldBe Decimal128.parse("12.34")
  }

  "Nested containers [REFERENCE]" should "survive a server round trip under the driver default registry" in {
    val value = Nested(new ObjectId(), Some(List(1, 2)), List(List(1), Nil), Map("a" -> List(1, 2)), Map("a" -> Map("b" -> 1)))
    collection[Nested]("nested").insertOne(value).toFuture().futureValue
    collection[Nested]("nested").find(Filters.equal("_id", value._id)).head().futureValue shouldBe value
  }

  "F-02 [REFERENCE]" should "store a direct UUID field as a BSON string under the driver default registry" in {
    val value = UuidDirect(new ObjectId(), UUID.fromString("123e4567-e89b-12d3-a456-426614174000"))
    CodecTestKit(registry.get(classOf[UuidDirect])).encode(value).get("v") shouldBe BsonString("123e4567-e89b-12d3-a456-426614174000")
  }

  "F-02 [DECISION_REQUIRED]" should "store Option[UUID] under the driver default registry (candidate: as the direct field does)" in {
    knownDefect("F-02", "No codec found for type: java.util.UUID") {
      val value = UuidOption(new ObjectId(), Some(UUID.fromString("123e4567-e89b-12d3-a456-426614174000")))
      collection[UuidOption]("uuid").insertOne(value).toFuture().futureValue
      collection[UuidOption]("uuid").find(Filters.equal("_id", value._id)).head().futureValue shouldBe value
    }
  }

  // Fixed by TASK-004 (MSC-P0-03); formerly [KNOWN_FAILURE], pending on "No codec found for type: float".
  "F-01 [FIXED]" should "store List[Float] under the driver default registry" in {
    val value = FloatList(new ObjectId(), List(1.5f))
    collection[FloatList]("floats").insertOne(value).toFuture().futureValue
    collection[FloatList]("floats").find(Filters.equal("_id", value._id)).head().futureValue shouldBe value
  }

  it should "store Float in Option, List, Set and Map values as BSON doubles widened like a direct Float field" in {
    // 0.1f is not exact in decimal: its stored double is the binary widening 0.10000000149011612, not 0.1.
    val value = FloatContainers(new ObjectId(), Some(0.1f), List(-0.0f, Float.MaxValue), Set(1.5f), Map("o" -> -2.25f))
    collection[FloatContainers]("floats").insertOne(value).toFuture().futureValue

    val stored = raw("floats").find(Filters.equal("_id", value._id)).head().futureValue
    stored.get("o") shouldBe BsonDouble(0.1f.toDouble)
    stored.getDouble("o").getValue shouldBe 0.10000000149011612
    stored.getArray("l").getValues.asScala.map(_.getBsonType).toList shouldBe List(BsonType.DOUBLE, BsonType.DOUBLE)
    java.lang.Double.doubleToRawLongBits(stored.getArray("l").get(0).asDouble.getValue) shouldBe java.lang.Double.doubleToRawLongBits(-0.0d)
    stored.getArray("l").get(1) shouldBe BsonDouble(3.4028234663852886e38)
    stored.getArray("s").get(0) shouldBe BsonDouble(1.5)
    stored.getDocument("m").get("o") shouldBe BsonDouble(-2.25)

    val found = collection[FloatContainers]("floats").find(Filters.equal("_id", value._id)).head().futureValue
    found shouldBe value
    found.l.asInstanceOf[List[Any]].map(_.getClass) shouldBe List(classOf[java.lang.Float], classOf[java.lang.Float])
    java.lang.Float.floatToRawIntBits(found.l.head) shouldBe java.lang.Float.floatToRawIntBits(-0.0f)
  }

  // TASK-006: TASK-004 had stopped consulting an application codec for primitive `float`; v1.0.1 used it, and so does the fix.
  it should "keep writing Float in Option, List and Map values with an application codec registered for primitive float" in {
    val value = FloatCustom(new ObjectId(), 1.5f, Some(1.5f), List(1.5f), Map("k" -> 1.5f), List(List(1.5f)))
    val coll = client.getDatabase("regression_db").withCodecRegistry(customFloatRegistry).getCollection[FloatCustom]("custom_floats")
    coll.insertOne(value).toFuture().futureValue

    val stored = raw("custom_floats").find(Filters.equal("_id", value._id)).head().futureValue
    stored.get("d") shouldBe BsonDouble(1.5)
    stored.get("o") shouldBe BsonString("p1.5")
    stored.getArray("l").get(0) shouldBe BsonString("p1.5")
    stored.getDocument("m").get("k") shouldBe BsonString("p1.5")
    stored.getArray("ll").get(0).asArray.get(0) shouldBe BsonString("b1.5")

    coll.find(Filters.equal("_id", value._id)).head().futureValue shouldBe value
  }

  // Fixed by TASK-003 (MSC-P0-02); formerly [KNOWN_FAILURE], pending on "readString can only be called when CurrentBSONType is STRING".
  "F-04 [FIXED]" should "read back from the server a document whose map key equals a sibling field name" in {
    val value = MapKeyClash(new ObjectId(), "x", Map("count" -> 5))
    collection[MapKeyClash]("clash").insertOne(value).toFuture().futureValue
    raw("clash").find(Filters.equal("_id", value._id)).head().futureValue.get("m") shouldBe BsonDocument("count", BsonInt32(5))
    collection[MapKeyClash]("clash").find(Filters.equal("_id", value._id)).head().futureValue shouldBe value
  }

  it should "read back map values with the map's runtime type when the sibling's type could also read them" in {
    val value = MapKeyClashCompatible(new ObjectId(), 7L, Map("count" -> 5))
    collection[MapKeyClashCompatible]("clash").insertOne(value).toFuture().futureValue
    val found = collection[MapKeyClashCompatible]("clash").find(Filters.equal("_id", value._id)).head().futureValue
    found shouldBe value
    found.m.asInstanceOf[Map[String, Any]]("count").getClass shouldBe classOf[java.lang.Integer]
  }
end DefaultRegistryRegressionSpec
