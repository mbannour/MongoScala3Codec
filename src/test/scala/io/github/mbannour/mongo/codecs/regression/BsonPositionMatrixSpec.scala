package io.github.mbannour.mongo.codecs.regression

import java.time.Instant
import java.util.UUID

import scala.jdk.CollectionConverters.*

import org.bson.codecs.Codec
import org.bson.codecs.configuration.CodecRegistry
import org.bson.types.{Decimal128, ObjectId}
import org.bson.{
  BsonArray,
  BsonBoolean,
  BsonDateTime,
  BsonDecimal128,
  BsonDocument,
  BsonDouble,
  BsonInt32,
  BsonInt64,
  BsonObjectId,
  BsonString,
  BsonValue
}
import org.scalatest.funsuite.AnyFunSuite
import org.scalatest.matchers.should.Matchers

import io.github.mbannour.mongo.codecs.RegistryBuilder$package.RegistryBuilder.*
import io.github.mbannour.mongo.codecs.regression.PositionMatrixModels.*
import io.github.mbannour.mongo.codecs.{CodecTestKit, RegistryBuilder}

/** MSC-P0-01 — the BSON position matrix: every supported scalar in every container position, three independent properties per cell.
  *
  *   - **encode**: the encoded document equals a `BsonDocument` built here by hand from `org.bson` value types (`BsonInt32`, `BsonDouble`,
  *     …). BSON equality is type-sensitive, so Int32 vs Int64 or String vs Binary is a failure. The production encoder never produces an
  *     expected value.
  *   - **decode**: a hand-built fixture decodes to the expected Scala value.
  *   - **round trip**: kept separate because an encoder and a decoder can agree on a wrong representation.
  *
  * Writer and reader dispatch on different tables (TECHNICAL_AUDIT A-02), which is why one property can hold where another fails.
  *
  * Each `MatrixCell` is self-describing — scalar, position, model class, value, expected BSON, base registry, decode expectation — so a
  * future verifier can consume the same fixtures. Known defects are listed in `knownIssues` with the finding they belong to and the exact
  * failure that reproduces them (see `KnownDefects`). Base registry: `RegressionRegistries.driverDefaults` (UUID representation
  * unspecified, as in the driver's default registry).
  */
class BsonPositionMatrixSpec extends AnyFunSuite with Matchers with KnownDefects:

  import BsonPositionMatrixSpec.*

  private val base: CodecRegistry = RegressionRegistries.driverDefaults

  // ---------------------------------------------------------------------------------------------------------------------------------
  // Scalar fixtures: two values per type, each with its independently written BSON value.
  // ---------------------------------------------------------------------------------------------------------------------------------

  private val uuidA = UUID.fromString("00000000-0000-0000-0000-000000000001")
  private val uuidB = UUID.fromString("123e4567-e89b-12d3-a456-426614174000")
  private val oidA = new ObjectId("507f1f77bcf86cd799439011")
  private val oidB = new ObjectId("000000000000000000000001")

  private val StringS = Scalar("String", "a", BsonString("a"), "b", BsonString("b"))
  private val IntS = Scalar("Int", 42, BsonInt32(42), Int.MaxValue, BsonInt32(Int.MaxValue))
  private val LongS = Scalar("Long", 42L, BsonInt64(42L), Long.MaxValue, BsonInt64(Long.MaxValue))
  private val DoubleS = Scalar("Double", 1.5d, BsonDouble(1.5d), -0.25d, BsonDouble(-0.25d))
  private val FloatS = Scalar("Float", 1.5f, BsonDouble(1.5d), -0.25f, BsonDouble(-0.25d))
  private val BooleanS = Scalar("Boolean", true, BsonBoolean.TRUE, false, BsonBoolean.FALSE)
  private val ByteS = Scalar("Byte", 7.toByte, BsonInt32(7), Byte.MinValue, BsonInt32(-128))
  private val ShortS = Scalar("Short", 300.toShort, BsonInt32(300), Short.MaxValue, BsonInt32(32767))
  private val CharS = Scalar("Char", 'x', BsonInt32(120), 'é', BsonInt32(233))
  private val UuidS = Scalar("UUID", uuidA, BsonString(uuidA.toString), uuidB, BsonString(uuidB.toString))
  private val ObjectIdS = Scalar("ObjectId", oidA, BsonObjectId(oidA), oidB, BsonObjectId(oidB))
  private val DecimalS = Scalar(
    "java.math.BigDecimal",
    new java.math.BigDecimal("12.34"),
    BsonDecimal128(Decimal128.parse("12.34")),
    new java.math.BigDecimal("-0.001"),
    BsonDecimal128(Decimal128.parse("-0.001"))
  )
  private val InstantS = Scalar(
    "Instant",
    Instant.ofEpochMilli(1000L),
    BsonDateTime(1000L),
    Instant.ofEpochMilli(-5000L),
    BsonDateTime(-5000L)
  )

  // ---------------------------------------------------------------------------------------------------------------------------------
  // Registries: one per scalar group, so a defect in one group cannot stop another group's codecs from building.
  // ---------------------------------------------------------------------------------------------------------------------------------

  private val stringReg = RegistryBuilder
    .from(base)
    .registerAll[(StringCells.Direct, StringCells.Opt, StringCells.Lst, StringCells.Vec, StringCells.St, StringCells.Mp)]
    .build
  private val intReg =
    RegistryBuilder.from(base).registerAll[(IntCells.Direct, IntCells.Opt, IntCells.Lst, IntCells.Vec, IntCells.St, IntCells.Mp)].build
  private val longReg =
    RegistryBuilder
      .from(base)
      .registerAll[(LongCells.Direct, LongCells.Opt, LongCells.Lst, LongCells.Vec, LongCells.St, LongCells.Mp)]
      .build
  private val doubleReg = RegistryBuilder
    .from(base)
    .registerAll[(DoubleCells.Direct, DoubleCells.Opt, DoubleCells.Lst, DoubleCells.Vec, DoubleCells.St, DoubleCells.Mp)]
    .build
  private val floatReg = RegistryBuilder
    .from(base)
    .registerAll[(FloatCells.Direct, FloatCells.Opt, FloatCells.Lst, FloatCells.Vec, FloatCells.St, FloatCells.Mp)]
    .build
  private val booleanReg = RegistryBuilder
    .from(base)
    .registerAll[(BooleanCells.Direct, BooleanCells.Opt, BooleanCells.Lst, BooleanCells.Vec, BooleanCells.St, BooleanCells.Mp)]
    .build
  private val byteReg =
    RegistryBuilder
      .from(base)
      .registerAll[(ByteCells.Direct, ByteCells.Opt, ByteCells.Lst, ByteCells.Vec, ByteCells.St, ByteCells.Mp)]
      .build
  private val shortReg = RegistryBuilder
    .from(base)
    .registerAll[(ShortCells.Direct, ShortCells.Opt, ShortCells.Lst, ShortCells.Vec, ShortCells.St, ShortCells.Mp)]
    .build
  private val charReg =
    RegistryBuilder
      .from(base)
      .registerAll[(CharCells.Direct, CharCells.Opt, CharCells.Lst, CharCells.Vec, CharCells.St, CharCells.Mp)]
      .build
  private val uuidReg =
    RegistryBuilder
      .from(base)
      .registerAll[(UuidCells.Direct, UuidCells.Opt, UuidCells.Lst, UuidCells.Vec, UuidCells.St, UuidCells.Mp)]
      .build
  private val objectIdReg = RegistryBuilder
    .from(base)
    .registerAll[(ObjectIdCells.Direct, ObjectIdCells.Opt, ObjectIdCells.Lst, ObjectIdCells.Vec, ObjectIdCells.St, ObjectIdCells.Mp)]
    .build
  private val decimalReg = RegistryBuilder
    .from(base)
    .registerAll[(DecimalCells.Direct, DecimalCells.Opt, DecimalCells.Lst, DecimalCells.Vec, DecimalCells.St, DecimalCells.Mp)]
    .build
  private val instantReg = RegistryBuilder
    .from(base)
    .registerAll[(InstantCells.Direct, InstantCells.Opt, InstantCells.Lst, InstantCells.Vec, InstantCells.St, InstantCells.Mp)]
    .build
  private val seqReg = RegistryBuilder
    .from(base)
    .registerAll[(SeqCells.IntSeq, SeqCells.StringSeq, SeqCells.IntIndexedSeq, SeqCells.StringIndexedSeq)]
    .build
  private val nestedReg = RegistryBuilder
    .from(base)
    .registerAll[
      (
          NestedCells.Leaf,
          NestedCells.OptList,
          NestedCells.OptMap,
          NestedCells.ListList,
          NestedCells.ListMap,
          NestedCells.MapList,
          NestedCells.MapMap,
          NestedCells.OptLeaf,
          NestedCells.ListLeaf,
          NestedCells.MapLeaf
      )
    ]
    .build

  // ---------------------------------------------------------------------------------------------------------------------------------
  // The cells.
  // ---------------------------------------------------------------------------------------------------------------------------------

  private val scalarCells: List[MatrixCell[?]] = List(
    direct(StringS, stringReg, classOf[StringCells.Direct])(StringCells.Direct(_)),
    option(StringS, stringReg, classOf[StringCells.Opt])(StringCells.Opt(_)),
    seqLike(Position.Lst, StringS, stringReg, classOf[StringCells.Lst])(StringCells.Lst(_)),
    seqLike(Position.Vec, StringS, stringReg, classOf[StringCells.Vec])(xs => StringCells.Vec(xs.toVector)),
    set(StringS, stringReg, classOf[StringCells.St])(StringCells.St(_)),
    map(StringS, stringReg, classOf[StringCells.Mp])(StringCells.Mp(_)),
    direct(IntS, intReg, classOf[IntCells.Direct])(IntCells.Direct(_)),
    option(IntS, intReg, classOf[IntCells.Opt])(IntCells.Opt(_)),
    seqLike(Position.Lst, IntS, intReg, classOf[IntCells.Lst])(IntCells.Lst(_)),
    seqLike(Position.Vec, IntS, intReg, classOf[IntCells.Vec])(xs => IntCells.Vec(xs.toVector)),
    set(IntS, intReg, classOf[IntCells.St])(IntCells.St(_)),
    map(IntS, intReg, classOf[IntCells.Mp])(IntCells.Mp(_)),
    direct(LongS, longReg, classOf[LongCells.Direct])(LongCells.Direct(_)),
    option(LongS, longReg, classOf[LongCells.Opt])(LongCells.Opt(_)),
    seqLike(Position.Lst, LongS, longReg, classOf[LongCells.Lst])(LongCells.Lst(_)),
    seqLike(Position.Vec, LongS, longReg, classOf[LongCells.Vec])(xs => LongCells.Vec(xs.toVector)),
    set(LongS, longReg, classOf[LongCells.St])(LongCells.St(_)),
    map(LongS, longReg, classOf[LongCells.Mp])(LongCells.Mp(_)),
    direct(DoubleS, doubleReg, classOf[DoubleCells.Direct])(DoubleCells.Direct(_)),
    option(DoubleS, doubleReg, classOf[DoubleCells.Opt])(DoubleCells.Opt(_)),
    seqLike(Position.Lst, DoubleS, doubleReg, classOf[DoubleCells.Lst])(DoubleCells.Lst(_)),
    seqLike(Position.Vec, DoubleS, doubleReg, classOf[DoubleCells.Vec])(xs => DoubleCells.Vec(xs.toVector)),
    set(DoubleS, doubleReg, classOf[DoubleCells.St])(DoubleCells.St(_)),
    map(DoubleS, doubleReg, classOf[DoubleCells.Mp])(DoubleCells.Mp(_)),
    direct(FloatS, floatReg, classOf[FloatCells.Direct])(FloatCells.Direct(_)),
    option(FloatS, floatReg, classOf[FloatCells.Opt])(FloatCells.Opt(_)),
    seqLike(Position.Lst, FloatS, floatReg, classOf[FloatCells.Lst])(FloatCells.Lst(_)),
    seqLike(Position.Vec, FloatS, floatReg, classOf[FloatCells.Vec])(xs => FloatCells.Vec(xs.toVector)),
    set(FloatS, floatReg, classOf[FloatCells.St])(FloatCells.St(_)),
    map(FloatS, floatReg, classOf[FloatCells.Mp])(FloatCells.Mp(_)),
    direct(BooleanS, booleanReg, classOf[BooleanCells.Direct])(BooleanCells.Direct(_)),
    option(BooleanS, booleanReg, classOf[BooleanCells.Opt])(BooleanCells.Opt(_)),
    seqLike(Position.Lst, BooleanS, booleanReg, classOf[BooleanCells.Lst])(BooleanCells.Lst(_)),
    seqLike(Position.Vec, BooleanS, booleanReg, classOf[BooleanCells.Vec])(xs => BooleanCells.Vec(xs.toVector)),
    set(BooleanS, booleanReg, classOf[BooleanCells.St])(BooleanCells.St(_)),
    map(BooleanS, booleanReg, classOf[BooleanCells.Mp])(BooleanCells.Mp(_)),
    direct(ByteS, byteReg, classOf[ByteCells.Direct])(ByteCells.Direct(_)),
    option(ByteS, byteReg, classOf[ByteCells.Opt])(ByteCells.Opt(_)),
    seqLike(Position.Lst, ByteS, byteReg, classOf[ByteCells.Lst])(ByteCells.Lst(_)),
    seqLike(Position.Vec, ByteS, byteReg, classOf[ByteCells.Vec])(xs => ByteCells.Vec(xs.toVector)),
    set(ByteS, byteReg, classOf[ByteCells.St])(ByteCells.St(_)),
    map(ByteS, byteReg, classOf[ByteCells.Mp])(ByteCells.Mp(_)),
    direct(ShortS, shortReg, classOf[ShortCells.Direct])(ShortCells.Direct(_)),
    option(ShortS, shortReg, classOf[ShortCells.Opt])(ShortCells.Opt(_)),
    seqLike(Position.Lst, ShortS, shortReg, classOf[ShortCells.Lst])(ShortCells.Lst(_)),
    seqLike(Position.Vec, ShortS, shortReg, classOf[ShortCells.Vec])(xs => ShortCells.Vec(xs.toVector)),
    set(ShortS, shortReg, classOf[ShortCells.St])(ShortCells.St(_)),
    map(ShortS, shortReg, classOf[ShortCells.Mp])(ShortCells.Mp(_)),
    direct(CharS, charReg, classOf[CharCells.Direct])(CharCells.Direct(_)),
    option(CharS, charReg, classOf[CharCells.Opt])(CharCells.Opt(_)),
    seqLike(Position.Lst, CharS, charReg, classOf[CharCells.Lst])(CharCells.Lst(_)),
    seqLike(Position.Vec, CharS, charReg, classOf[CharCells.Vec])(xs => CharCells.Vec(xs.toVector)),
    set(CharS, charReg, classOf[CharCells.St])(CharCells.St(_)),
    map(CharS, charReg, classOf[CharCells.Mp])(CharCells.Mp(_)),
    // UUID: only the direct-field representation (a BSON string) is an established contract. For the other positions the representation
    // is undecided (F-02), so their encode cells check only that encoding succeeds; see BSON_COMPATIBILITY_DECISIONS.md.
    direct(UuidS, uuidReg, classOf[UuidCells.Direct])(UuidCells.Direct(_)),
    option(UuidS, uuidReg, classOf[UuidCells.Opt])(UuidCells.Opt(_)).representationUndecided,
    seqLike(Position.Lst, UuidS, uuidReg, classOf[UuidCells.Lst])(UuidCells.Lst(_)).representationUndecided,
    seqLike(Position.Vec, UuidS, uuidReg, classOf[UuidCells.Vec])(xs => UuidCells.Vec(xs.toVector)).representationUndecided,
    set(UuidS, uuidReg, classOf[UuidCells.St])(UuidCells.St(_)).representationUndecided,
    map(UuidS, uuidReg, classOf[UuidCells.Mp])(UuidCells.Mp(_)).representationUndecided,
    direct(ObjectIdS, objectIdReg, classOf[ObjectIdCells.Direct])(ObjectIdCells.Direct(_)),
    option(ObjectIdS, objectIdReg, classOf[ObjectIdCells.Opt])(ObjectIdCells.Opt(_)),
    seqLike(Position.Lst, ObjectIdS, objectIdReg, classOf[ObjectIdCells.Lst])(ObjectIdCells.Lst(_)),
    seqLike(Position.Vec, ObjectIdS, objectIdReg, classOf[ObjectIdCells.Vec])(xs => ObjectIdCells.Vec(xs.toVector)),
    set(ObjectIdS, objectIdReg, classOf[ObjectIdCells.St])(ObjectIdCells.St(_)),
    map(ObjectIdS, objectIdReg, classOf[ObjectIdCells.Mp])(ObjectIdCells.Mp(_)),
    direct(DecimalS, decimalReg, classOf[DecimalCells.Direct])(DecimalCells.Direct(_)),
    option(DecimalS, decimalReg, classOf[DecimalCells.Opt])(DecimalCells.Opt(_)),
    seqLike(Position.Lst, DecimalS, decimalReg, classOf[DecimalCells.Lst])(DecimalCells.Lst(_)),
    seqLike(Position.Vec, DecimalS, decimalReg, classOf[DecimalCells.Vec])(xs => DecimalCells.Vec(xs.toVector)),
    set(DecimalS, decimalReg, classOf[DecimalCells.St])(DecimalCells.St(_)),
    map(DecimalS, decimalReg, classOf[DecimalCells.Mp])(DecimalCells.Mp(_)),
    direct(InstantS, instantReg, classOf[InstantCells.Direct])(InstantCells.Direct(_)),
    option(InstantS, instantReg, classOf[InstantCells.Opt])(InstantCells.Opt(_)),
    seqLike(Position.Lst, InstantS, instantReg, classOf[InstantCells.Lst])(InstantCells.Lst(_)),
    seqLike(Position.Vec, InstantS, instantReg, classOf[InstantCells.Vec])(xs => InstantCells.Vec(xs.toVector)),
    set(InstantS, instantReg, classOf[InstantCells.St])(InstantCells.St(_)),
    map(InstantS, instantReg, classOf[InstantCells.Mp])(InstantCells.Mp(_)),
    seqLike(Position.Sq, IntS, seqReg, classOf[SeqCells.IntSeq])(SeqCells.IntSeq(_)),
    seqLike(Position.Sq, StringS, seqReg, classOf[SeqCells.StringSeq])(SeqCells.StringSeq(_)),
    seqLike(Position.IdxSeq, IntS, seqReg, classOf[SeqCells.IntIndexedSeq])(xs => SeqCells.IntIndexedSeq(xs.toIndexedSeq)),
    seqLike(Position.IdxSeq, StringS, seqReg, classOf[SeqCells.StringIndexedSeq])(xs => SeqCells.StringIndexedSeq(xs.toIndexedSeq))
  )

  private def obj(entries: (String, BsonValue)*): BsonDocument =
    val d = BsonDocument()
    entries.foreach((k, v) => d.append(k, v))
    d

  /** Nested shapes, Int only: they exercise how container paths compose, not scalar handling. */
  private val nestedCells: List[MatrixCell[?]] =
    import NestedCells.*
    List(
      nested("Option[List[Int]]", classOf[OptList], OptList(Some(List(1, 2))), arr(BsonInt32(1), BsonInt32(2))),
      nested("Option[Map[String, Int]]", classOf[OptMap], OptMap(Some(Map("k" -> 1))), obj("k" -> BsonInt32(1))),
      nested(
        "List[List[Int]]",
        classOf[ListList],
        ListList(List(List(1), List(2, 3))),
        arr(arr(BsonInt32(1)), arr(BsonInt32(2), BsonInt32(3)))
      ),
      nested("List[Map[String, Int]]", classOf[ListMap], ListMap(List(Map("k" -> 1))), arr(obj("k" -> BsonInt32(1)))),
      nested("Map[String, List[Int]]", classOf[MapList], MapList(Map("k" -> List(1, 2))), obj("k" -> arr(BsonInt32(1), BsonInt32(2)))),
      nested("Map[String, Map[String, Int]]", classOf[MapMap], MapMap(Map("g" -> Map("k" -> 1))), obj("g" -> obj("k" -> BsonInt32(1)))),
      nested("Option[case class]", classOf[OptLeaf], OptLeaf(Some(Leaf(1))), obj("x" -> BsonInt32(1))),
      nested(
        "List[case class]",
        classOf[ListLeaf],
        ListLeaf(List(Leaf(1), Leaf(2))),
        arr(obj("x" -> BsonInt32(1)), obj("x" -> BsonInt32(2)))
      ),
      nested("Map[String, case class]", classOf[MapLeaf], MapLeaf(Map("k" -> Leaf(1))), obj("k" -> obj("x" -> BsonInt32(1))))
    )
  end nestedCells

  private def nested[M](shape: String, cls: Class[M], value: M, v: BsonValue): MatrixCell[M] =
    val d = BsonDocument("v", v)
    MatrixCell(shape, Position.Nested, cls, nestedReg, value, Some(d), d, value, value)

  // ---------------------------------------------------------------------------------------------------------------------------------
  // Known defects: (scalar, position, property) -> finding. Every entry was reproduced; the predicate pins the observed failure.
  // ---------------------------------------------------------------------------------------------------------------------------------

  private val containers = List(Position.Opt, Position.Lst, Position.Vec, Position.St, Position.Mp)

  private val knownIssues: Map[(String, Position, Property), Known] =
    // F-01 (Float in Option / List / Vector / Set / Map: encode and round trip) was fixed in TASK-004 (MSC-P0-03);
    // its ten cells are ordinary tests now. They were pending on IllegalArgumentException "No codec found for type: float".
    // F-02: UUIDs outside a direct field go to the registry's UuidCodec, whose representation is unspecified by default. Which
    // representation those positions should use is undecided, so these are DECISION_REQUIRED rather than plain failures.
    val f02 = Known("F-02", "DECISION_REQUIRED", failsWith[IllegalArgumentException]("No codec found for type: java.util.UUID"))
    // F-11: readArray builds a List for anything that is not a Set or a Vector; the constructor cast to IndexedSeq then fails.
    val f11 = Known("F-11", "KNOWN_FAILURE", failsWith[RuntimeException]("Error casting field v", "IndexedSeq"))

    val uuid = containers.flatMap(p => List(("UUID", p, Property.Encode) -> f02, ("UUID", p, Property.RoundTrip) -> f02))
    val indexedSeq = List("Int", "String").flatMap(s =>
      List((s, Position.IdxSeq, Property.Decode) -> f11, (s, Position.IdxSeq, Property.RoundTrip) -> f11)
    )
    (uuid ++ indexedSeq).toMap
  end knownIssues

  // ---------------------------------------------------------------------------------------------------------------------------------
  // Test registration.
  // ---------------------------------------------------------------------------------------------------------------------------------

  for cell <- scalarCells ++ nestedCells do
    def run(property: Property)(check: => Any): Unit =
      knownIssues.get((cell.scalar, cell.position, property)) match
        case Some(k) => test(s"${cell.label} | ${property.label} | ${k.status} ${k.finding}")(knownDefect(k.finding, k.reproduces)(check))
        case None    => test(s"${cell.label} | ${property.label}")(check)

    def kit: CodecTestKit[Any] = CodecTestKit(cell.registry.get(cell.modelClass).asInstanceOf[Codec[Any]])

    cell.encodeExpected match
      case Some(expected) => run(Property.Encode)(kit.encode(cell.encodeValue) shouldBe expected)
      case None           => run(Property.Encode)(kit.encode(cell.encodeValue)) // representation undecided: encoding must succeed

    run(Property.Decode)(kit.decode(cell.decodeFixture) shouldBe cell.decodeExpected)
    run(Property.RoundTrip)(kit.decode(kit.encode(cell.roundTripValue)) shouldBe cell.roundTripValue)
  end for
end BsonPositionMatrixSpec

object BsonPositionMatrixSpec:

  final case class Scalar[A](name: String, a: A, aBson: BsonValue, b: A, bBson: BsonValue)

  enum Position(val label: String):
    case Direct extends Position("direct field")
    case Opt extends Position("Option[T]")
    case Lst extends Position("List[T]")
    case Sq extends Position("Seq[T]")
    case IdxSeq extends Position("IndexedSeq[T]")
    case Vec extends Position("Vector[T]")
    case St extends Position("Set[T]")
    case Mp extends Position("Map[String, T]")
    case Nested extends Position("nested")
  end Position

  enum Property(val label: String):
    case Encode extends Property("encode")
    case Decode extends Property("decode: hand-written fixture")
    case RoundTrip extends Property("round trip")

  /** A reproduced defect. `status` is KNOWN_FAILURE for a confirmed invariant violation, DECISION_REQUIRED when the correct behavior needs
    * a maintainer decision (the assertion then states the candidate, never an approved contract).
    */
  final case class Known(finding: String, status: String, reproduces: Throwable => Boolean)

  /** One matrix cell, self-describing so that a future verifier can reuse it.
    *
    * @param encodeExpected
    *   the exact document `encodeValue` must produce, or `None` when the representation is undecided — the encode check then only requires
    *   that encoding succeeds
    */
  final case class MatrixCell[M](
      scalar: String,
      position: Position,
      modelClass: Class[M],
      registry: CodecRegistry,
      encodeValue: M,
      encodeExpected: Option[BsonDocument],
      decodeFixture: BsonDocument,
      decodeExpected: M,
      roundTripValue: M
  ):
    def label: String = if position == Position.Nested then s"$scalar" else s"$scalar in ${position.label}"
    def representationUndecided: MatrixCell[M] = copy(encodeExpected = None)
  end MatrixCell

  private def doc(v: BsonValue): BsonDocument = BsonDocument("v", v)
  def arr(values: BsonValue*): BsonArray = BsonArray(values.toList.asJava)

  def direct[A, M](s: Scalar[A], reg: CodecRegistry, cls: Class[M])(mk: A => M): MatrixCell[M] =
    MatrixCell(s.name, Position.Direct, cls, reg, mk(s.a), Some(doc(s.aBson)), doc(s.bBson), mk(s.b), mk(s.b))

  def option[A, M](s: Scalar[A], reg: CodecRegistry, cls: Class[M])(mk: Option[A] => M): MatrixCell[M] =
    MatrixCell(s.name, Position.Opt, cls, reg, mk(Some(s.a)), Some(doc(s.aBson)), doc(s.bBson), mk(Some(s.b)), mk(Some(s.b)))

  /** `List`, `Seq`, `IndexedSeq`, `Vector`: two elements, written in order. */
  def seqLike[A, M](position: Position, s: Scalar[A], reg: CodecRegistry, cls: Class[M])(mk: List[A] => M): MatrixCell[M] =
    val two = mk(List(s.a, s.b))
    val bson = doc(arr(s.aBson, s.bBson))
    MatrixCell(s.name, position, cls, reg, two, Some(bson), bson, two, two)

  /** `Set`: the encoded element order of a multi-element set is not specified, so the exact-BSON check uses one element. */
  def set[A, M](s: Scalar[A], reg: CodecRegistry, cls: Class[M])(mk: Set[A] => M): MatrixCell[M] =
    MatrixCell(
      s.name,
      Position.St,
      cls,
      reg,
      mk(Set(s.a)),
      Some(doc(arr(s.aBson))),
      doc(arr(s.aBson, s.bBson)),
      mk(Set(s.a, s.b)),
      mk(Set(s.a, s.b))
    )

  /** `Map[String, T]`: an embedded document keyed by the map keys. BSON document equality ignores key order. */
  def map[A, M](s: Scalar[A], reg: CodecRegistry, cls: Class[M])(mk: Map[String, A] => M): MatrixCell[M] =
    val value = mk(Map("k1" -> s.a, "k2" -> s.b))
    val bson = BsonDocument("k1", s.aBson).append("k2", s.bBson)
    MatrixCell(s.name, Position.Mp, cls, reg, value, Some(doc(bson)), doc(bson), value, value)
end BsonPositionMatrixSpec
