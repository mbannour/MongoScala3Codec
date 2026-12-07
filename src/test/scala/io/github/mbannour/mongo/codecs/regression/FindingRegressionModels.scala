package io.github.mbannour.mongo.codecs.regression

import java.util.UUID

import org.bson.types.ObjectId
import org.mongodb.scala.bson.annotations.BsonProperty

import io.github.mbannour.bson.macros.{BsonEnum, BsonId}

/** Minimal models for the per-finding regressions in `FindingRegressionSpec`. Each one reproduces a single finding of
  * `docs/architecture/TECHNICAL_AUDIT.md` and nothing else. They are top-level so that `Mirror`-based code and `typeCheckErrors` snippets
  * can name them by a stable path.
  */
object FindingRegressionModels:

  // F-02 — UUID by position
  final case class UuidDirect(v: UUID)
  final case class UuidOption(v: Option[UUID])

  // F-03 — Option as a collection element or map value
  final case class OptionElements(v: List[Option[Int]])
  final case class OptionValues(v: Map[String, Option[Int]])

  // F-04 — a map key equal to a sibling field name
  final case class MapKeyClash(count: String, m: Map[String, Int])

  /** Same collision, but the sibling's type can also read the stored value, so nothing throws. */
  final case class MapKeyClashCompatible(count: Long, m: Map[String, Int])

  // F-05 — narrow integer types
  final case class ByteField(b: Byte)
  final case class ShortField(s: Short)
  final case class CharField(c: Char)
  final case class ByteList(v: List[Byte])

  // F-06 — a nested type whose simple name equals the root's
  object f06:
    final case class Item(name: String, inner: other.Item)
    object other:
      final case class Item(a: Int)

  // F-07 — @BsonEnum(nameField)
  enum Level(val code: String):
    case Lo extends Level("L")
    case Hi extends Level("H")
  final case class AnnotatedLevel(@BsonEnum(nameField = "code") level: Level)

  // F-08 — MongoFieldMapper vs the codec
  final case class WithBsonId(@BsonId id: String, @BsonProperty("n") name: String)

  /** One pair per lookup order. Each simple name is used by exactly one test, so the global cache cannot couple tests to each other. */
  object f08PlainFirst:
    object plain:
      final case class F08PairPlainFirst(x: Int)
    object renamed:
      final case class F08PairPlainFirst(@BsonProperty("renamed") x: Int)

  object f08RenamedFirst:
    object plain:
      final case class F08PairRenamedFirst(x: Int)
    object renamed:
      final case class F08PairRenamedFirst(@BsonProperty("renamed") x: Int)

  // F-09 — named-argument annotation form. Declaring the model compiles; deriving a codec for it is what fails.
  final case class NamedArgument(@BsonProperty(key = "n") name: String)
  final case class PositionalArgument(@BsonProperty("n") name: String)

  // F-10 — BsonCodec.derived
  final case class DerivedWithObjectId(_id: ObjectId, name: String)
  final case class DerivedInner(x: Int)
  final case class DerivedOuter(inner: DerivedInner)
  final case class DerivedUuid(u: UUID)
  final case class DerivedOptionUuid(u: Option[UUID])

  // F-12 — Option field with a non-None default
  final case class OptionWithDefault(o: Option[Int] = Some(5))
  final case class PlainWithDefault(n: Int = 5)

  // F-13 — null String field
  final case class NullableString(s: String)

  // Behavior probes of BUILD_BASELINE without a finding: references only
  final case class Bytes(b: Array[Byte])
  object Opaque:
    opaque type Email = String
    object Email:
      def apply(value: String): Email = value
  final case class WithOpaque(e: Opaque.Email)
end FindingRegressionModels
