package io.github.mbannour.mongo.codecs.regression

import org.bson.codecs.configuration.CodecRegistry
import org.bson.codecs.{Codec, DecoderContext, EncoderContext}
import org.bson.{
  BsonArray,
  BsonBoolean,
  BsonDocument,
  BsonDouble,
  BsonInt32,
  BsonInvalidOperationException,
  BsonNull,
  BsonReader,
  BsonString,
  BsonValue,
  BsonWriter
}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import io.github.mbannour.mongo.codecs.RegistryBuilder$package.RegistryBuilder.*
import io.github.mbannour.mongo.codecs.regression.OptionElementDecodingModels.*
import io.github.mbannour.mongo.codecs.{CodecTestKit, RegistryBuilder}

/** F-03, reader milestone (ADR-003): `Option` as a collection element or map value.
  *
  * A BSON `null` element decodes to `None`, any other element to `Some(decoded)`; ordered collections keep length, order and multiplicity;
  * a `Set` keeps its own semantics; a map key holding `null` stays present as `key -> None`. Until this change the elements were decoded as
  * their inner type and never wrapped, so a `List[Option[Int]]` held raw `1` and `null` and failed on first typed use.
  *
  * The writer is deliberately unchanged (ADR-003: encode in a later release), so every stored document is written by hand from `org.bson`
  * value classes and nothing here is a round trip. Each decoded element is checked to be a real `Some`/`None` holding the expected runtime
  * class, because collection equality would not notice raw elements.
  */
class OptionElementDecodingSpec extends AnyFlatSpec with Matchers:

  /** "12.34" <-> OeMoney(1234). "boom" throws; "nil" decodes to JVM null (to pin the policy for a codec that returns null). */
  private object MoneyCodec extends Codec[OeMoney]:
    def encode(w: BsonWriter, v: OeMoney, c: EncoderContext): Unit = w.writeString(f"${v.cents / 100}%d.${v.cents % 100}%02d")
    def decode(r: BsonReader, c: DecoderContext): OeMoney =
      r.readString() match
        case "boom" => throw new IllegalStateException("MoneyCodec refused 'boom'")
        case "nil"  => null
        case s      => OeMoney(BigDecimal(s).*(100).toLongExact)
    def getEncoderClass: Class[OeMoney] = classOf[OeMoney]
  end MoneyCodec

  private lazy val registry: CodecRegistry = RegistryBuilder
    .from(RegressionRegistries.driverDefaults)
    .withCodec(MoneyCodec)
    .registerAll[(OeList, OeVector, OeSeq, OeIndexed, OeSet, OeMap, OeMapString, OeMapSibling)]
    .registerAll[(OeString, OeBoolean, OeFloat, OeByte, OeShort, OeChar, OeItem, OeProducts)]
    .registerSealed[OeShape]
    .registerAll[(OeShapes, OeOptionList, OeListList, OeMapList, OeListMap, OeOptionMap, OeField, OeFieldDefault)]
    .registerAll[(OeMoneys, OeMoneyMap, OeMoneyField, OeNested)]
    .build

  private lazy val ignoreNoneRegistry: CodecRegistry =
    RegistryBuilder.from(RegressionRegistries.driverDefaults).ignoreNone.registerAll[(OeList, OeMap, OeField, OeFieldDefault)].build

  private def kit[T](cls: Class[T], r: CodecRegistry = registry): CodecTestKit[T] = CodecTestKit(r.get(cls))

  private def arr(values: BsonValue*): BsonArray =
    val a = new BsonArray()
    values.foreach(v => a.add(v))
    a

  private val nul: BsonValue = BsonNull.VALUE
  private def i(n: Int): BsonValue = BsonInt32(n)
  private def field(value: BsonValue): BsonDocument = new BsonDocument("v", value)
  private def doc(entries: (String, BsonValue)*): BsonDocument =
    val d = new BsonDocument()
    entries.foreach((k, v) => d.append(k, v))
    d

  /** Every element is a real Some or None, and every Some holds a value of `inner` (boxed) class. */
  private def assertOptionElements(elements: Iterable[Any], inner: Class[?]): Unit =
    elements.foreach {
      case None    => ()
      case Some(v) => v.getClass shouldBe inner
      case other   => fail(s"element $other (${if other == null then "null" else other.getClass.getName}) is not an Option")
    }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // A. Ordered collections: length, order, multiplicity, and real Option elements.
  // ----------------------------------------------------------------------------------------------------------------------------------

  private val orderedFixtures: List[(String, List[BsonValue], List[Option[Int]])] = List(
    ("an empty array", Nil, Nil),
    ("only nulls", List(nul, nul), List(None, None)),
    ("only values", List(i(1), i(2)), List(Some(1), Some(2))),
    ("mixed values and nulls, in order", List(i(3), nul, i(1), nul), List(Some(3), None, Some(1), None)),
    ("repeated values and repeated nulls", List(i(7), i(7), nul, nul, i(7)), List(Some(7), Some(7), None, None, Some(7)))
  )

  private def orderedCases[T](label: String, cls: Class[T])(elements: T => Iterable[Option[Int]]): Unit =
    for (name, stored, expected) <- orderedFixtures do
      s"$label" should s"decode $name element by element, keeping length and order" in {
        val decoded = elements(kit(cls).decode(field(arr(stored*))))
        decoded.toList shouldBe expected
        decoded.size shouldBe stored.size
        assertOptionElements(decoded, classOf[java.lang.Integer])
      }

  orderedCases("List[Option[Int]]", classOf[OeList])(_.v)
  orderedCases("Vector[Option[Int]]", classOf[OeVector])(_.v)
  orderedCases("Seq[Option[Int]]", classOf[OeSeq])(_.v)
  orderedCases("IndexedSeq[Option[Int]]", classOf[OeIndexed])(_.v)

  "The decoded collection" should "keep the collection class that the declared kind already used" in {
    kit(classOf[OeList]).decode(field(arr(i(1), nul))).v shouldBe a[List[?]]
    kit(classOf[OeVector]).decode(field(arr(i(1), nul))).v shouldBe a[Vector[?]]
    kit(classOf[OeIndexed]).decode(field(arr(i(1), nul))).v shouldBe a[Vector[?]]
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // B. Set: Set semantics (duplicates collapse, no order promised).
  // ----------------------------------------------------------------------------------------------------------------------------------

  "Set[Option[Int]]" should "decode None, Some and mixed elements, collapsing duplicates as a Set does" in {
    kit(classOf[OeSet]).decode(field(arr(nul))).v shouldBe Set(None)
    kit(classOf[OeSet]).decode(field(arr(i(1)))).v shouldBe Set(Some(1))
    val mixed = kit(classOf[OeSet]).decode(field(arr(i(1), nul, i(1), nul, i(2)))).v
    mixed shouldBe Set(Some(1), None, Some(2))
    assertOptionElements(mixed, classOf[java.lang.Integer])
    kit(classOf[OeSet]).decode(field(arr())).v shouldBe Set.empty
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // C. Map values: a key holding null stays present as key -> None; absent keys stay absent.
  // ----------------------------------------------------------------------------------------------------------------------------------

  "Map[String, Option[Int]]" should "keep a key holding null as key -> None, and decode values as Some" in {
    val decoded = kit(classOf[OeMap]).decode(field(doc("a" -> i(1), "b" -> nul, "c" -> i(1)))).v
    decoded shouldBe Map("a" -> Some(1), "b" -> None, "c" -> Some(1))
    decoded.keySet shouldBe Set("a", "b", "c")
    assertOptionElements(decoded.values, classOf[java.lang.Integer])
  }

  it should "decode an empty document to an empty map and leave absent keys absent" in {
    kit(classOf[OeMap]).decode(field(doc())).v shouldBe Map.empty
    kit(classOf[OeMap]).decode(field(doc("a" -> nul))).v.get("z") shouldBe None
  }

  "Map[String, Option[String]]" should "decode null and string values" in {
    val decoded = kit(classOf[OeMapString]).decode(field(doc("x" -> BsonString("s"), "y" -> nul))).v
    decoded shouldBe Map("x" -> Some("s"), "y" -> None)
    assertOptionElements(decoded.values, classOf[String])
  }

  "A map key equal to a sibling field's name (F-04)" should "be decoded with the map's value type, Option[Int]" in {
    val decoded = kit(classOf[OeMapSibling]).decode(doc("count" -> BsonString("x"), "v" -> doc("count" -> i(2), "n" -> nul)))
    decoded shouldBe OeMapSibling("x", Map("count" -> Some(2), "n" -> None))
    assertOptionElements(decoded.v.values, classOf[java.lang.Integer])
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // D. Element types: the inner value is decoded exactly as the same type is decoded elsewhere.
  // ----------------------------------------------------------------------------------------------------------------------------------

  "Option elements of other scalar types" should "decode String, Boolean and Float values and nulls" in {
    val s = kit(classOf[OeString]).decode(field(arr(BsonString("a"), nul))).v
    s shouldBe List(Some("a"), None); assertOptionElements(s, classOf[String])
    val b = kit(classOf[OeBoolean]).decode(field(arr(BsonBoolean.TRUE, nul))).v
    b shouldBe List(Some(true), None); assertOptionElements(b, classOf[java.lang.Boolean])
    val f = kit(classOf[OeFloat]).decode(field(arr(BsonDouble(1.5), nul))).v
    f shouldBe List(Some(1.5f), None); assertOptionElements(f, classOf[java.lang.Float])
  }

  it should "decode Byte, Short and Char boundaries and nulls" in {
    val by = kit(classOf[OeByte]).decode(field(arr(i(-128), nul, i(127)))).v
    by shouldBe List(Some(Byte.MinValue), None, Some(Byte.MaxValue)); assertOptionElements(by, classOf[java.lang.Byte])
    val sh = kit(classOf[OeShort]).decode(field(arr(i(32767), nul))).v
    sh shouldBe List(Some(Short.MaxValue), None); assertOptionElements(sh, classOf[java.lang.Short])
    val ch = kit(classOf[OeChar]).decode(field(arr(i(65), nul))).v
    ch shouldBe List(Some('A'), None); assertOptionElements(ch, classOf[java.lang.Character])
  }

  "IndexedSeq[Option[case class]]" should "decode nested documents into Some(model) and nulls into None" in {
    val decoded = kit(classOf[OeProducts]).decode(field(arr(doc("n" -> i(1), "s" -> BsonString("x")), nul))).v
    decoded shouldBe Vector(Some(OeItem(1, "x")), None)
    assertOptionElements(decoded, classOf[OeItem])
  }

  "List[Option[sealed trait]]" should "decode discriminated documents into Some(subtype) and nulls into None" in {
    val decoded =
      kit(classOf[OeShapes])
        .decode(
          field(arr(doc("_type" -> BsonString("OeCircle"), "r" -> i(2)), nul, doc("_type" -> BsonString("OeSquare"), "side" -> i(3))))
        )
        .v
    decoded shouldBe List(Some(OeCircle(2)), None, Some(OeSquare(3)))
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // E. Numeric safety (ADR-002): an out-of-range value inside Some still fails; it never becomes None or a wrapped value.
  // ----------------------------------------------------------------------------------------------------------------------------------

  "Option[Byte|Short|Char] elements" should "reject an out-of-range Int32 instead of wrapping it or returning None" in {
    (the[BsonInvalidOperationException] thrownBy kit(classOf[OeByte]).decode(field(arr(nul, i(300))))).getMessage shouldBe
      "300 can not be converted into a Byte."
    (the[BsonInvalidOperationException] thrownBy kit(classOf[OeShort]).decode(field(arr(i(70000))))).getMessage shouldBe
      "70000 can not be converted into a Short."
    (the[BsonInvalidOperationException] thrownBy kit(classOf[OeChar]).decode(field(arr(i(-1))))).getMessage shouldBe
      "-1 can not be converted into a Char."
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // F. Nested shapes.
  // ----------------------------------------------------------------------------------------------------------------------------------

  "Option[List[Option[Int]]]" should "decode the inner elements as Options and a missing field as None" in {
    val decoded = kit(classOf[OeOptionList]).decode(field(arr(i(1), nul))).v
    decoded shouldBe Some(List(Some(1), None))
    assertOptionElements(decoded.get, classOf[java.lang.Integer])
    kit(classOf[OeOptionList]).decode(doc()).v shouldBe None
  }

  "List[List[Option[Int]]]" should "decode the innermost elements as Options" in {
    val decoded = kit(classOf[OeListList]).decode(field(arr(arr(i(1), nul), arr(), arr(nul)))).v
    decoded shouldBe List(List(Some(1), None), Nil, List(None))
    decoded.foreach(inner => assertOptionElements(inner, classOf[java.lang.Integer]))
  }

  "Map[String, List[Option[Int]]]" should "decode each list's elements as Options" in {
    val decoded = kit(classOf[OeMapList]).decode(field(doc("a" -> arr(nul, i(2))))).v
    decoded shouldBe Map("a" -> List(None, Some(2)))
    assertOptionElements(decoded("a"), classOf[java.lang.Integer])
  }

  "List[Map[String, Option[Int]]]" should "decode each map's values as Options, keeping null-valued keys" in {
    val decoded = kit(classOf[OeListMap]).decode(field(arr(doc("k" -> nul), doc("k" -> i(4))))).v
    decoded shouldBe List(Map("k" -> None), Map("k" -> Some(4)))
    decoded.foreach(m => assertOptionElements(m.values, classOf[java.lang.Integer]))
  }

  "Option[Map[String, Option[Int]]]" should "decode the map's values as Options" in {
    val decoded = kit(classOf[OeOptionMap]).decode(field(doc("k" -> nul, "j" -> i(1)))).v
    decoded shouldBe Some(Map("k" -> None, "j" -> Some(1)))
    assertOptionElements(decoded.get.values, classOf[java.lang.Integer])
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // G. Product-field Option is unchanged (D-05), and NoneHandling has no effect on elements or map values.
  // ----------------------------------------------------------------------------------------------------------------------------------

  "A product-level Option field" should "keep decoding missing, null and present values as before" in {
    kit(classOf[OeField]).decode(doc()) shouldBe OeField(None)
    kit(classOf[OeField]).decode(doc("o" -> nul)) shouldBe OeField(None)
    kit(classOf[OeField]).decode(doc("o" -> i(3))) shouldBe OeField(Some(3))
    kit(classOf[OeFieldDefault]).decode(doc()) shouldBe OeFieldDefault(None)
    kit(classOf[OeFieldDefault], ignoreNoneRegistry).decode(doc()) shouldBe OeFieldDefault(None)
  }

  it should "keep encoding None as null by default and omitting it under ignoreNone" in {
    kit(classOf[OeField]).encode(OeField(None)) shouldBe doc("o" -> nul)
    kit(classOf[OeField], ignoreNoneRegistry).encode(OeField(None)) shouldBe doc()
  }

  "Option elements and map values" should "decode the same under ignoreNone as under the default" in {
    kit(classOf[OeList], ignoreNoneRegistry).decode(field(arr(i(1), nul))).v shouldBe List(Some(1), None)
    kit(classOf[OeMap], ignoreNoneRegistry).decode(field(doc("a" -> nul))).v shouldBe Map("a" -> None)
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // H. Malformed elements fail; they never become None.
  // ----------------------------------------------------------------------------------------------------------------------------------

  "A non-null element of the wrong BSON type" should "fail to decode instead of becoming None" in {
    a[BsonInvalidOperationException] should be thrownBy kit(classOf[OeList]).decode(field(arr(i(1), BsonString("x"))))
    a[BsonInvalidOperationException] should be thrownBy kit(classOf[OeMap]).decode(field(doc("a" -> BsonString("x"))))
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // I. Custom codecs: Some is built from the existing decoder; null elements never reach the codec; codec errors stay visible. A codec
  // that returns JVM null for a non-null value gives None, exactly as it already does for a product-level Option field.
  // ----------------------------------------------------------------------------------------------------------------------------------

  "Option elements read by a custom codec" should "decode through the codec and not call it for null elements" in {
    val decoded = kit(classOf[OeMoneys]).decode(field(arr(BsonString("12.34"), nul))).v
    decoded shouldBe List(Some(OeMoney(1234)), None)
    assertOptionElements(decoded, classOf[OeMoney])
    kit(classOf[OeMoneyMap]).decode(field(doc("a" -> nul, "b" -> BsonString("0.05")))).v shouldBe Map("a" -> None, "b" -> Some(OeMoney(5)))
  }

  it should "let a codec failure propagate unchanged" in {
    val e = the[IllegalStateException] thrownBy kit(classOf[OeMoneys]).decode(field(arr(BsonString("boom"))))
    e.getMessage shouldBe "MoneyCodec refused 'boom'"
  }

  it should "turn a JVM null returned by the codec into None, as for a product-level Option field" in {
    kit(classOf[OeMoneyField]).decode(doc("o" -> BsonString("nil"))) shouldBe OeMoneyField(None)
    kit(classOf[OeMoneys]).decode(field(arr(BsonString("nil")))).v shouldBe List(None)
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // J. Option[Option[T]] as an element: null decodes to None; a non-null value fails with a precise message (ADR-003 N-1), because BSON
  // cannot tell Some(None) from None and no lossless contract is promised.
  // ----------------------------------------------------------------------------------------------------------------------------------

  "List[Option[Option[Int]]]" should "decode null elements to None and reject non-null elements" in {
    kit(classOf[OeNested]).decode(field(arr(nul))).v shouldBe List(None)
    val e = the[BsonInvalidOperationException] thrownBy kit(classOf[OeNested]).decode(field(arr(i(1))))
    e.getMessage should include("Option[Option[T]]")
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // K. The writer is unchanged: encoding a Some or None element still fails as in 1.0.2 (writer milestone deferred); empty collections
  // keep encoding.
  // ----------------------------------------------------------------------------------------------------------------------------------

  "Encoding Option elements and map values" should "still fail as before (writer deferred to a later release)" in {
    val e1 = the[IllegalArgumentException] thrownBy kit(classOf[OeList]).encode(OeList(List(Some(1))))
    e1.getMessage shouldBe "No codec found for sealed trait: scala.Option"
    val e2 = the[IllegalArgumentException] thrownBy kit(classOf[OeMap]).encode(OeMap(Map("a" -> None)))
    e2.getMessage shouldBe "No codec found for sealed trait: scala.Option"
  }

  it should "keep encoding empty collections and maps as before" in {
    kit(classOf[OeList]).encode(OeList(Nil)) shouldBe field(arr())
    kit(classOf[OeMap]).encode(OeMap(Map.empty)) shouldBe field(doc())
  }

end OptionElementDecodingSpec
