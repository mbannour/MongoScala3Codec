package io.github.mbannour.mongo.codecs.regression

import scala.jdk.CollectionConverters.*

import org.bson.codecs.configuration.{CodecRegistries, CodecRegistry}
import org.bson.{BsonArray, BsonDocument, BsonDouble, BsonInt32, BsonInvalidOperationException, BsonNull, BsonString, BsonValue}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import io.github.mbannour.mongo.codecs.RegistryBuilder$package.RegistryBuilder.*
import io.github.mbannour.mongo.codecs.regression.FloatContainerModels.*
import io.github.mbannour.mongo.codecs.{CodecTestKit, RegistryBuilder}

/** F-01 (MSC-P0-03): a `Float` inside a supported container is stored exactly as a direct `Float` field is — a BSON double obtained by
  * binary widening (`Float.toDouble`), never through a decimal string.
  *
  * Fixed in TASK-004. Tests whose name ends in "(failed before the fix)" were run against the unfixed writer and failed there with
  * `IllegalArgumentException: No codec found for type: float`; every other test passed on both versions. Expected documents are written by
  * hand. Doubles are given as literals (for example `0.1f` is stored as `0.10000000149011612`), and doubles are compared by raw bits where
  * the sign of zero or NaN matters, because `==` cannot see either.
  */
class FloatContainerSpec extends AnyFlatSpec with Matchers:

  private def build(base: CodecRegistry): CodecRegistry =
    RegistryBuilder
      .from(base)
      .registerAll[
        (
            FloatDirect,
            FloatOption,
            FloatList,
            FloatVector,
            FloatSet,
            FloatSeq,
            FloatMap,
            FloatMapWithDoubleSibling,
            FloatOptionList,
            FloatListMap,
            FloatMapList,
            FloatListList,
            FloatHolder,
            FloatHolderOwner
        )
      ]
      .build

  private lazy val registry = build(RegressionRegistries.driverDefaults)

  private def kit[T](cls: Class[T], reg: CodecRegistry = registry): CodecTestKit[T] = CodecTestKit(reg.get(cls))

  private def d(v: Double): BsonDouble = BsonDouble(v)
  private def arr(values: BsonValue*): BsonArray = BsonArray(values.asJava)
  private def doc(entries: (String, BsonValue)*): BsonDocument =
    val document = new BsonDocument()
    entries.foreach((k, v) => document.append(k, v))
    document

  private def bits(v: Double): Long = java.lang.Double.doubleToRawLongBits(v)
  private def bits(v: Float): Int = java.lang.Float.floatToRawIntBits(v)

  /** Every element's runtime class, read without a static Float type so that no unboxing cast can hide a wrong class. */
  private def classes(values: Iterable[?]): List[Class[?]] = values.asInstanceOf[Iterable[Any]].toList.map(_.getClass)

  /** Edge values and their stored doubles, written as literals: exactly what `writeDouble(f.toDouble)` stores for a direct field. */
  private val edges: List[(Float, Double)] = List(
    1.5f -> 1.5,
    -2.25f -> -2.25,
    0.1f -> 0.10000000149011612,
    0.0f -> 0.0,
    -0.0f -> -0.0,
    Float.MinPositiveValue -> 1.401298464324817e-45,
    Float.MaxValue -> 3.4028234663852886e38,
    -Float.MaxValue -> -3.4028234663852886e38
  )

  private val nonFinite: List[Float] = List(Float.NaN, Float.PositiveInfinity, Float.NegativeInfinity)

  // ------------------------------------------------------------------------------------------------------------------------------------
  // A — the direct field: the reference representation (unchanged by the fix)
  // ------------------------------------------------------------------------------------------------------------------------------------

  "A direct Float field" should "be stored as the binary widening of the Float, bit for bit" in {
    for (f, stored) <- edges do
      val encoded = kit(classOf[FloatDirect]).encode(FloatDirect(f))
      withClue(s"$f: ") {
        encoded.keySet.asScala shouldBe Set("f")
        bits(encoded.getDouble("f").getValue) shouldBe bits(stored)
      }
  }

  it should "store NaN and the infinities as the corresponding doubles and read them back" in {
    for f <- nonFinite do
      val k = kit(classOf[FloatDirect])
      val encoded = k.encode(FloatDirect(f))
      withClue(s"$f: ") {
        bits(encoded.getDouble("f").getValue) shouldBe bits(f.toDouble)
        bits(k.decode(encoded).f) shouldBe bits(f)
      }
  }

  // ------------------------------------------------------------------------------------------------------------------------------------
  // B — Option[Float]
  // ------------------------------------------------------------------------------------------------------------------------------------

  "An Option[Float] field" should "store Some(f) exactly as a direct Float field (failed before the fix)" in {
    for (f, stored) <- edges do
      val encoded = kit(classOf[FloatOption]).encode(FloatOption(Some(f)))
      withClue(s"$f: ")(bits(encoded.getDouble("f").getValue) shouldBe bits(stored))
  }

  it should "round-trip Some(f) bit for bit, including signed zero and the non-finite values (failed before the fix)" in {
    val k = kit(classOf[FloatOption])
    for f <- edges.map(_._1) ++ nonFinite do withClue(s"$f: ")(bits(k.decode(k.encode(FloatOption(Some(f)))).f.get) shouldBe bits(f))
  }

  it should "keep the existing None policy: null by default, omitted with ignoreNone, and both read back as None" in {
    kit(classOf[FloatOption]).encode(FloatOption(None)) shouldBe doc("f" -> BsonNull.VALUE)
    val ignoring = RegistryBuilder.from(RegressionRegistries.driverDefaults).ignoreNone.register[FloatOption].build
    kit(classOf[FloatOption], ignoring).encode(FloatOption(None)) shouldBe doc()
    kit(classOf[FloatOption]).decode(doc("f" -> BsonNull.VALUE)) shouldBe FloatOption(None)
    kit(classOf[FloatOption]).decode(doc()) shouldBe FloatOption(None)
  }

  it should "decode a hand-written double into a java.lang.Float" in {
    val decoded = kit(classOf[FloatOption]).decode(doc("f" -> d(-2.25)))
    decoded shouldBe FloatOption(Some(-2.25f))
    classes(decoded.f) shouldBe List(classOf[java.lang.Float])
  }

  // ------------------------------------------------------------------------------------------------------------------------------------
  // C — collections
  // ------------------------------------------------------------------------------------------------------------------------------------

  private val many = List(1.5f, -2.25f, 0.0f, 0.1f)
  private val manyStored = arr(d(1.5), d(-2.25), d(0.0), d(0.10000000149011612))

  "Float collections" should "store every element exactly as a direct Float field, in order (failed before the fix)" in {
    kit(classOf[FloatList]).encode(FloatList(many)) shouldBe doc("f" -> manyStored)
    kit(classOf[FloatVector]).encode(FloatVector(many.toVector)) shouldBe doc("f" -> manyStored)
    kit(classOf[FloatSeq]).encode(FloatSeq(many)) shouldBe doc("f" -> manyStored)
    kit(classOf[FloatList]).encode(FloatList(List(-0.5f))) shouldBe doc("f" -> arr(d(-0.5)))
    kit(classOf[FloatSet]).encode(FloatSet(Set(0.1f))) shouldBe doc("f" -> arr(d(0.10000000149011612)))
  }

  it should "store a negative zero element with its sign (failed before the fix)" in {
    val stored = kit(classOf[FloatList]).encode(FloatList(List(-0.0f))).getArray("f").get(0).asDouble.getValue
    bits(stored) shouldBe bits(-0.0)
  }

  it should "store empty collections as empty arrays" in {
    // Passed before the fix as well: an empty collection never reaches the element writer.
    kit(classOf[FloatList]).encode(FloatList(Nil)) shouldBe doc("f" -> arr())
    kit(classOf[FloatVector]).encode(FloatVector(Vector.empty)) shouldBe doc("f" -> arr())
    kit(classOf[FloatSet]).encode(FloatSet(Set.empty)) shouldBe doc("f" -> arr())
    kit(classOf[FloatSeq]).encode(FloatSeq(Seq.empty)) shouldBe doc("f" -> arr())
  }

  it should "decode hand-written arrays into collections of java.lang.Float" in {
    val list = kit(classOf[FloatList]).decode(doc("f" -> manyStored))
    list shouldBe FloatList(many)
    classes(list.f) shouldBe List.fill(4)(classOf[java.lang.Float])
    kit(classOf[FloatVector]).decode(doc("f" -> manyStored)) shouldBe FloatVector(many.toVector)
    kit(classOf[FloatSeq]).decode(doc("f" -> manyStored)) shouldBe FloatSeq(many)
    val set = kit(classOf[FloatSet]).decode(doc("f" -> arr(d(1.5), d(-2.25))))
    set shouldBe FloatSet(Set(1.5f, -2.25f))
    classes(set.f) shouldBe List.fill(2)(classOf[java.lang.Float])
  }

  it should "round-trip every collection kind bit for bit (failed before the fix)" in {
    val values = edges.map(_._1) ++ nonFinite
    val list = kit(classOf[FloatList])
    list.decode(list.encode(FloatList(values))).f.map(bits) shouldBe values.map(bits)
    val vector = kit(classOf[FloatVector])
    vector.decode(vector.encode(FloatVector(values.toVector))).f.map(bits) shouldBe values.map(bits)
    val seq = kit(classOf[FloatSeq])
    seq.decode(seq.encode(FloatSeq(values))).f.map(bits) shouldBe values.map(bits)
    val set = kit(classOf[FloatSet])
    val setValue = FloatSet(Set(1.5f, -2.25f, 0.1f))
    set.decode(set.encode(setValue)) shouldBe setValue
  }

  // ------------------------------------------------------------------------------------------------------------------------------------
  // D — maps
  // ------------------------------------------------------------------------------------------------------------------------------------

  "Map[String, Float]" should "store every value exactly as a direct Float field (failed before the fix)" in {
    kit(classOf[FloatMap]).encode(FloatMap(Map("a" -> 1.5f, "b" -> -2.25f, "c" -> 0.1f))) shouldBe
      doc("f" -> doc("a" -> d(1.5), "b" -> d(-2.25), "c" -> d(0.10000000149011612)))
  }

  it should "store an empty map as an empty document" in {
    // Passed before the fix as well.
    kit(classOf[FloatMap]).encode(FloatMap(Map.empty)) shouldBe doc("f" -> doc())
  }

  it should "round-trip, with java.lang.Float values (failed before the fix)" in {
    val k = kit(classOf[FloatMap])
    val value = FloatMap(Map("a" -> 1.5f, "b" -> -2.25f, "c" -> Float.MinPositiveValue))
    val decoded = k.decode(k.encode(value))
    decoded shouldBe value
    classes(decoded.f.values) shouldBe List.fill(3)(classOf[java.lang.Float])
  }

  it should "encode and decode a key equal to a Double sibling field as Float (F-01 with F-04) (failed before the fix)" in {
    val k = kit(classOf[FloatMapWithDoubleSibling])
    val value = FloatMapWithDoubleSibling(7.0, Map("n" -> 0.1f))
    val expected = doc("n" -> d(7.0), "f" -> doc("n" -> d(0.10000000149011612)))
    k.encode(value) shouldBe expected
    val decoded = k.decode(expected)
    decoded shouldBe value
    classes(decoded.f.values) shouldBe List(classOf[java.lang.Float])
  }

  // ------------------------------------------------------------------------------------------------------------------------------------
  // E — nested shapes. Nested collections are written by the driver's collection codecs (registry delegation) and already worked;
  // they are pinned here so the fix is shown not to change them. A case class holding Float containers did not work before.
  // ------------------------------------------------------------------------------------------------------------------------------------

  "Nested containers of Float" should "be stored as nested arrays and documents of the same doubles (already worked; unchanged)" in {
    kit(classOf[FloatOptionList]).encode(FloatOptionList(Some(List(0.1f, -0.5f)))) shouldBe
      doc("f" -> arr(d(0.10000000149011612), d(-0.5)))
    kit(classOf[FloatListMap]).encode(FloatListMap(List(Map("a" -> 1.5f)))) shouldBe doc("f" -> arr(doc("a" -> d(1.5))))
    kit(classOf[FloatMapList]).encode(FloatMapList(Map("a" -> List(1.5f, 0.1f)))) shouldBe
      doc("f" -> doc("a" -> arr(d(1.5), d(0.10000000149011612))))
    kit(classOf[FloatListList]).encode(FloatListList(List(List(1.5f), Nil))) shouldBe doc("f" -> arr(arr(d(1.5)), arr()))
  }

  it should "round-trip (already worked; unchanged)" in {
    val ol = kit(classOf[FloatOptionList])
    ol.decode(ol.encode(FloatOptionList(Some(List(0.1f))))) shouldBe FloatOptionList(Some(List(0.1f)))
    val lm = kit(classOf[FloatListMap])
    lm.decode(lm.encode(FloatListMap(List(Map("a" -> 1.5f))))) shouldBe FloatListMap(List(Map("a" -> 1.5f)))
    val ml = kit(classOf[FloatMapList])
    ml.decode(ml.encode(FloatMapList(Map("a" -> List(1.5f))))) shouldBe FloatMapList(Map("a" -> List(1.5f)))
  }

  private val holder = FloatHolder(Some(0.1f), List(1.5f), Map("k" -> -2.25f))
  private val holderDoc = doc("o" -> d(0.10000000149011612), "l" -> arr(d(1.5)), "m" -> doc("k" -> d(-2.25)))

  "A case class holding Float containers, nested in another model" should "encode exactly (failed before the fix)" in {
    kit(classOf[FloatHolderOwner]).encode(FloatHolderOwner(holder, List(holder))) shouldBe
      doc("holder" -> holderDoc, "holders" -> arr(holderDoc))
  }

  it should "decode a hand-written document and round-trip (round trip failed before the fix)" in {
    val k = kit(classOf[FloatHolderOwner])
    k.decode(doc("holder" -> holderDoc, "holders" -> arr(holderDoc))) shouldBe FloatHolderOwner(holder, List(holder))
    k.decode(k.encode(FloatHolderOwner(holder, Nil))) shouldBe FloatHolderOwner(holder, Nil)
  }

  // ------------------------------------------------------------------------------------------------------------------------------------
  // H — historical documents and established decoding (unchanged: the fix does not touch the decoder)
  // ------------------------------------------------------------------------------------------------------------------------------------

  "Decoding Float containers" should "read doubles written by any writer, rounding to the nearest Float (established behavior)" in {
    // 0.1 as a double (not the widened 0.10000000149011612) is what another writer would store; it rounds to 0.1f.
    kit(classOf[FloatList]).decode(doc("f" -> arr(d(0.1), d(1.0e-50)))).f.map(bits) shouldBe List(bits(0.1f), bits(0.0f))
  }

  it should "reject a double outside the Float range (established behavior)" in {
    a[BsonInvalidOperationException] should be thrownBy kit(classOf[FloatList]).decode(doc("f" -> arr(d(1.0e39))))
    a[BsonInvalidOperationException] should be thrownBy kit(classOf[FloatMap]).decode(doc("f" -> doc("a" -> d(-1.0e39))))
  }

  it should "read an Int32 element through the registry's Float codec (established behavior)" in {
    val decoded = kit(classOf[FloatList]).decode(doc("f" -> arr(BsonInt32(3))))
    decoded shouldBe FloatList(List(3.0f))
    classes(decoded.f) shouldBe List(classOf[java.lang.Float])
  }

  // ------------------------------------------------------------------------------------------------------------------------------------
  // I — custom codecs. A direct Float field never consults the registry. A single-level container uses a codec registered for the
  // primitive `float` class when there is one, as v1.0.1 did (TASK-006), and otherwise writes the direct field's representation. The
  // driver's collection codecs used for nested collections look up java.lang.Float, so there a java.lang.Float codec applies — an existing
  // difference this task records but does not change (see BSON_TEST_COVERAGE_MATRIX.md and FloatCustomCodecCompatibilitySpec).
  // ------------------------------------------------------------------------------------------------------------------------------------

  private def withCodec(codec: org.bson.codecs.Codec[?]): CodecRegistry =
    build(CodecRegistries.fromRegistries(CodecRegistries.fromCodecs(codec), RegressionRegistries.driverDefaults))

  "A registered Float codec" should "not change a direct Float field (established behavior)" in {
    for codec <- List(PrimitiveFloatAsString, BoxedFloatAsString) do
      kit(classOf[FloatDirect], withCodec(codec)).encode(FloatDirect(1.5f)) shouldBe doc("f" -> d(1.5))
  }

  it should "keep writing Option, List and Map values through a codec registered for the primitive `float` class, as v1.0.1 did" in {
    // TASK-006: v1.0.1 looked up the primitive `float` class for these positions, so such a codec was used there; TASK-004 first replaced
    // its output with a BSON double, which changed documents that encoded successfully in v1.0.1. That output is kept again.
    val reg = withCodec(PrimitiveFloatAsString)
    kit(classOf[FloatOption], reg).encode(FloatOption(Some(1.5f))) shouldBe doc("f" -> BsonString("p1.5"))
    kit(classOf[FloatList], reg).encode(FloatList(List(1.5f))) shouldBe doc("f" -> arr(BsonString("p1.5")))
    kit(classOf[FloatMap], reg).encode(FloatMap(Map("a" -> 1.5f))) shouldBe doc("f" -> doc("a" -> BsonString("p1.5")))
  }

  it should "not change Option, List and Map values when registered for java.lang.Float, which those positions never consulted" in {
    // v1.0.1 failed here (no codec for the primitive `float` class); the F-01 fix writes the direct field's representation.
    val reg = withCodec(BoxedFloatAsString)
    kit(classOf[FloatOption], reg).encode(FloatOption(Some(1.5f))) shouldBe doc("f" -> d(1.5))
    kit(classOf[FloatList], reg).encode(FloatList(List(1.5f))) shouldBe doc("f" -> arr(d(1.5)))
    kit(classOf[FloatMap], reg).encode(FloatMap(Map("a" -> 1.5f))) shouldBe doc("f" -> doc("a" -> d(1.5)))
  }

  it should "still apply to elements of nested collections when registered for java.lang.Float (established delegation; unchanged)" in {
    kit(classOf[FloatOptionList], withCodec(BoxedFloatAsString)).encode(FloatOptionList(Some(List(1.5f)))) shouldBe
      doc("f" -> arr(BsonString("b1.5")))
  }
end FloatContainerSpec
