package io.github.mbannour.mongo.codecs.regression

import java.util.concurrent.atomic.AtomicInteger

import scala.jdk.CollectionConverters.*

import org.bson.codecs.configuration.{CodecConfigurationException, CodecRegistries, CodecRegistry}
import org.bson.codecs.{Codec, DecoderContext, EncoderContext}
import org.bson.{
  BsonArray,
  BsonDocument,
  BsonDocumentReader,
  BsonDocumentWriter,
  BsonDouble,
  BsonInvalidOperationException,
  BsonString,
  BsonValue
}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import io.github.mbannour.mongo.codecs.RegistryBuilder
import io.github.mbannour.mongo.codecs.RegistryBuilder$package.RegistryBuilder.*
import io.github.mbannour.mongo.codecs.regression.FloatCustomCodecModels.*

/** TASK-006: a user codec for `Float` keeps the representation it had in v1.0.1, while the TASK-004 (F-01) fix stays in force wherever
  * v1.0.1 failed.
  *
  * Historical baseline, reproduced on the published `mongoscala3codec_3:1.0.1` jar and on the `v1.0.1` tag sources: for `Option[Float]`,
  * single-level `List`/`Vector`/`Set`/`Seq` elements and `Map[String, Float]` values, the writer looked up the PRIMITIVE `float` class.
  * That lookup fails in every driver registry (the driver's `FloatCodec` is keyed by `java.lang.Float`), so those positions failed unless
  * the user had registered a `float` codec, in which case that codec wrote the value. A direct `Float` field was always a BSON double
  * (registry not consulted), and nested collections went through the driver's collection codecs, which look up `java.lang.Float`.
  *
  * TASK-004 made those positions write a BSON double unconditionally, which also replaced the output of a registered `float` codec and
  * bypassed a `float` codec that refused a value. Tests whose name ends in "(v1.0.1 behavior restored)" failed against the TASK-004 tree
  * and pass on v1.0.1 and on the corrected tree; tests ending in "(TASK-004 fix retained)" fail on v1.0.1 by design (those positions did
  * not encode there). Expected documents are written by hand.
  */
class FloatCustomCodecCompatibilitySpec extends AnyFlatSpec with Matchers:

  private inline def build(base: CodecRegistry): CodecRegistry =
    RegistryBuilder
      .from(base)
      .registerAll[(CDirect, COption, CList, CVector, CSet, CMap, COptionList, CListList, CMapList, CHolder, CHolderOwner, CMapWithSibling)]
      .build

  private val defaults = RegressionRegistries.driverDefaults
  private def before(codecs: Codec[?]*): CodecRegistry = CodecRegistries.fromRegistries(CodecRegistries.fromCodecs(codecs*), defaults)

  private lazy val default = build(defaults)
  private lazy val primitive = build(before(PrimitiveFloatCodec))
  private lazy val primitiveViaWithCodec =
    RegistryBuilder
      .from(defaults)
      .withCodec(PrimitiveFloatCodec)
      .registerAll[(CDirect, COption, CList, CVector, CSet, CMap, COptionList, CListList, CMapList, CHolder, CHolderOwner, CMapWithSibling)]
      .build
  private lazy val boxed = build(before(BoxedFloatCodec))
  private lazy val boxedViaWithCodec =
    RegistryBuilder
      .from(defaults)
      .withCodec(BoxedFloatCodec)
      .registerAll[(CDirect, COption, CList, CVector, CSet, CMap, COptionList, CListList, CMapList, CHolder, CHolderOwner, CMapWithSibling)]
      .build
  private lazy val both = build(before(PrimitiveFloatCodec, BoxedFloatCodec))
  private lazy val rejecting = build(before(RejectingFloatCodec))
  private lazy val configRejecting = build(before(ConfigRejectingFloatCodec))

  private def encode[T](reg: CodecRegistry, value: T): BsonDocument =
    val codec = reg.get(value.getClass.asInstanceOf[Class[T]])
    val document = new BsonDocument()
    codec.encode(new BsonDocumentWriter(document), value, EncoderContext.builder().build())
    document

  private def decode[T](reg: CodecRegistry, cls: Class[T], document: BsonDocument): T =
    reg.get(cls).decode(new BsonDocumentReader(document), DecoderContext.builder().build())

  private def d(v: Double): BsonDouble = BsonDouble(v)
  private def s(v: String): BsonString = BsonString(v)
  private def arr(values: BsonValue*): BsonArray = BsonArray(values.asJava)
  private def doc(entries: (String, BsonValue)*): BsonDocument =
    val document = new BsonDocument()
    entries.foreach((k, v) => document.append(k, v))
    document

  /** The single-level positions v1.0.1 wrote through a registered `float` codec, with the document each produces for an element BSON value.
    */
  private val singleLevel: List[(String, Any, BsonValue => BsonDocument)] = List(
    ("Option", COption(Some(1.5f)), x => doc("f" -> x)),
    ("List", CList(List(1.5f)), x => doc("f" -> arr(x))),
    ("Vector", CVector(Vector(1.5f)), x => doc("f" -> arr(x))),
    ("Set", CSet(Set(1.5f)), x => doc("f" -> arr(x))),
    ("Map", CMap(Map("k" -> 1.5f)), x => doc("f" -> doc("k" -> x)))
  )

  /** Positions whose representation no registered `float` codec has ever changed. */
  private val neverCustomized: List[(String, Any, BsonDocument)] = List(
    ("direct field", CDirect(1.5f), doc("f" -> d(1.5))),
    ("Option[List]", COptionList(Some(List(1.5f))), doc("f" -> arr(d(1.5)))),
    ("List[List]", CListList(List(List(1.5f))), doc("f" -> arr(arr(d(1.5))))),
    ("Map[String, List]", CMapList(Map("k" -> List(1.5f))), doc("f" -> doc("k" -> arr(d(1.5)))))
  )

  // A — default registry: the TASK-004 fix

  "The default registry" should "write a BSON double in every single-level position (TASK-004 fix retained)" in {
    for (name, value, shape) <- singleLevel do withClue(name)(encode(default, value) shouldBe shape(d(1.5)))
  }

  it should "write a BSON double in the positions that always encoded" in {
    for (name, value, expected) <- neverCustomized do withClue(name)(encode(default, value) shouldBe expected)
  }

  // TASK-008 (R-B) replaced "look the primitive float class up at most once per codec": remembering absence also remembered lookups that
  // had failed, and the driver's own registry never remembers absence. See FloatLookupFailureSpec for the failure cases.
  it should "establish absence through the provider contract once per field write, without a throwing lookup or a remembered answer" in {
    val classLookups = new AtomicInteger
    val providerLookups = new AtomicInteger
    val counting = new CodecRegistry:
      override def get[T](clazz: Class[T]): Codec[T] =
        if clazz == classOf[Float] then classLookups.incrementAndGet()
        defaults.get(clazz)
      override def get[T](clazz: Class[T], registry: CodecRegistry): Codec[T] =
        if clazz == classOf[Float] then providerLookups.incrementAndGet()
        defaults.get(clazz, registry)
    val reg = build(counting)
    for _ <- 1 to 3 do encode(reg, CList(List.fill(50)(1.5f)))
    encode(reg, CList(List.fill(50)(1.5f))) shouldBe doc("f" -> arr(List.fill(50)(d(1.5))*))
    providerLookups.get shouldBe 4 // one per write of the 50-element field, none remembered across writes
    classLookups.get shouldBe 0
  }

  // B — a registered primitive `float` codec keeps its v1.0.1 output

  "A codec registered for the primitive float class" should "write Option, List, Vector, Set and Map values (v1.0.1 behavior restored)" in {
    for reg <- List(primitive, primitiveViaWithCodec); (name, value, shape) <- singleLevel do
      withClue(name)(encode(reg, value) shouldBe shape(s("p1.5")))
  }

  it should "not change the positions it never changed: direct field and driver-written nested collections" in {
    for reg <- List(primitive, primitiveViaWithCodec); (name, value, expected) <- neverCustomized do
      withClue(name)(encode(reg, value) shouldBe expected)
  }

  it should "apply inside a nested case class exactly as at the top level (v1.0.1 behavior restored)" in {
    val holder = CHolder(1.5f, Some(2.5f), List(3.5f))
    val expectedHolder = doc("d" -> d(1.5), "o" -> s("p2.5"), "l" -> arr(s("p3.5")))
    encode(primitive, CHolderOwner(holder, List(holder))) shouldBe doc("h" -> expectedHolder, "hs" -> arr(expectedHolder))
  }

  // C — historical documents stay readable where they were readable

  "Documents written through a registered float codec" should "decode where a java.lang.Float codec can read them, as in v1.0.1" in {
    decode(both, classOf[COption], doc("f" -> s("p1.5"))) shouldBe COption(Some(1.5f))
    decode(both, classOf[CList], doc("f" -> arr(s("p1.5"), s("p2.5")))) shouldBe CList(List(1.5f, 2.5f))
    decode(both, classOf[CVector], doc("f" -> arr(s("p1.5")))) shouldBe CVector(Vector(1.5f))
    decode(both, classOf[CSet], doc("f" -> arr(s("p1.5")))) shouldBe CSet(Set(1.5f))
    decode(both, classOf[CMap], doc("f" -> doc("k" -> s("p1.5")))) shouldBe CMap(Map("k" -> 1.5f))
  }

  it should "round-trip when both the primitive and the boxed codec are registered (v1.0.1 behavior restored)" in {
    for (name, value, shape) <- singleLevel do
      withClue(name) {
        val stored = encode(both, value)
        stored shouldBe shape(s("p1.5"))
        decode(both, value.getClass.asInstanceOf[Class[Any]], stored) shouldBe value
      }
  }

  it should "still not decode when only the primitive codec is registered (decoding never consulted it; unchanged)" in {
    // Decoding reads a non-double value through the java.lang.Float codec, here the driver's, which rejects a string.
    a[BsonInvalidOperationException] should be thrownBy decode(primitive, classOf[COption], doc("f" -> s("p1.5")))
  }

  it should "read BSON doubles, which TASK-004 and the default registry write, under a custom registry too" in {
    for reg <- List(primitive, both) do
      decode(reg, classOf[CList], doc("f" -> arr(d(1.5), d(2.5)))) shouldBe CList(List(1.5f, 2.5f))
      decode(reg, classOf[CMap], doc("f" -> doc("k" -> d(1.5)))) shouldBe CMap(Map("k" -> 1.5f))
  }

  // D — registry precedence

  "A codec registered for java.lang.Float" should "not change single-level positions, which never consulted it (TASK-004 fix retained)" in {
    for reg <- List(boxed, boxedViaWithCodec); (name, value, shape) <- singleLevel do
      withClue(name)(encode(reg, value) shouldBe shape(d(1.5)))
  }

  it should "apply to nested collections when it precedes the driver's Float codec (established delegation; unchanged)" in {
    encode(boxed, COptionList(Some(List(1.5f)))) shouldBe doc("f" -> arr(s("b1.5")))
    encode(boxed, CListList(List(List(1.5f)))) shouldBe doc("f" -> arr(arr(s("b1.5"))))
  }

  it should "be shadowed by the driver's Float codec when added after the base with withCodec (established precedence; unchanged)" in {
    encode(boxedViaWithCodec, COptionList(Some(List(1.5f)))) shouldBe doc("f" -> arr(d(1.5)))
  }

  "Primitive and boxed codecs registered together" should "each keep their own positions (v1.0.1 behavior restored)" in {
    encode(both, COption(Some(1.5f))) shouldBe doc("f" -> s("p1.5"))
    encode(both, COptionList(Some(List(1.5f)))) shouldBe doc("f" -> arr(s("b1.5")))
    encode(both, CDirect(1.5f)) shouldBe doc("f" -> d(1.5))
  }

  // E — a registered codec that refuses a value is not bypassed

  "A registered float codec that refuses a value" should "fail the encode with its own exception (v1.0.1 behavior restored)" in {
    for (name, value, _) <- singleLevel do
      withClue(name) {
        val error = the[CustomCodecRejection] thrownBy encode(rejecting, value)
        error.getMessage shouldBe "custom codec refuses 1.5"
      }
  }

  it should "surface a CodecConfigurationException as v1.0.1 did, wrapped with the class name (v1.0.1 behavior restored)" in {
    for (name, value, _) <- singleLevel do
      withClue(name) {
        val error = the[IllegalArgumentException] thrownBy encode(configRejecting, value)
        error.getMessage shouldBe "No codec found for type: float"
        error.getCause shouldBe a[CodecConfigurationException]
        error.getCause.getMessage shouldBe "custom codec cannot encode 1.5"
      }
  }

  it should "not affect a direct Float field, which never consulted the registry" in {
    encode(rejecting, CDirect(1.5f)) shouldBe doc("f" -> d(1.5))
  }

  // F — map values stay independent of a sibling field named like a key (F-04)

  "A Map[String, Float] beside a field named like one of its keys" should "write the key's value through the float codec (v1.0.1 behavior restored)" in {
    encode(primitive, CMapWithSibling(2.0, Map("n" -> 1.5f))) shouldBe doc("n" -> d(2.0), "f" -> doc("n" -> s("p1.5")))
  }

  it should "decode the value as the map's value type, not the sibling's (F-04)" in {
    val decoded = decode(both, classOf[CMapWithSibling], doc("n" -> d(2.0), "f" -> doc("n" -> s("p1.5"))))
    decoded shouldBe CMapWithSibling(2.0, Map("n" -> 1.5f))
    decoded.f.values.map(_.asInstanceOf[Any].getClass).toList shouldBe List(classOf[java.lang.Float])
  }
end FloatCustomCodecCompatibilitySpec
