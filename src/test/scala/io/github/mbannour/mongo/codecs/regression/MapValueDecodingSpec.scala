package io.github.mbannour.mongo.codecs.regression

import org.bson.codecs.configuration.CodecRegistry
import org.bson.{
  BsonArray,
  BsonBoolean,
  BsonDocument,
  BsonDouble,
  BsonInt32,
  BsonInt64,
  BsonInvalidOperationException,
  BsonString,
  BsonValue
}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import io.github.mbannour.mongo.codecs.RegistryBuilder$package.RegistryBuilder.*
import io.github.mbannour.mongo.codecs.regression.MapValueDecodingModels.*
import io.github.mbannour.mongo.codecs.{CodecTestKit, RegistryBuilder}

/** F-04 (MSC-P0-02): every value of a `Map[String, V]` is decoded as `V`, whatever its key, and never with the type of a field of the
  * enclosing model that happens to share the key's name.
  *
  * Fixed in TASK-003. The tests below were run against the unfixed decoder before the fix was kept: the decode and round-trip tests marked
  * "(failed before the fix)" failed then; the encode tests and the "established behavior" tests passed then and must keep passing. Expected
  * documents are written by hand from `org.bson` value classes; none is produced by the codec under test.
  *
  * Runtime types are checked with `boxed`, which reads the map as `Map[String, Any]`: `==` on numbers is cooperative (`5 == 5L`), and
  * reading a value through its static type would insert an unboxing cast, so neither could see a wrongly typed value.
  */
class MapValueDecodingSpec extends AnyFlatSpec with Matchers:

  private val base: CodecRegistry = RegressionRegistries.driverDefaults

  private lazy val registry: CodecRegistry =
    RegistryBuilder
      .from(base)
      .withCodecs(MoneyCodec, TaggedCodec)
      .registerAll[
        (
            Leaf,
            ProductSibling,
            ListSibling,
            BooleanSibling,
            IntSiblingLongMap,
            LongSiblingDoubleMap,
            DoubleSiblingFloatMap,
            IntSiblingNarrowMaps,
            NestedMaps,
            Priced,
            Catalog,
            Holder,
            HolderOwner,
            Wallet,
            TaggedMap
        )
      ]
      .build

  private def kit[T](cls: Class[T]): CodecTestKit[T] = CodecTestKit(registry.get(cls))

  private def doc(entries: (String, BsonValue)*): BsonDocument =
    val d = new BsonDocument()
    entries.foreach((k, v) => d.append(k, v))
    d

  private def boxed(m: Map[String, ?]): Map[String, Class[?]] =
    m.asInstanceOf[Map[String, Any]].map((k, v) => k -> v.getClass)

  // ------------------------------------------------------------------------------------------------------------------------------------
  // A — sibling of an incompatible type
  // ------------------------------------------------------------------------------------------------------------------------------------

  "A map whose key equals a sibling field of an incompatible type" should "encode unchanged (product sibling)" in {
    kit(classOf[ProductSibling]).encode(ProductSibling(Leaf(1), Map("leaf" -> 2, "x" -> 3))) shouldBe
      doc("leaf" -> doc("x" -> BsonInt32(1)), "m" -> doc("leaf" -> BsonInt32(2), "x" -> BsonInt32(3)))
  }

  it should "decode as the map's value type (product sibling) (failed before the fix)" in {
    kit(classOf[ProductSibling]).decode(
      doc("leaf" -> doc("x" -> BsonInt32(1)), "m" -> doc("leaf" -> BsonInt32(2), "x" -> BsonInt32(3)))
    ) shouldBe ProductSibling(Leaf(1), Map("leaf" -> 2, "x" -> 3))
  }

  it should "encode unchanged (collection sibling)" in {
    kit(classOf[ListSibling]).encode(ListSibling(List("a"), Map("tags" -> "t"))) shouldBe
      doc("tags" -> BsonArray(java.util.List.of(BsonString("a"))), "m" -> doc("tags" -> BsonString("t")))
  }

  it should "decode as the map's value type (collection sibling) (failed before the fix)" in {
    val k = kit(classOf[ListSibling])
    k.decode(doc("tags" -> BsonArray(java.util.List.of(BsonString("a"))), "m" -> doc("tags" -> BsonString("t")))) shouldBe
      ListSibling(List("a"), Map("tags" -> "t"))
    k.decode(k.encode(ListSibling(List("a"), Map("tags" -> "t")))) shouldBe ListSibling(List("a"), Map("tags" -> "t"))
  }

  it should "decode as the map's value type (boolean sibling) (failed before the fix)" in {
    val decoded = kit(classOf[BooleanSibling]).decode(doc("flag" -> BsonBoolean.TRUE, "m" -> doc("flag" -> BsonDouble(0.5))))
    decoded shouldBe BooleanSibling(true, Map("flag" -> 0.5))
    boxed(decoded.m) shouldBe Map("flag" -> classOf[java.lang.Double])
  }

  // ------------------------------------------------------------------------------------------------------------------------------------
  // B — sibling of a type that can read the value: no exception, but the wrong boxed type inside the map
  // ------------------------------------------------------------------------------------------------------------------------------------

  "A map whose key equals a sibling field of a compatible type" should "hold Long values in Map[String, Long] (Int sibling) (failed before the fix)" in {
    val decoded = kit(classOf[IntSiblingLongMap]).decode(doc("n" -> BsonInt32(1), "m" -> doc("n" -> BsonInt64(5L), "o" -> BsonInt64(6L))))
    boxed(decoded.m) shouldBe Map("n" -> classOf[java.lang.Long], "o" -> classOf[java.lang.Long])
    decoded shouldBe IntSiblingLongMap(1, Map("n" -> 5L, "o" -> 6L))
  }

  it should "hold Double values in Map[String, Double] (Long sibling) (failed before the fix)" in {
    val decoded = kit(classOf[LongSiblingDoubleMap]).decode(doc("n" -> BsonInt64(1L), "m" -> doc("n" -> BsonDouble(2.0))))
    boxed(decoded.m) shouldBe Map("n" -> classOf[java.lang.Double])
  }

  it should "hold Float values in Map[String, Float] (Double sibling) (failed before the fix)" in {
    // Decode only here; encoding Map[String, Float] was F-01 (fixed in TASK-004), covered with a colliding key in FloatContainerSpec.
    val decoded = kit(classOf[DoubleSiblingFloatMap]).decode(doc("n" -> BsonDouble(1.0), "m" -> doc("n" -> BsonDouble(1.5))))
    boxed(decoded.m) shouldBe Map("n" -> classOf[java.lang.Float])
  }

  it should "hold Short and Byte values in Map[String, Short] / Map[String, Byte] (Int sibling) (failed before the fix)" in {
    val decoded = kit(classOf[IntSiblingNarrowMaps]).decode(
      doc("n" -> BsonInt32(1), "s" -> doc("n" -> BsonInt32(300)), "b" -> doc("n" -> BsonInt32(7)))
    )
    boxed(decoded.s) shouldBe Map("n" -> classOf[java.lang.Short])
    boxed(decoded.b) shouldBe Map("n" -> classOf[java.lang.Byte])
  }

  it should "encode the compatible-type models unchanged" in {
    kit(classOf[IntSiblingLongMap]).encode(IntSiblingLongMap(1, Map("n" -> 5L))) shouldBe
      doc("n" -> BsonInt32(1), "m" -> doc("n" -> BsonInt64(5L)))
    kit(classOf[LongSiblingDoubleMap]).encode(LongSiblingDoubleMap(1L, Map("n" -> 2.0))) shouldBe
      doc("n" -> BsonInt64(1L), "m" -> doc("n" -> BsonDouble(2.0)))
    kit(classOf[IntSiblingNarrowMaps]).encode(IntSiblingNarrowMaps(1, Map("n" -> 300.toShort), Map("n" -> 7.toByte))) shouldBe
      doc("n" -> BsonInt32(1), "s" -> doc("n" -> BsonInt32(300)), "b" -> doc("n" -> BsonInt32(7)))
  }

  // ------------------------------------------------------------------------------------------------------------------------------------
  // E — nested containers: keys at every depth are data, not field names
  // ------------------------------------------------------------------------------------------------------------------------------------

  private val nestedValue = NestedMaps(
    count = "c",
    mm = Map("count" -> Map("count" -> 1, "mm" -> 2)),
    ml = Map("count" -> List(3, 4)),
    lm = List(Map("count" -> 5, "lm" -> 6)),
    om = Some(Map("count" -> 7, "om" -> 8))
  )

  private val nestedDocument = doc(
    "count" -> BsonString("c"),
    "mm" -> doc("count" -> doc("count" -> BsonInt32(1), "mm" -> BsonInt32(2))),
    "ml" -> doc("count" -> BsonArray(java.util.List.of(BsonInt32(3), BsonInt32(4)))),
    "lm" -> BsonArray(java.util.List.of(doc("count" -> BsonInt32(5), "lm" -> BsonInt32(6)))),
    "om" -> doc("count" -> BsonInt32(7), "om" -> BsonInt32(8))
  )

  "Nested maps whose keys equal field names at any depth" should "encode unchanged" in {
    kit(classOf[NestedMaps]).encode(nestedValue) shouldBe nestedDocument
  }

  it should "decode a hand-written document (failed before the fix)" in {
    val decoded = kit(classOf[NestedMaps]).decode(nestedDocument)
    decoded shouldBe nestedValue
    boxed(decoded.mm("count")) shouldBe Map("count" -> classOf[java.lang.Integer], "mm" -> classOf[java.lang.Integer])
    boxed(decoded.lm.head) shouldBe Map("count" -> classOf[java.lang.Integer], "lm" -> classOf[java.lang.Integer])
    boxed(decoded.om.get) shouldBe Map("count" -> classOf[java.lang.Integer], "om" -> classOf[java.lang.Integer])
  }

  it should "round-trip (failed before the fix)" in {
    val k = kit(classOf[NestedMaps])
    k.decode(k.encode(nestedValue)) shouldBe nestedValue
  }

  // ------------------------------------------------------------------------------------------------------------------------------------
  // F — products as map values keep their own metadata (including a renamed field)
  // ------------------------------------------------------------------------------------------------------------------------------------

  private val catalogValue = Catalog("c", true, Map("count" -> Priced(10, 1), "p" -> Priced(20, 2)))
  private val catalogDocument = doc(
    "count" -> BsonString("c"),
    "p" -> BsonBoolean.TRUE,
    "items" -> doc(
      "count" -> doc("p" -> BsonInt32(10), "count" -> BsonInt32(1)),
      "p" -> doc("p" -> BsonInt32(20), "count" -> BsonInt32(2))
    )
  )

  "A map of products" should "encode each product with its own field names, including a renamed one" in {
    kit(classOf[Catalog]).encode(catalogValue) shouldBe catalogDocument
  }

  it should "decode each product with its own metadata when keys equal enclosing and product field names (failed before the fix)" in {
    kit(classOf[Catalog]).decode(catalogDocument) shouldBe catalogValue
  }

  it should "round-trip (failed before the fix)" in {
    val k = kit(classOf[Catalog])
    k.decode(k.encode(catalogValue)) shouldBe catalogValue
  }

  // ------------------------------------------------------------------------------------------------------------------------------------
  // G — maps inside nested products
  // ------------------------------------------------------------------------------------------------------------------------------------

  private val ownerValue = HolderOwner(
    label = 9L,
    holder = Holder("h", Map("count" -> 1, "label" -> 2)),
    holders = List(Holder("i", Map("count" -> 3))),
    byKey = Map("holder" -> Holder("j", Map("count" -> 4, "byKey" -> 5)))
  )

  private def holderDoc(count: String, entries: (String, Int)*): BsonDocument =
    doc("count" -> BsonString(count), "m" -> doc(entries.map((k, v) => k -> (BsonInt32(v): BsonValue))*))

  private val ownerDocument = doc(
    "label" -> BsonInt64(9L),
    "holder" -> holderDoc("h", "count" -> 1, "label" -> 2),
    "holders" -> BsonArray(java.util.List.of(holderDoc("i", "count" -> 3))),
    "byKey" -> doc("holder" -> holderDoc("j", "count" -> 4, "byKey" -> 5))
  )

  "A map inside a nested product" should "encode unchanged" in {
    kit(classOf[HolderOwner]).encode(ownerValue) shouldBe ownerDocument
  }

  it should "decode with keys equal to the nested product's and the outer product's field names (failed before the fix)" in {
    val decoded = kit(classOf[HolderOwner]).decode(ownerDocument)
    decoded shouldBe ownerValue
    boxed(decoded.holder.m) shouldBe Map("count" -> classOf[java.lang.Integer], "label" -> classOf[java.lang.Integer])
  }

  it should "round-trip (failed before the fix)" in {
    val k = kit(classOf[HolderOwner])
    k.decode(k.encode(ownerValue)) shouldBe ownerValue
  }

  // ------------------------------------------------------------------------------------------------------------------------------------
  // H — custom codecs for map values are still resolved from the registry
  // ------------------------------------------------------------------------------------------------------------------------------------

  "A map whose value type has a custom codec" should "encode through the custom codec" in {
    kit(classOf[Wallet]).encode(Wallet(1, Map("money" -> Money(250L)))) shouldBe
      doc("money" -> BsonInt32(1), "balances" -> doc("money" -> BsonString("250c")))
  }

  it should "decode through the custom codec when a key equals a sibling field (failed before the fix)" in {
    val decoded = kit(classOf[Wallet]).decode(doc("money" -> BsonInt32(1), "balances" -> doc("money" -> BsonString("250c"))))
    decoded shouldBe Wallet(1, Map("money" -> Money(250L)))
    boxed(decoded.balances) shouldBe Map("money" -> classOf[Money])
  }

  it should "decode through the custom codec of a never-derived case class value, with a key equal to a sibling field (failed before the fix)" in {
    val document =
      doc("custom" -> BsonString("s"), "m" -> doc("custom" -> doc("custom" -> BsonInt32(4)), "k" -> doc("custom" -> BsonInt32(5))))
    kit(classOf[TaggedMap]).encode(TaggedMap("s", Map("custom" -> Tagged(4), "k" -> Tagged(5)))) shouldBe document
    kit(classOf[TaggedMap]).decode(document) shouldBe TaggedMap("s", Map("custom" -> Tagged(4), "k" -> Tagged(5)))
  }

  // ------------------------------------------------------------------------------------------------------------------------------------
  // J — malformed values: rejected, never coerced; established conversions are unchanged
  // ------------------------------------------------------------------------------------------------------------------------------------

  "A map value of the wrong BSON type" should "be rejected even when the colliding sibling's type could read it (silently accepted before the fix)" in {
    // Before the fix this decoded to MapKeyClash("x", Map("count" -> "y")): a String inside a Map[String, Int].
    val clash = CodecTestKit(
      RegistryBuilder.from(base).register[FindingRegressionModels.MapKeyClash].build.get(classOf[FindingRegressionModels.MapKeyClash])
    )
    a[BsonInvalidOperationException] should be thrownBy clash.decode(
      doc("count" -> BsonString("x"), "m" -> doc("count" -> BsonString("y")))
    )
  }

  it should "be rejected for an ordinary key as well (established behavior)" in {
    a[BsonInvalidOperationException] should be thrownBy
      kit(classOf[ProductSibling]).decode(doc("leaf" -> doc("x" -> BsonInt32(1)), "m" -> doc("other" -> BsonString("y"))))
  }

  "Numeric conversions of map values" should "keep the driver's lossless Int64-to-Int conversion for ordinary keys (established) and apply it to colliding keys (failed before the fix)" in {
    val decoded = kit(classOf[ProductSibling]).decode(
      doc("leaf" -> doc("x" -> BsonInt32(1)), "m" -> doc("leaf" -> BsonInt64(5L), "o" -> BsonInt64(6L)))
    )
    decoded.m shouldBe Map("leaf" -> 5, "o" -> 6)
    boxed(decoded.m) shouldBe Map("leaf" -> classOf[java.lang.Integer], "o" -> classOf[java.lang.Integer])
  }

  it should "reject a lossy Int64 or Double for an Int map value (established behavior)" in {
    val k = kit(classOf[ProductSibling])
    a[BsonInvalidOperationException] should be thrownBy
      k.decode(doc("leaf" -> doc("x" -> BsonInt32(1)), "m" -> doc("o" -> BsonInt64(1L << 40))))
    a[BsonInvalidOperationException] should be thrownBy
      k.decode(doc("leaf" -> doc("x" -> BsonInt32(1)), "m" -> doc("o" -> BsonDouble(1.5))))
  }
end MapValueDecodingSpec
