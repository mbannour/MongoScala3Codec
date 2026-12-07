package t5

import java.util.UUID
import org.bson.types.ObjectId
import io.github.mbannour.bson.macros.BsonEnum

object M:
  // D-01
  final case class UDirect(u: UUID)
  final case class UOpt(u: Option[UUID])
  final case class UList(u: List[UUID])
  final case class UVec(u: Vector[UUID])
  final case class USet(u: Set[UUID])
  final case class UMap(u: Map[String, UUID])
  final case class UOptList(u: Option[List[UUID]])
  final case class UListList(u: List[List[UUID]])

  // D-02
  final case class NByte(v: Byte)
  final case class NShort(v: Short)
  final case class NChar(v: Char)
  final case class NInt(v: Int)
  final case class NLong(v: Long)
  final case class NFloat(v: Float)
  final case class NDouble(v: Double)
  final case class NByteL(v: List[Byte])
  final case class NCharL(v: List[Char])
  final case class NCharLL(v: List[List[Char]])
  final case class NCharO(v: Option[Char])
  final case class NIntL(v: List[Int])

  // D-03
  final case class OL(v: List[Option[Int]])
  final case class OV(v: Vector[Option[Int]])
  final case class OS(v: Set[Option[Int]])
  final case class OM(v: Map[String, Option[Int]])
  final case class Leaf(x: Int)
  final case class OLeafL(v: List[Option[Leaf]])
  final case class OO(v: Option[Option[Int]])
  final case class SomeNull(v: Option[String])

  // D-05
  final case class OptDefSome(o: Option[Int] = Some(5))
  final case class OptDefNone(o: Option[Int] = None)
  final case class OptNoDef(o: Option[Int])
  final case class PlainDef(n: Int = 5)
  final case class PlainNoDef(n: Int)
  final case class StrDef(s: String = "d")
  final case class InnerDef(o: Option[Int] = Some(5))
  final case class OuterDef(inner: InnerDef)
  final case class GenDef[A](o: Option[A] = None, n: Int = 3)

  // D-06
  enum Level(val code: String):
    case Lo extends Level("L")
    case Hi extends Level("H")
  final case class Ann(@BsonEnum(nameField = "code") level: Level)
  final case class NoAnn(level: Level)

  // D-07
  final case class DFlat(name: String, n: Int, o: Option[Int], l: List[String], m: Map[String, Int], u: UUID)
  final case class DOid(_id: ObjectId)
  final case class DInner(x: Int)
  final case class DOuter(inner: DInner)
  final case class DInstant(t: java.time.Instant)
  final case class DEnum(level: Level)
end M
