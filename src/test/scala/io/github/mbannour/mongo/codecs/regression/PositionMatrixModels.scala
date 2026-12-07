package io.github.mbannour.mongo.codecs.regression

import java.time.Instant
import java.util.UUID

import org.bson.types.ObjectId

/** One model per (scalar type, container position) cell of the BSON position matrix.
  *
  * Every model has a single field `v`, so the expected document of each cell is `{"v": <the position's representation>}` and the cells
  * differ only in what the matrix is about. Models are grouped in one object per scalar; their simple names repeat across groups
  * deliberately, as flat models, which does not trigger finding F-06 (that needs a nested type sharing the root's simple name).
  */
object PositionMatrixModels:

  object StringCells:
    final case class Direct(v: String)
    final case class Opt(v: Option[String])
    final case class Lst(v: List[String])
    final case class Vec(v: Vector[String])
    final case class St(v: Set[String])
    final case class Mp(v: Map[String, String])

  object IntCells:
    final case class Direct(v: Int)
    final case class Opt(v: Option[Int])
    final case class Lst(v: List[Int])
    final case class Vec(v: Vector[Int])
    final case class St(v: Set[Int])
    final case class Mp(v: Map[String, Int])

  object LongCells:
    final case class Direct(v: Long)
    final case class Opt(v: Option[Long])
    final case class Lst(v: List[Long])
    final case class Vec(v: Vector[Long])
    final case class St(v: Set[Long])
    final case class Mp(v: Map[String, Long])

  object DoubleCells:
    final case class Direct(v: Double)
    final case class Opt(v: Option[Double])
    final case class Lst(v: List[Double])
    final case class Vec(v: Vector[Double])
    final case class St(v: Set[Double])
    final case class Mp(v: Map[String, Double])

  object FloatCells:
    final case class Direct(v: Float)
    final case class Opt(v: Option[Float])
    final case class Lst(v: List[Float])
    final case class Vec(v: Vector[Float])
    final case class St(v: Set[Float])
    final case class Mp(v: Map[String, Float])

  object BooleanCells:
    final case class Direct(v: Boolean)
    final case class Opt(v: Option[Boolean])
    final case class Lst(v: List[Boolean])
    final case class Vec(v: Vector[Boolean])
    final case class St(v: Set[Boolean])
    final case class Mp(v: Map[String, Boolean])

  object ByteCells:
    final case class Direct(v: Byte)
    final case class Opt(v: Option[Byte])
    final case class Lst(v: List[Byte])
    final case class Vec(v: Vector[Byte])
    final case class St(v: Set[Byte])
    final case class Mp(v: Map[String, Byte])

  object ShortCells:
    final case class Direct(v: Short)
    final case class Opt(v: Option[Short])
    final case class Lst(v: List[Short])
    final case class Vec(v: Vector[Short])
    final case class St(v: Set[Short])
    final case class Mp(v: Map[String, Short])

  object CharCells:
    final case class Direct(v: Char)
    final case class Opt(v: Option[Char])
    final case class Lst(v: List[Char])
    final case class Vec(v: Vector[Char])
    final case class St(v: Set[Char])
    final case class Mp(v: Map[String, Char])

  object UuidCells:
    final case class Direct(v: UUID)
    final case class Opt(v: Option[UUID])
    final case class Lst(v: List[UUID])
    final case class Vec(v: Vector[UUID])
    final case class St(v: Set[UUID])
    final case class Mp(v: Map[String, UUID])

  object ObjectIdCells:
    final case class Direct(v: ObjectId)
    final case class Opt(v: Option[ObjectId])
    final case class Lst(v: List[ObjectId])
    final case class Vec(v: Vector[ObjectId])
    final case class St(v: Set[ObjectId])
    final case class Mp(v: Map[String, ObjectId])

  object DecimalCells:
    final case class Direct(v: java.math.BigDecimal)
    final case class Opt(v: Option[java.math.BigDecimal])
    final case class Lst(v: List[java.math.BigDecimal])
    final case class Vec(v: Vector[java.math.BigDecimal])
    final case class St(v: Set[java.math.BigDecimal])
    final case class Mp(v: Map[String, java.math.BigDecimal])

  object InstantCells:
    final case class Direct(v: Instant)
    final case class Opt(v: Option[Instant])
    final case class Lst(v: List[Instant])
    final case class Vec(v: Vector[Instant])
    final case class St(v: Set[Instant])
    final case class Mp(v: Map[String, Instant])

  /** `Seq` and `IndexedSeq` share the `Iterable` write path and the `readArray` decode path with `List`, so two scalars are enough. */
  object SeqCells:
    final case class IntSeq(v: Seq[Int])
    final case class StringSeq(v: Seq[String])
    final case class IntIndexedSeq(v: IndexedSeq[Int])
    final case class StringIndexedSeq(v: IndexedSeq[String])

  /** Containers nested in containers, and case classes inside containers. Inner containers are written by the base registry's codecs. */
  object NestedCells:
    final case class Leaf(x: Int)
    final case class OptList(v: Option[List[Int]])
    final case class OptMap(v: Option[Map[String, Int]])
    final case class ListList(v: List[List[Int]])
    final case class ListMap(v: List[Map[String, Int]])
    final case class MapList(v: Map[String, List[Int]])
    final case class MapMap(v: Map[String, Map[String, Int]])
    final case class OptLeaf(v: Option[Leaf])
    final case class ListLeaf(v: List[Leaf])
    final case class MapLeaf(v: Map[String, Leaf])
  end NestedCells
end PositionMatrixModels
