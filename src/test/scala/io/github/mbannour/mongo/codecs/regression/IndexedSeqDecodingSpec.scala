package io.github.mbannour.mongo.codecs.regression

import org.bson.codecs.configuration.CodecRegistry
import org.bson.{BsonArray, BsonDocument, BsonDouble, BsonInt32, BsonInvalidOperationException, BsonString, BsonValue}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import io.github.mbannour.mongo.codecs.RegistryBuilder$package.RegistryBuilder.*
import io.github.mbannour.mongo.codecs.regression.IndexedSeqDecodingModels.*
import io.github.mbannour.mongo.codecs.{CodecTestKit, RegistryBuilder}

/** F-11 (ADR-004 option A): a field declared `IndexedSeq[T]`, `scala.collection.immutable.IndexedSeq[T]` or
  * `scala.collection.IndexedSeq[T]` decodes from a BSON array into a `Vector`, which conforms to all three. Up to this change the decoder
  * built a `List`, which is not an `IndexedSeq`, so the field failed with "Error casting field" (or, nested inside another collection,
  * decoded into an ill-typed value). Encoding was already correct and is unchanged.
  *
  * Every stored document is written by hand from `org.bson` value classes; none is produced by the codec under test. Runtime classes are
  * asserted explicitly, because collection equality ignores the concrete type (`List(1) == Vector(1)`).
  */
class IndexedSeqDecodingSpec extends AnyFlatSpec with Matchers:

  private lazy val registry: CodecRegistry = RegistryBuilder
    .from(RegressionRegistries.driverDefaults)
    .registerAll[(IxInt, IxImmutable, IxCollection, IxString, IxFloat, IxItem, IxModels, IxByte, IxShort, IxChar)]
    .registerAll[(IxOption, IxInList, IxOfList, IxInMap, IxArraySeq, IxArrayBuffer, IxMutableIndexedSeq, IxIterable, IxCollectionSeq)]
    .build

  private def kit[T](cls: Class[T]): CodecTestKit[T] = CodecTestKit(registry.get(cls))

  private def arr(values: BsonValue*): BsonArray =
    val a = new BsonArray()
    values.foreach(v => a.add(v))
    a

  private def ints(ns: Int*): BsonArray = arr(ns.map(n => BsonInt32(n))*)

  private def field(value: BsonValue): BsonDocument = new BsonDocument("v", value)

  private def assertVector(value: Any): Unit =
    value shouldBe a[Vector[?]]
    value shouldBe a[scala.collection.immutable.IndexedSeq[?]]

  // ----------------------------------------------------------------------------------------------------------------------------------
  // A. Direct IndexedSeq[Int]: shape, order, duplicates, exact BSON both ways.
  // ----------------------------------------------------------------------------------------------------------------------------------

  private val directCases: List[(String, IndexedSeq[Int])] = List(
    "an empty IndexedSeq" -> IndexedSeq.empty,
    "a single element" -> IndexedSeq(7),
    "several elements, in order" -> IndexedSeq(3, 1, 2),
    "duplicate elements" -> IndexedSeq(5, 5, 1, 5)
  )

  for (label, values) <- directCases do
    "IndexedSeq[Int]" should s"decode $label from a hand-written array, keeping order and duplicates, into a Vector" in {
      val decoded = kit(classOf[IxInt]).decode(field(ints(values*)))
      decoded.v.toList shouldBe values.toList
      assertVector(decoded.v)
    }

    it should s"encode $label as the same BSON array as before" in {
      kit(classOf[IxInt]).encode(IxInt(values)) shouldBe field(ints(values*))
    }

    it should s"round-trip $label" in {
      val k = kit(classOf[IxInt])
      val back = k.decode(k.encode(IxInt(values)))
      back.v.toList shouldBe values.toList
      assertVector(back.v)
    }
  end for

  // ----------------------------------------------------------------------------------------------------------------------------------
  // B. Declared forms: each decodes to a Vector, an instance of the declared class.
  // ----------------------------------------------------------------------------------------------------------------------------------

  "scala.collection.immutable.IndexedSeq[Int]" should "decode into a Vector, an instance of the declared type" in {
    val decoded = kit(classOf[IxImmutable]).decode(field(ints(1, 2)))
    decoded.v.toList shouldBe List(1, 2)
    assertVector(decoded.v)
  }

  "scala.collection.IndexedSeq[Int]" should "decode into a Vector, an instance of the declared type" in {
    val decoded = kit(classOf[IxCollection]).decode(field(ints(1, 2)))
    decoded.v.toList shouldBe List(1, 2)
    decoded.v shouldBe a[Vector[?]]
    decoded.v shouldBe a[scala.collection.IndexedSeq[?]]
  }

  it should "encode as a BSON array" in {
    kit(classOf[IxCollection]).encode(IxCollection(Vector(1, 2))) shouldBe field(ints(1, 2))
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // C. Element types.
  // ----------------------------------------------------------------------------------------------------------------------------------

  "IndexedSeq[String]" should "decode and encode exactly" in {
    val stored = field(arr(BsonString("b"), BsonString("a"), BsonString("b")))
    val decoded = kit(classOf[IxString]).decode(stored)
    decoded.v.toList shouldBe List("b", "a", "b")
    assertVector(decoded.v)
    kit(classOf[IxString]).encode(IxString(Vector("b", "a", "b"))) shouldBe stored
  }

  "IndexedSeq[Float]" should "decode stored doubles into Float elements and encode as BSON doubles, as a List[Float] does" in {
    val stored = field(arr(BsonDouble(1.5), BsonDouble(-0.25)))
    val decoded = kit(classOf[IxFloat]).decode(stored)
    decoded.v.toList shouldBe List(1.5f, -0.25f)
    decoded.v.map(_.asInstanceOf[Any].getClass) shouldBe Vector(classOf[java.lang.Float], classOf[java.lang.Float])
    assertVector(decoded.v)
    kit(classOf[IxFloat]).encode(IxFloat(Vector(1.5f, -0.25f))) shouldBe stored
  }

  "IndexedSeq of a case class" should "decode nested documents into the model and encode them as before" in {
    val stored = field(
      arr(
        new BsonDocument("n", BsonInt32(1)).append("s", BsonString("x")),
        new BsonDocument("n", BsonInt32(2)).append("s", BsonString("y"))
      )
    )
    val decoded = kit(classOf[IxModels]).decode(stored)
    decoded.v.toList shouldBe List(IxItem(1, "x"), IxItem(2, "y"))
    assertVector(decoded.v)
    kit(classOf[IxModels]).encode(IxModels(Vector(IxItem(1, "x"), IxItem(2, "y")))) shouldBe stored
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // D. Nested positions. The inner value's runtime class is checked: element types are erased, so a wrong inner class would otherwise
  // go unnoticed until first use.
  // ----------------------------------------------------------------------------------------------------------------------------------

  "Option[IndexedSeq[Int]]" should "decode Some(array) into Some(Vector) and a missing field into None" in {
    val decoded = kit(classOf[IxOption]).decode(field(ints(4, 2)))
    decoded.v.map(_.toList) shouldBe Some(List(4, 2))
    assertVector(decoded.v.get)
    kit(classOf[IxOption]).decode(new BsonDocument()) shouldBe IxOption(None)
  }

  it should "encode Some as the array, as before" in {
    kit(classOf[IxOption]).encode(IxOption(Some(Vector(4, 2)))) shouldBe field(ints(4, 2))
  }

  "List[IndexedSeq[Int]]" should "decode each inner array into a Vector" in {
    val decoded = kit(classOf[IxInList]).decode(field(arr(ints(1, 2), ints(), ints(3))))
    decoded.v.map(_.toList) shouldBe List(List(1, 2), Nil, List(3))
    decoded.v.foreach(assertVector)
  }

  it should "encode as nested arrays, as before" in {
    kit(classOf[IxInList]).encode(IxInList(List(Vector(1, 2), Vector(3)))) shouldBe field(arr(ints(1, 2), ints(3)))
  }

  "IndexedSeq[List[Int]]" should "decode into a Vector of Lists" in {
    val decoded = kit(classOf[IxOfList]).decode(field(arr(ints(1), ints(2, 3))))
    decoded.v.toList shouldBe List(List(1), List(2, 3))
    assertVector(decoded.v)
    decoded.v.foreach(inner => inner shouldBe a[List[?]])
  }

  "Map[String, IndexedSeq[Int]]" should "decode each value into a Vector" in {
    val decoded = kit(classOf[IxInMap]).decode(field(new BsonDocument("a", ints(1, 2)).append("b", ints())))
    decoded.v.view.mapValues(_.toList).toMap shouldBe Map("a" -> List(1, 2), "b" -> Nil)
    decoded.v.values.foreach(assertVector)
  }

  it should "encode as an embedded document of arrays, as before" in {
    kit(classOf[IxInMap]).encode(IxInMap(Map("a" -> Vector(1, 2)))) shouldBe field(new BsonDocument("a", ints(1, 2)))
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // E. Numeric narrowing (ADR-002) applies inside IndexedSeq too.
  // ----------------------------------------------------------------------------------------------------------------------------------

  "IndexedSeq[Byte] / [Short] / [Char]" should "decode in-range boundaries exactly" in {
    kit(classOf[IxByte]).decode(field(ints(-128, 127))).v.toList shouldBe List(Byte.MinValue, Byte.MaxValue)
    kit(classOf[IxShort]).decode(field(ints(-32768, 32767))).v.toList shouldBe List(Short.MinValue, Short.MaxValue)
    kit(classOf[IxChar]).decode(field(ints(0, 65535))).v.toList shouldBe List(Char.MinValue, Char.MaxValue)
  }

  it should "reject out-of-range Int32 elements instead of wrapping them" in {
    (the[BsonInvalidOperationException] thrownBy kit(classOf[IxByte]).decode(field(ints(1, 300)))).getMessage shouldBe
      "300 can not be converted into a Byte."
    (the[BsonInvalidOperationException] thrownBy kit(classOf[IxShort]).decode(field(ints(70000)))).getMessage shouldBe
      "70000 can not be converted into a Short."
    (the[BsonInvalidOperationException] thrownBy kit(classOf[IxChar]).decode(field(ints(-1)))).getMessage shouldBe
      "-1 can not be converted into a Char."
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // F. The rest of the approved contract (ADR-004) is unchanged: Iterable and collection.Seq still decode, as a List.
  // ----------------------------------------------------------------------------------------------------------------------------------

  "Iterable[Int] and scala.collection.Seq[Int]" should "keep decoding as before, into a List that conforms to the declared type" in {
    val it = kit(classOf[IxIterable]).decode(field(ints(2, 1))).v
    it.toList shouldBe List(2, 1)
    it shouldBe a[List[?]]
    val cs = kit(classOf[IxCollectionSeq]).decode(field(ints(2, 1))).v
    cs.toList shouldBe List(2, 1)
    cs shouldBe a[List[?]]
    cs shouldBe a[scala.collection.Seq[?]]
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // G. Kinds that stay unsupported keep failing exactly as before (ADR-004: no new kinds beyond IndexedSeq).
  // ----------------------------------------------------------------------------------------------------------------------------------

  private def assertStillUnsupported[T](cls: Class[T], declared: String): Unit =
    val e = the[RuntimeException] thrownBy kit(cls).decode(field(ints(1, 2)))
    e.getMessage should startWith(s"Error casting field v. Expected: $declared")
    e.getMessage should endWith("Actual: scala.collection.immutable.$colon$colon")

  "Unsupported collection kinds" should "keep failing on decode with the existing message: immutable.ArraySeq" in {
    assertStillUnsupported(classOf[IxArraySeq], "scala.collection.immutable.ArraySeq[scala.Int]")
  }

  it should "keep failing on decode with the existing message: mutable.ArrayBuffer" in {
    assertStillUnsupported(classOf[IxArrayBuffer], "scala.collection.mutable.ArrayBuffer[scala.Int]")
  }

  it should "keep failing on decode with the existing message: mutable.IndexedSeq" in {
    assertStillUnsupported(classOf[IxMutableIndexedSeq], "scala.collection.mutable.IndexedSeq[scala.Int]")
  }

end IndexedSeqDecodingSpec
