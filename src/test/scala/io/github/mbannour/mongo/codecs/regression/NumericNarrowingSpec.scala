package io.github.mbannour.mongo.codecs.regression

import org.bson.codecs.configuration.CodecRegistry
import org.bson.types.Decimal128
import org.bson.{
  BsonArray,
  BsonDecimal128,
  BsonDocument,
  BsonDouble,
  BsonInt32,
  BsonInt64,
  BsonInvalidOperationException,
  BsonNull,
  BsonString,
  BsonValue
}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import io.github.mbannour.mongo.codecs.RegistryBuilder$package.RegistryBuilder.*
import io.github.mbannour.mongo.codecs.regression.NumericNarrowingModels.*
import io.github.mbannour.mongo.codecs.{CodecTestKit, RegistryBuilder}

/** F-05 (ADR-002, option A): an Int32 outside the range of `Byte`, `Short` or `Char` is rejected with `BsonInvalidOperationException` and
  * the driver's message form, in every position the derived decoder reads; it is never wrapped. Up to 1.0.2 it was wrapped (300 into a
  * `Byte` decoded as 44).
  *
  * Every stored document is written by hand from `org.bson` value classes; none is produced by the codec under test. Decoded values are
  * checked for their exact value and for the runtime class of every leaf, because Scala's `==` treats `127` and `127.toByte` as equal and
  * would hide a value of the wrong type.
  */
class NumericNarrowingSpec extends AnyFlatSpec with Matchers:

  private lazy val registry: CodecRegistry = RegistryBuilder
    .from(RegressionRegistries.driverDefaults)
    .registerAll[
      (NnByteDirect, NnByteOption, NnByteList, NnByteVector, NnByteSet, NnByteMap, NnByteListList, NnByteMapList, NnByteOptionList)
    ]
    .registerAll[
      (
          NnShortDirect,
          NnShortOption,
          NnShortList,
          NnShortVector,
          NnShortSet,
          NnShortMap,
          NnShortListList,
          NnShortMapList,
          NnShortOptionList
      )
    ]
    .registerAll[
      (NnCharDirect, NnCharOption, NnCharList, NnCharVector, NnCharSet, NnCharMap, NnCharListList, NnCharMapList, NnCharOptionList)
    ]
    .build

  private def kit[T](cls: Class[T]): CodecTestKit[T] = CodecTestKit(registry.get(cls))

  private def arr(values: BsonValue*): BsonArray =
    val a = new BsonArray()
    values.foreach(v => a.add(v))
    a

  private def field(value: BsonValue): BsonDocument = new BsonDocument("v", value)

  /** One position: how a stored element is placed in the document, and how the same Scala value is placed in the model. */
  private final case class Position[S, T](name: String, cls: Class[T], place: BsonValue => BsonValue, build: S => T)

  /** Runtime classes of every decoded leaf, below the model's single field. */
  private def leafClasses(model: Product): List[Class[?]] =
    def walk(x: Any): List[Class[?]] = x match
      case o: Option[?]   => o.toList.flatMap(walk)
      case m: Map[?, ?]   => m.values.toList.flatMap(walk)
      case i: Iterable[?] => i.toList.flatMap(walk)
      case leaf           => List(leaf.getClass)
    walk(model.productElement(0))

  private val directBson: BsonValue => BsonValue = identity
  private val arrayBson: BsonValue => BsonValue = v => arr(v)
  private val mapBson: BsonValue => BsonValue = v => new BsonDocument("k", v)
  private val nestedArrayBson: BsonValue => BsonValue = v => arr(arr(v))
  private val mapOfArrayBson: BsonValue => BsonValue = v => new BsonDocument("k", arr(v))

  private val bytePositions: List[Position[Byte, ? <: Product]] = List(
    Position("a direct field", classOf[NnByteDirect], directBson, NnByteDirect(_)),
    Position("an Option", classOf[NnByteOption], directBson, b => NnByteOption(Some(b))),
    Position("a List", classOf[NnByteList], arrayBson, b => NnByteList(List(b))),
    Position("a Vector", classOf[NnByteVector], arrayBson, b => NnByteVector(Vector(b))),
    Position("a Set", classOf[NnByteSet], arrayBson, b => NnByteSet(Set(b))),
    Position("a Map value", classOf[NnByteMap], mapBson, b => NnByteMap(Map("k" -> b))),
    Position("a List[List[_]]", classOf[NnByteListList], nestedArrayBson, b => NnByteListList(List(List(b)))),
    Position("a Map[String, List[_]]", classOf[NnByteMapList], mapOfArrayBson, b => NnByteMapList(Map("k" -> List(b)))),
    Position("an Option[List[_]]", classOf[NnByteOptionList], arrayBson, b => NnByteOptionList(Some(List(b))))
  )

  private val shortPositions: List[Position[Short, ? <: Product]] = List(
    Position("a direct field", classOf[NnShortDirect], directBson, NnShortDirect(_)),
    Position("an Option", classOf[NnShortOption], directBson, s => NnShortOption(Some(s))),
    Position("a List", classOf[NnShortList], arrayBson, s => NnShortList(List(s))),
    Position("a Vector", classOf[NnShortVector], arrayBson, s => NnShortVector(Vector(s))),
    Position("a Set", classOf[NnShortSet], arrayBson, s => NnShortSet(Set(s))),
    Position("a Map value", classOf[NnShortMap], mapBson, s => NnShortMap(Map("k" -> s))),
    Position("a List[List[_]]", classOf[NnShortListList], nestedArrayBson, s => NnShortListList(List(List(s)))),
    Position("a Map[String, List[_]]", classOf[NnShortMapList], mapOfArrayBson, s => NnShortMapList(Map("k" -> List(s)))),
    Position("an Option[List[_]]", classOf[NnShortOptionList], arrayBson, s => NnShortOptionList(Some(List(s))))
  )

  private val charPositions: List[Position[Char, ? <: Product]] = List(
    Position("a direct field", classOf[NnCharDirect], directBson, NnCharDirect(_)),
    Position("an Option", classOf[NnCharOption], directBson, c => NnCharOption(Some(c))),
    Position("a List", classOf[NnCharList], arrayBson, c => NnCharList(List(c))),
    Position("a Vector", classOf[NnCharVector], arrayBson, c => NnCharVector(Vector(c))),
    Position("a Set", classOf[NnCharSet], arrayBson, c => NnCharSet(Set(c))),
    Position("a Map value", classOf[NnCharMap], mapBson, c => NnCharMap(Map("k" -> c))),
    Position("a List[List[_]]", classOf[NnCharListList], nestedArrayBson, c => NnCharListList(List(List(c)))),
    Position("a Map[String, List[_]]", classOf[NnCharMapList], mapOfArrayBson, c => NnCharMapList(Map("k" -> List(c)))),
    Position("an Option[List[_]]", classOf[NnCharOptionList], arrayBson, c => NnCharOptionList(Some(List(c))))
  )

  /** The boundaries and representative in-range values, all of which must decode exactly. */
  private val byteAccepted = List[Byte](Byte.MinValue, -1, 0, Byte.MaxValue)
  private val shortAccepted = List[Short](Short.MinValue, -1, 0, 300, Short.MaxValue)
  private val charAccepted = List[Char](Char.MinValue, 'A', '\ud800', Char.MaxValue)

  /** Just outside both boundaries, and values that 1.0.2 wrapped to an unrelated in-range value. */
  private val byteRejected = List(Byte.MinValue - 1, Byte.MaxValue + 1, 300, -300, Int.MaxValue, Int.MinValue)
  private val shortRejected = List(Short.MinValue - 1, Short.MaxValue + 1, 70000, -70000)
  private val charRejected = List(Char.MinValue - 1, Char.MaxValue + 1, 70000)

  private def acceptedCases[S](label: String, positions: List[Position[S, ? <: Product]], values: List[S], boxed: Class[?])(
      toInt: S => Int
  ): Unit =
    for pos <- positions; value <- values do
      s"$label in ${pos.name}" should s"decode Int32 ${toInt(value)} exactly, as a ${boxed.getSimpleName}" in {
        val decoded = kit(pos.cls).decode(field(pos.place(BsonInt32(toInt(value)))))
        decoded shouldBe pos.build(value)
        leafClasses(decoded) shouldBe List(boxed)
      }

  private def rejectedCases[S](label: String, positions: List[Position[S, ? <: Product]], values: List[Int]): Unit =
    for pos <- positions; value <- values do
      s"$label in ${pos.name}" should s"reject Int32 $value with the driver's message, never wrap it" in {
        val e = the[BsonInvalidOperationException] thrownBy kit(pos.cls).decode(field(pos.place(BsonInt32(value))))
        e.getMessage shouldBe s"$value can not be converted into a $label."
      }

  acceptedCases("Byte", bytePositions, byteAccepted, classOf[java.lang.Byte])(_.toInt)
  rejectedCases("Byte", bytePositions, byteRejected)
  acceptedCases("Short", shortPositions, shortAccepted, classOf[java.lang.Short])(_.toInt)
  rejectedCases("Short", shortPositions, shortRejected)
  acceptedCases("Char", charPositions, charAccepted, classOf[java.lang.Character])(_.toInt)
  rejectedCases("Char", charPositions, charRejected)

  // ----------------------------------------------------------------------------------------------------------------------------------
  // Unchanged: the other BSON numeric types reach the driver's own codecs, which already checked range and precision; Char also reads a
  // one-character string; null keeps its documented default. The out-of-range message is now the same for Int32 and Int64.
  // ----------------------------------------------------------------------------------------------------------------------------------

  private def decodeDirect[T](cls: Class[T], value: BsonValue): T = kit(cls).decode(field(value))

  "Byte and Short from other BSON numeric types" should "decode in-range Int64, integral Double and Decimal128 values, as before" in {
    decodeDirect(classOf[NnByteDirect], BsonInt64(-128L)) shouldBe NnByteDirect(Byte.MinValue)
    decodeDirect(classOf[NnByteDirect], BsonDouble(127.0)) shouldBe NnByteDirect(Byte.MaxValue)
    decodeDirect(classOf[NnByteDirect], BsonDecimal128(Decimal128.parse("5"))) shouldBe NnByteDirect(5)
    decodeDirect(classOf[NnShortDirect], BsonInt64(32767L)) shouldBe NnShortDirect(Short.MaxValue)
    decodeDirect(classOf[NnShortDirect], BsonDouble(-32768.0)) shouldBe NnShortDirect(Short.MinValue)
  }

  it should "reject an out-of-range Int64 with the same message as an out-of-range Int32" in {
    (the[BsonInvalidOperationException] thrownBy decodeDirect(classOf[NnByteDirect], BsonInt64(300L))).getMessage shouldBe
      "300 can not be converted into a Byte."
    (the[BsonInvalidOperationException] thrownBy decodeDirect(classOf[NnShortDirect], BsonInt64(70000L))).getMessage shouldBe
      "70000 can not be converted into a Short."
  }

  it should "reject a fractional Double, as before" in {
    a[BsonInvalidOperationException] should be thrownBy decodeDirect(classOf[NnByteDirect], BsonDouble(5.5))
    a[BsonInvalidOperationException] should be thrownBy decodeDirect(classOf[NnShortDirect], BsonDouble(5.5))
  }

  "Char from other BSON types" should "decode a one-character string, as before" in {
    decodeDirect(classOf[NnCharDirect], BsonString("x")) shouldBe NnCharDirect('x')
    kit(classOf[NnCharListList]).decode(field(arr(arr(BsonString("x"))))) shouldBe NnCharListList(List(List('x')))
  }

  it should "reject a longer string and non-string numeric types other than Int32, as before" in {
    a[BsonInvalidOperationException] should be thrownBy decodeDirect(classOf[NnCharDirect], BsonString("xy"))
    a[BsonInvalidOperationException] should be thrownBy decodeDirect(classOf[NnCharDirect], BsonInt64(65L))
  }

  "A null narrow value" should "keep decoding to the type's default, as documented (not part of ADR-002)" in {
    decodeDirect(classOf[NnByteDirect], BsonNull.VALUE) shouldBe NnByteDirect(0)
    decodeDirect(classOf[NnShortDirect], BsonNull.VALUE) shouldBe NnShortDirect(0)
    decodeDirect(classOf[NnCharDirect], BsonNull.VALUE) shouldBe NnCharDirect('\u0000')
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // Encoding is unchanged: the boundaries are written exactly as before (Int32, and a string for Char in a nested collection, which the
  // driver writes).
  // ----------------------------------------------------------------------------------------------------------------------------------

  "Encoding Byte, Short and Char boundaries" should "produce the same documents as before" in {
    val i = (n: Int) => BsonInt32(n)
    kit(classOf[NnByteDirect]).encode(NnByteDirect(Byte.MinValue)) shouldBe field(i(-128))
    kit(classOf[NnByteOption]).encode(NnByteOption(Some(Byte.MaxValue))) shouldBe field(i(127))
    kit(classOf[NnByteList]).encode(NnByteList(List(Byte.MinValue, Byte.MaxValue))) shouldBe field(arr(i(-128), i(127)))
    kit(classOf[NnByteVector]).encode(NnByteVector(Vector(Byte.MaxValue))) shouldBe field(arr(i(127)))
    kit(classOf[NnByteSet]).encode(NnByteSet(Set(Byte.MinValue))) shouldBe field(arr(i(-128)))
    kit(classOf[NnByteMap]).encode(NnByteMap(Map("k" -> Byte.MaxValue))) shouldBe field(new BsonDocument("k", i(127)))
    kit(classOf[NnByteListList]).encode(NnByteListList(List(List(Byte.MinValue)))) shouldBe field(arr(arr(i(-128))))
    kit(classOf[NnShortDirect]).encode(NnShortDirect(Short.MaxValue)) shouldBe field(i(32767))
    kit(classOf[NnShortList]).encode(NnShortList(List(Short.MinValue))) shouldBe field(arr(i(-32768)))
    kit(classOf[NnShortMap]).encode(NnShortMap(Map("k" -> Short.MinValue))) shouldBe field(new BsonDocument("k", i(-32768)))
    kit(classOf[NnCharDirect]).encode(NnCharDirect(Char.MaxValue)) shouldBe field(i(65535))
    kit(classOf[NnCharOption]).encode(NnCharOption(Some(Char.MinValue))) shouldBe field(i(0))
    kit(classOf[NnCharList]).encode(NnCharList(List('A'))) shouldBe field(arr(i(65)))
    kit(classOf[NnCharMap]).encode(NnCharMap(Map("k" -> 'A'))) shouldBe field(new BsonDocument("k", i(65)))
    kit(classOf[NnCharListList]).encode(NnCharListList(List(List('A')))) shouldBe field(arr(arr(BsonString("A"))))
  }

end NumericNarrowingSpec
