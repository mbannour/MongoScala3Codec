package io.github.mbannour.mongo.codecs.regression

import java.util.UUID

import scala.compiletime.testing.typeCheckErrors
import scala.util.Try

import org.bson.codecs.Codec
import org.bson.codecs.configuration.CodecRegistry
import org.bson.types.ObjectId
import org.bson.{
  BsonBinary,
  BsonBinarySubType,
  BsonDocument,
  BsonInt32,
  BsonInvalidOperationException,
  BsonNull,
  BsonObjectId,
  BsonString,
  BsonType
}
import org.scalatest.exceptions.TestFailedException
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import io.github.mbannour.fields.{MongoFieldMapper, MongoPath}
import io.github.mbannour.mongo.codecs.RegistryBuilder$package.RegistryBuilder.*
import io.github.mbannour.mongo.codecs.regression.FindingRegressionModels.*
import io.github.mbannour.mongo.codecs.{BsonCodec, CodecConfig, CodecTestKit, EnumValueCodecProvider, RegistryBuilder}

/** One traceable regression per finding of `docs/architecture/TECHNICAL_AUDIT.md` (F-01 … F-13).
  *
  * Test names start with the finding identifier and one of:
  *
  *   - `[KNOWN_FAILURE]` — a confirmed invariant violation; the assertion is the correct behavior and is pending until fixed;
  *   - `[DECISION_REQUIRED]` — the correct behavior needs a maintainer decision (see `BSON_COMPATIBILITY_DECISIONS.md`); the assertion
  *     states a **candidate**, pending, never an approved contract;
  *   - `[REFERENCE]` — established behavior the finding is measured against; an ordinary passing test;
  *   - `[FIXED]` — formerly `[KNOWN_FAILURE]`; the defect is fixed and the same assertion is now an ordinary passing test.
  *
  * Pending markers are pinned to the observed failure (see `KnownDefects`), so an unrelated failure fails the test and a fix makes the
  * marker fail until it is removed. F-01, F-02 (default registry) and F-11 are covered cell by cell in `BsonPositionMatrixSpec`; the tests
  * here add what the matrix cannot express.
  */
class FindingRegressionSpec extends AnyFlatSpec with Matchers with KnownDefects:

  private val base: CodecRegistry = RegressionRegistries.driverDefaults

  private def kit[T](registry: CodecRegistry, cls: Class[T]): CodecTestKit[T] = CodecTestKit(registry.get(cls))

  private def doc(json: String): BsonDocument = BsonDocument.parse(json)

  private val uuid = UUID.fromString("123e4567-e89b-12d3-a456-426614174000")

  /** The 16 bytes of `uuid` in STANDARD (RFC 4122, big-endian) order: Binary subtype 4. Written out rather than derived from the codec. */
  private val uuidStandardBytes: Array[Byte] =
    "123e4567e89b12d3a456426614174000".grouped(2).map(Integer.parseInt(_, 16).toByte).toArray

  // ----------------------------------------------------------------------------------------------------------------------------------
  // F-01 — Float inside Option / collections / map values. Cell-by-cell coverage is in BsonPositionMatrixSpec; this is the reference.
  // ----------------------------------------------------------------------------------------------------------------------------------

  "F-01 [REFERENCE]" should "store a direct Float field as a BSON double (the representation the container positions should share)" in {
    val registry = RegistryBuilder.from(base).register[PositionMatrixModels.FloatCells.Direct].build
    val k = kit(registry, classOf[PositionMatrixModels.FloatCells.Direct])

    k.encode(PositionMatrixModels.FloatCells.Direct(1.5f)) shouldBe doc("""{"v": 1.5}""")
    k.encode(PositionMatrixModels.FloatCells.Direct(1.5f)).get("v").getBsonType shouldBe BsonType.DOUBLE
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // F-02 — UUID representation by position. Default-registry cells are in BsonPositionMatrixSpec; here, an explicit STANDARD registry.
  // ----------------------------------------------------------------------------------------------------------------------------------

  private lazy val uuidStandardRegistry =
    RegistryBuilder.from(RegressionRegistries.uuidStandard).registerAll[(UuidDirect, UuidOption)].build

  "F-02 [REFERENCE]" should "store a direct UUID field as a BSON string even when the registry is configured for STANDARD" in {
    kit(uuidStandardRegistry, classOf[UuidDirect]).encode(UuidDirect(uuid)) shouldBe
      BsonDocument("v", BsonString("123e4567-e89b-12d3-a456-426614174000"))
  }

  it should "decode Option[UUID] from Binary subtype 4 when the registry is configured for STANDARD" in {
    kit(uuidStandardRegistry, classOf[UuidOption]).decode(
      BsonDocument("v", BsonBinary(BsonBinarySubType.UUID_STANDARD, uuidStandardBytes))
    ) shouldBe UuidOption(Some(uuid))
  }

  "F-02 [DECISION_REQUIRED]" should "use one BSON type for UUID in every position under one registry (candidate: consistency)" in {
    knownDefect("F-02", failsWith[TestFailedException]("BINARY", "STRING")) {
      val direct = kit(uuidStandardRegistry, classOf[UuidDirect]).encode(UuidDirect(uuid)).get("v").getBsonType
      val optional = kit(uuidStandardRegistry, classOf[UuidOption]).encode(UuidOption(Some(uuid))).get("v").getBsonType
      optional shouldBe direct
    }
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // F-03 — Option as a collection element or map value (ADR-003 accepted: null <-> None). Reader milestone done; the writer is deferred,
  // so the round trips below stay pending on the encode failure.
  // ----------------------------------------------------------------------------------------------------------------------------------

  private lazy val optionContainersRegistry = RegistryBuilder.from(base).registerAll[(OptionElements, OptionValues)].build
  private val noOptionCodec = failsWith[IllegalArgumentException]("No codec found for sealed trait: scala.Option")

  "F-03 [KNOWN_FAILURE]" should "round-trip a List[Option[Int]] holding only Some values" in {
    knownDefect("F-03", noOptionCodec) {
      val k = kit(optionContainersRegistry, classOf[OptionElements])
      val value = OptionElements(List(Some(1), Some(2)))
      k.decode(k.encode(value)) shouldBe value
    }
  }

  it should "round-trip a List[Option[Int]] holding a None" in {
    knownDefect("F-03", noOptionCodec) {
      val k = kit(optionContainersRegistry, classOf[OptionElements])
      val value = OptionElements(List(Some(1), None))
      k.decode(k.encode(value)) shouldBe value
    }
  }

  it should "round-trip a Map[String, Option[Int]] holding only Some values" in {
    knownDefect("F-03", noOptionCodec) {
      val k = kit(optionContainersRegistry, classOf[OptionValues])
      val value = OptionValues(Map("a" -> Some(1)))
      k.decode(k.encode(value)) shouldBe value
    }
  }

  it should "round-trip a Map[String, Option[Int]] holding a None" in {
    knownDefect("F-03", noOptionCodec) {
      val k = kit(optionContainersRegistry, classOf[OptionValues])
      val value = OptionValues(Map("a" -> Some(1), "b" -> None))
      k.decode(k.encode(value)) shouldBe value
    }
  }

  // Reader milestone (ADR-003 accepted, TASK-017): decoding is fixed. Up to 1.0.x these decoded ill-typed, as List(1, null) and
  // Map("a" -> 1, "b" -> null). The four round trips above stay pending until the writer milestone; more in OptionElementDecodingSpec.
  "F-03 [FIXED]" should "decode [1, null] as List(Some(1), None)" in {
    val decoded = kit(optionContainersRegistry, classOf[OptionElements]).decode(doc("""{"v": [1, null]}"""))
    decoded shouldBe OptionElements(List(Some(1), None))
    decoded.v.forall(_.isInstanceOf[Option[?]]) shouldBe true
  }

  it should "decode {a: 1, b: null} as Map(a -> Some(1), b -> None), keeping the null-valued key" in {
    val decoded = kit(optionContainersRegistry, classOf[OptionValues]).decode(doc("""{"v": {"a": 1, "b": null}}"""))
    decoded shouldBe OptionValues(Map("a" -> Some(1), "b" -> None))
    decoded.v.values.forall(_.isInstanceOf[Option[?]]) shouldBe true
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // F-04 — map entries must be decoded with the map's value type, never with a sibling field's type.
  // ----------------------------------------------------------------------------------------------------------------------------------

  private lazy val keyClashRegistry = RegistryBuilder.from(base).registerAll[(MapKeyClash, MapKeyClashCompatible)].build

  "F-04 [REFERENCE]" should "encode a map whose key equals a sibling field name as an ordinary embedded document" in {
    kit(keyClashRegistry, classOf[MapKeyClash]).encode(MapKeyClash("x", Map("count" -> 5))) shouldBe
      BsonDocument("count", BsonString("x")).append("m", BsonDocument("count", BsonInt32(5)))
  }

  // Fixed by TASK-003 (MSC-P0-02). Formerly [KNOWN_FAILURE] F-04, pending on the signatures recorded in BSON_TEST_COVERAGE_MATRIX.md.
  // Broader F-04 coverage (other types, nesting, products in maps, custom codecs, malformed input): MapValueDecodingSpec.

  "F-04 [FIXED]" should "decode a hand-written document whose map key equals a sibling field of another type" in {
    kit(keyClashRegistry, classOf[MapKeyClash]).decode(
      BsonDocument("count", BsonString("x")).append("m", BsonDocument("count", BsonInt32(5)).append("other", BsonInt32(6)))
    ) shouldBe MapKeyClash("x", Map("count" -> 5, "other" -> 6))
  }

  it should "read back a document it wrote itself (round trip)" in {
    val k = kit(keyClashRegistry, classOf[MapKeyClash])
    val value = MapKeyClash("x", Map("count" -> 5))
    k.decode(k.encode(value)) shouldBe value
  }

  it should "give a map value the map's runtime type even when the sibling's type can also read it" in {
    // Before the fix nothing threw here: the Int32 was read by the sibling's Long path and stored as a java.lang.Long inside a
    // Map[String, Int]. Scala's cooperative equality hides that from `==`, so the check is on the runtime class.
    val decoded = kit(keyClashRegistry, classOf[MapKeyClashCompatible]).decode(
      BsonDocument("count", BsonInt32(7)).append("m", BsonDocument("count", BsonInt32(5)))
    )
    (decoded.m("count"): Any).getClass shouldBe classOf[java.lang.Integer]
    decoded.count shouldBe 7L
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // F-05 — Byte / Short / Char narrowing. In-range values are reference behavior. Since ADR-002 (option A, approved for 1.1.0) an
  // out-of-range Int32 is rejected with the driver's own exception and message form; up to 1.0.2 it was silently wrapped, and each
  // test name keeps the exact value that version returned. Positions and boundaries: NumericNarrowingSpec.
  // ----------------------------------------------------------------------------------------------------------------------------------

  private lazy val narrowRegistry = RegistryBuilder.from(base).registerAll[(ByteField, ShortField, CharField, ByteList)].build

  private def decodeInt32[T](cls: Class[T], field: String, n: Int): Try[T] =
    Try(kit(narrowRegistry, cls).decode(BsonDocument(field, BsonInt32(n))))

  "F-05 [REFERENCE]" should "decode the Byte boundaries exactly" in {
    decodeInt32(classOf[ByteField], "b", 127).get shouldBe ByteField(Byte.MaxValue)
    decodeInt32(classOf[ByteField], "b", -128).get shouldBe ByteField(Byte.MinValue)
  }

  it should "decode the Short boundaries exactly" in {
    decodeInt32(classOf[ShortField], "s", 32767).get shouldBe ShortField(Short.MaxValue)
    decodeInt32(classOf[ShortField], "s", -32768).get shouldBe ShortField(Short.MinValue)
  }

  it should "decode the Char boundaries exactly" in {
    decodeInt32(classOf[CharField], "c", 0).get shouldBe CharField(Char.MinValue)
    decodeInt32(classOf[CharField], "c", 65535).get shouldBe CharField(Char.MaxValue)
  }

  it should "round-trip the Byte, Short and Char boundaries" in {
    for value <- List(ByteField(Byte.MinValue), ByteField(Byte.MaxValue)) do
      val k = kit(narrowRegistry, classOf[ByteField]); k.decode(k.encode(value)) shouldBe value
    for value <- List(ShortField(Short.MinValue), ShortField(Short.MaxValue)) do
      val k = kit(narrowRegistry, classOf[ShortField]); k.decode(k.encode(value)) shouldBe value
    for value <- List(CharField(Char.MinValue), CharField(Char.MaxValue)) do
      val k = kit(narrowRegistry, classOf[CharField]); k.decode(k.encode(value)) shouldBe value
  }

  /** Truncations observed up to 1.0.2, written out literally: (stored Int32, value the decoder returned). */
  private val byteTruncations = List(128 -> -128, -129 -> 127, 300 -> 44, -300 -> -44, Int.MaxValue -> -1, Int.MinValue -> 0)
  private val shortTruncations = List(32768 -> -32768, -32769 -> 32767, 70000 -> 4464, -70000 -> -4464)
  private val charTruncations = List(65536 -> 0, -1 -> 65535, 70000 -> 4464)

  for (stored, observed) <- byteTruncations do
    "F-05 [FIXED]" should s"reject Int32 $stored for a Byte field (1.0.2 silently decoded it to $observed)" in {
      val e = the[BsonInvalidOperationException] thrownBy decodeInt32(classOf[ByteField], "b", stored).get
      e.getMessage shouldBe s"$stored can not be converted into a Byte."
    }

  for (stored, observed) <- shortTruncations do
    "F-05 [FIXED]" should s"reject Int32 $stored for a Short field (1.0.2 silently decoded it to $observed)" in {
      val e = the[BsonInvalidOperationException] thrownBy decodeInt32(classOf[ShortField], "s", stored).get
      e.getMessage shouldBe s"$stored can not be converted into a Short."
    }

  for (stored, observed) <- charTruncations do
    "F-05 [FIXED]" should s"reject Int32 $stored for a Char field (1.0.2 silently decoded it to code point $observed)" in {
      val e = the[BsonInvalidOperationException] thrownBy decodeInt32(classOf[CharField], "c", stored).get
      e.getMessage shouldBe s"$stored can not be converted into a Char."
    }

  "F-05 [FIXED]" should "reject Int32 300 inside a List[Byte] (1.0.2 silently decoded it to 44)" in {
    val e = the[BsonInvalidOperationException] thrownBy kit(narrowRegistry, classOf[ByteList]).decode(doc("""{"v": [300]}"""))
    e.getMessage shouldBe "300 can not be converted into a Byte."
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // F-06 — model identity must not be resolved by simple name.
  // ----------------------------------------------------------------------------------------------------------------------------------

  private lazy val sameNameRegistry = RegistryBuilder.from(base).registerAll[(f06.Item, f06.other.Item)].build

  "F-06 [REFERENCE]" should "encode a model holding a nested type with the same simple name" in {
    kit(sameNameRegistry, classOf[f06.Item]).encode(f06.Item("n", f06.other.Item(1))) shouldBe
      BsonDocument("name", BsonString("n")).append("inner", BsonDocument("a", BsonInt32(1)))
  }

  "F-06 [KNOWN_FAILURE]" should "decode a hand-written document for a model holding a nested type with the same simple name" in {
    knownDefect("F-06", failsWith[RuntimeException]("Missing field: name")) {
      kit(sameNameRegistry, classOf[f06.Item]).decode(
        BsonDocument("name", BsonString("n")).append("inner", BsonDocument("a", BsonInt32(1)))
      ) shouldBe f06.Item("n", f06.other.Item(1))
    }
  }

  it should "round-trip that model" in {
    knownDefect("F-06", failsWith[RuntimeException]("Missing field: name")) {
      val k = kit(sameNameRegistry, classOf[f06.Item])
      val value = f06.Item("n", f06.other.Item(1))
      k.decode(k.encode(value)) shouldBe value
    }
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // F-07 — @BsonEnum(nameField). The library's own string-enum provider is registered; no hand-written provider masks the annotation.
  // ----------------------------------------------------------------------------------------------------------------------------------

  private lazy val enumRegistry =
    RegistryBuilder.from(base).withProvider(EnumValueCodecProvider.forStringEnum[Level]).register[AnnotatedLevel].build

  "F-07 [REFERENCE]" should "round-trip an annotated enum field through the library's string-enum provider" in {
    val k = kit(enumRegistry, classOf[AnnotatedLevel])
    k.decode(k.encode(AnnotatedLevel(Level.Hi))) shouldBe AnnotatedLevel(Level.Hi)
  }

  "F-07 [DECISION_REQUIRED]" should "store the nameField value named by @BsonEnum (candidate: the annotation is honoured)" in {
    knownDefect("F-07", failsWith[TestFailedException]("BsonString{value='Hi'}")) {
      kit(enumRegistry, classOf[AnnotatedLevel]).encode(AnnotatedLevel(Level.Hi)) shouldBe BsonDocument("level", BsonString("H"))
    }
  }

  it should "decode the nameField value named by @BsonEnum (candidate: the annotation is honoured)" in {
    knownDefect("F-07", failsWith[RuntimeException]("No enum value found for: H")) {
      kit(enumRegistry, classOf[AnnotatedLevel]).decode(BsonDocument("level", BsonString("H"))) shouldBe AnnotatedLevel(Level.Hi)
    }
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // F-08 — MongoFieldMapper must agree with the codec's persisted names, and must not mix up same-named types.
  // ----------------------------------------------------------------------------------------------------------------------------------

  "F-08 [REFERENCE]" should "have the codec and MongoPath store a @BsonId field as _id" in {
    val registry = RegistryBuilder.from(base).register[WithBsonId].build
    kit(registry, classOf[WithBsonId]).encode(WithBsonId("1", "x")) shouldBe
      BsonDocument("_id", BsonString("1")).append("n", BsonString("x"))
    MongoPath.of[WithBsonId](_.id) shouldBe "_id"
  }

  "F-08 [KNOWN_FAILURE]" should "map a @BsonId field to _id in MongoFieldMapper, as the codec does" in {
    knownDefect("F-08", failsWith[TestFailedException]("did not contain element \"_id\"")) {
      val registry = RegistryBuilder.from(base).register[WithBsonId].build
      val codecKeys = kit(registry, classOf[WithBsonId]).encode(WithBsonId("1", "x")).keySet()
      val mapped = MongoFieldMapper.asMap[WithBsonId]
      mapped.keySet should contain("_id")
      mapped.keySet shouldBe codecKeys.toArray.map(_.toString).toSet
    }
  }

  it should "map a renamed type correctly when a same-named type in another package was mapped first" in {
    import f08PlainFirst.*
    knownDefect("F-08", failsWith[TestFailedException]("did not contain element \"renamed\"")) {
      MongoFieldMapper.asMap[plain.F08PairPlainFirst].keySet shouldBe Set("x")
      MongoFieldMapper.asMap[renamed.F08PairPlainFirst].keySet should contain("renamed")
    }
  }

  it should "map a plain type correctly when a same-named renamed type in another package was mapped first" in {
    import f08RenamedFirst.*
    knownDefect("F-08", failsWith[TestFailedException]("did not contain element \"x\"")) {
      MongoFieldMapper.asMap[renamed.F08PairRenamedFirst].keySet shouldBe Set("renamed")
      MongoFieldMapper.asMap[plain.F08PairRenamedFirst].keySet should contain("x")
    }
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // F-09 — named-argument @BsonProperty(key = "n").
  //
  // Isolation: the macro throws a MatchError during expansion. Scala 3 reports an exception thrown inside a macro as an ordinary
  // compile error at the call site, so `typeCheckErrors` captures it and the test module still compiles (verified on 3.3.9 before
  // relying on it). The model declaration itself compiles; only deriving from it fails. If a future compiler turned this into a crash of
  // the compiler itself, this file would stop compiling — the failure would then be loud, not hidden. After the fix, replace these with
  // runtime assertions that the codec, MongoPath and MongoFieldMapper all use "n".
  // ----------------------------------------------------------------------------------------------------------------------------------

  "F-09 [REFERENCE]" should "derive, encode and path a positional @BsonProperty(\"n\")" in {
    typeCheckErrors("""
      io.github.mbannour.mongo.codecs.RegistryBuilder
        .from(io.github.mbannour.mongo.codecs.regression.RegressionRegistries.driverDefaults)
        .register[io.github.mbannour.mongo.codecs.regression.FindingRegressionModels.PositionalArgument]
        .build
    """) shouldBe empty
    val registry = RegistryBuilder.from(base).register[PositionalArgument].build
    kit(registry, classOf[PositionalArgument]).encode(PositionalArgument("a")) shouldBe BsonDocument("n", BsonString("a"))
    MongoPath.of[PositionalArgument](_.name) shouldBe "n"
  }

  "F-09 [KNOWN_FAILURE]" should "derive a codec for a named-argument @BsonProperty(key = \"n\")" in {
    knownDefect("F-09", failsWith[TestFailedException]("Exception occurred while executing macro expansion", "MatchError")) {
      val errors = typeCheckErrors("""
        io.github.mbannour.mongo.codecs.RegistryBuilder
          .from(io.github.mbannour.mongo.codecs.regression.RegressionRegistries.driverDefaults)
          .register[io.github.mbannour.mongo.codecs.regression.FindingRegressionModels.NamedArgument]
          .build
      """)
      assert(errors.isEmpty, errors.map(_.message).mkString("\n"))
    }
  }

  it should "build a MongoPath for a named-argument @BsonProperty(key = \"n\")" in {
    knownDefect("F-09", failsWith[TestFailedException]("Unexpected BsonProperty annotation on name")) {
      val errors = typeCheckErrors("""
        io.github.mbannour.fields.MongoPath.of[io.github.mbannour.mongo.codecs.regression.FindingRegressionModels.NamedArgument](_.name)
      """)
      assert(errors.isEmpty, errors.map(_.message).mkString("\n"))
    }
  }

  it should "build a MongoFieldMapper map for a named-argument @BsonProperty(key = \"n\")" in {
    knownDefect("F-09", failsWith[TestFailedException]("Unexpected BsonProperty annotation")) {
      val errors = typeCheckErrors("""
        io.github.mbannour.fields.MongoFieldMapper.asMap[io.github.mbannour.mongo.codecs.regression.FindingRegressionModels.NamedArgument]
      """)
      assert(errors.isEmpty, errors.map(_.message).mkString("\n"))
    }
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // F-10 — BsonCodec.derived. Whether it should resolve registry types or be superseded is undecided; the candidate below is "it encodes".
  // ----------------------------------------------------------------------------------------------------------------------------------

  private given CodecConfig = CodecConfig()

  "F-10 [DECISION_REQUIRED]" should "encode an ObjectId field through BsonCodec.derived (candidate)" in {
    knownDefect("F-10", failsWith[IllegalArgumentException]("No codec found for type: org.bson.types.ObjectId")) {
      val oid = new ObjectId("507f1f77bcf86cd799439011")
      val codec: Codec[DerivedWithObjectId] = BsonCodec.derived[DerivedWithObjectId].toCodec
      CodecTestKit(codec).encode(DerivedWithObjectId(oid, "a")) shouldBe
        BsonDocument("_id", BsonObjectId(oid)).append("name", BsonString("a"))
    }
  }

  "F-10 [REFERENCE]" should "write a direct UUID field as a string through BsonCodec.derived (documented scope)" in {
    val codec: Codec[DerivedUuid] = BsonCodec.derived[DerivedUuid].toCodec
    CodecTestKit(codec).encode(DerivedUuid(uuid)) shouldBe BsonDocument("u", BsonString(uuid.toString))
  }

  it should "fail on a UUID inside an Option through BsonCodec.derived, which has no registry (documented scope)" in {
    val codec: Codec[DerivedOptionUuid] = BsonCodec.derived[DerivedOptionUuid].toCodec
    val e = the[IllegalArgumentException] thrownBy CodecTestKit(codec).encode(DerivedOptionUuid(Some(uuid)))
    e.getMessage shouldBe "No codec found for type: java.util.UUID"
  }

  "F-10 [DECISION_REQUIRED]" should "encode a nested case class through BsonCodec.derived (candidate)" in {
    knownDefect("F-10", failsWith[IllegalArgumentException]("No codec found for type: ", "DerivedInner")) {
      val codec: Codec[DerivedOuter] = BsonCodec.derived[DerivedOuter].toCodec
      CodecTestKit(codec).encode(DerivedOuter(DerivedInner(1))) shouldBe BsonDocument("inner", BsonDocument("x", BsonInt32(1)))
    }
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // F-11 — IndexedSeq decode: covered cell by cell in BsonPositionMatrixSpec (Int and String, decode and round trip).
  // F-12 — an absent Option field with a non-None constructor default.
  // ----------------------------------------------------------------------------------------------------------------------------------

  private lazy val defaultsRegistry = RegistryBuilder.from(base).registerAll[(OptionWithDefault, PlainWithDefault)].build

  "F-12 [REFERENCE]" should "apply the constructor default of an absent non-Option field" in {
    kit(defaultsRegistry, classOf[PlainWithDefault]).decode(doc("{}")) shouldBe PlainWithDefault(5)
  }

  it should "decode an explicit null in an Option field with a Some default as None" in {
    kit(defaultsRegistry, classOf[OptionWithDefault]).decode(BsonDocument("o", BsonNull.VALUE)) shouldBe OptionWithDefault(None)
  }

  it should "round-trip None as None under ignoreNone, never as the Some(5) default" in {
    val ignoring = RegistryBuilder.from(base).ignoreNone.register[OptionWithDefault].build
    val k = kit(ignoring, classOf[OptionWithDefault])
    k.encode(OptionWithDefault(None)) shouldBe doc("{}")
    k.decode(k.encode(OptionWithDefault(None))) shouldBe OptionWithDefault(None)
  }

  "F-12 [DECISION_REQUIRED]" should "apply the Some(5) default of an absent Option field (candidate; observed: None)" in {
    knownDefect("F-12", failsWith[TestFailedException]("OptionWithDefault(None)")) {
      kit(defaultsRegistry, classOf[OptionWithDefault]).decode(doc("{}")) shouldBe OptionWithDefault(Some(5))
    }
  }

  // ----------------------------------------------------------------------------------------------------------------------------------
  // F-13 — encoding a null String field fails without saying where. The exception type and wording are not prescribed.
  // ----------------------------------------------------------------------------------------------------------------------------------

  "F-13 [KNOWN_FAILURE]" should "name the model when a null String field cannot be encoded" in {
    knownDefect("F-13", failsWith[TestFailedException]("value can not be null")) {
      val registry = RegistryBuilder.from(base).register[NullableString].build
      val failure = intercept[Exception](kit(registry, classOf[NullableString]).encode(NullableString(null)))
      failure.getMessage should include("NullableString")
    }
  }
  // ----------------------------------------------------------------------------------------------------------------------------------
  // Behavior probes of BUILD_BASELINE that found no defect; kept as references so every probe row has an executed test.
  // ----------------------------------------------------------------------------------------------------------------------------------

  "Probe bytes-decode [REFERENCE]" should "decode BSON binary into an Array[Byte] field" in {
    val registry = RegistryBuilder.from(base).register[Bytes].build
    val decoded = kit(registry, classOf[Bytes]).decode(BsonDocument("b", BsonBinary(Array[Byte](1, 2))))
    decoded.b.toList shouldBe List[Byte](1, 2)
  }

  "Probe opaque-encode [REFERENCE]" should "encode and round-trip an opaque type over String as its underlying string" in {
    val registry = RegistryBuilder.from(base).register[WithOpaque].build
    val k = kit(registry, classOf[WithOpaque])
    val value = WithOpaque(Opaque.Email("a@b"))
    k.encode(value) shouldBe BsonDocument("e", BsonString("a@b"))
    k.decode(k.encode(value)) shouldBe value
  }
end FindingRegressionSpec
