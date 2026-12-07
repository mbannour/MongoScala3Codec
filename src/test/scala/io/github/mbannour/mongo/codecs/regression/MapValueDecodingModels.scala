package io.github.mbannour.mongo.codecs.regression

import org.bson.codecs.{Codec, DecoderContext, EncoderContext}
import org.bson.{BsonReader, BsonWriter}
import org.mongodb.scala.bson.annotations.BsonProperty

/** Models for `MapValueDecodingSpec` (F-04). In every model at least one map key used by the tests equals the name of a field of the
  * enclosing model, which is what used to select the wrong type.
  */
object MapValueDecodingModels:

  final case class Leaf(x: Int)

  // A — the sibling's type cannot read the map value
  final case class ProductSibling(leaf: Leaf, m: Map[String, Int])
  final case class ListSibling(tags: List[String], m: Map[String, String])
  final case class BooleanSibling(flag: Boolean, m: Map[String, Double])

  // B — the sibling's type can read the map value, and used to put the wrong boxed type into the map
  final case class IntSiblingLongMap(n: Int, m: Map[String, Long])
  final case class LongSiblingDoubleMap(n: Long, m: Map[String, Double])
  final case class DoubleSiblingFloatMap(n: Double, m: Map[String, Float])
  final case class IntSiblingNarrowMaps(n: Int, s: Map[String, Short], b: Map[String, Byte])

  // E — nested containers
  final case class NestedMaps(
      count: String,
      mm: Map[String, Map[String, Int]],
      ml: Map[String, List[Int]],
      lm: List[Map[String, Int]],
      om: Option[Map[String, Int]]
  )

  // F — products as map values; `Priced` renames a field, and its names also occur as keys and as siblings in `Catalog`
  final case class Priced(@BsonProperty("p") price: Int, count: Int)
  final case class Catalog(count: String, p: Boolean, items: Map[String, Priced])

  // G — maps inside nested products
  final case class Holder(count: String, m: Map[String, Int])
  final case class HolderOwner(label: Long, holder: Holder, holders: List[Holder], byKey: Map[String, Holder])

  // H — custom codecs for map values
  final class Money(val cents: Long):
    override def equals(other: Any): Boolean = other match
      case that: Money => that.cents == cents
      case _           => false
    override def hashCode: Int = cents.hashCode
    override def toString: String = s"Money($cents)"

  /** Stores Money as a string, so a sibling `money: Int` field could not read it. */
  object MoneyCodec extends Codec[Money]:
    override def encode(writer: BsonWriter, value: Money, ctx: EncoderContext): Unit = writer.writeString(s"${value.cents}c")
    override def decode(reader: BsonReader, ctx: DecoderContext): Money = Money(reader.readString().stripSuffix("c").toLong)
    override def getEncoderClass: Class[Money] = classOf[Money]

  final case class Wallet(money: Int, balances: Map[String, Money])

  /** A case class whose only codec is hand-written (never derived): the map path must keep delegating to it. */
  final case class Tagged(v: Int)
  object TaggedCodec extends Codec[Tagged]:
    override def encode(writer: BsonWriter, value: Tagged, ctx: EncoderContext): Unit =
      writer.writeStartDocument()
      writer.writeInt32("custom", value.v)
      writer.writeEndDocument()
    override def decode(reader: BsonReader, ctx: DecoderContext): Tagged =
      reader.readStartDocument()
      val v = reader.readInt32("custom")
      reader.readEndDocument()
      Tagged(v)
    override def getEncoderClass: Class[Tagged] = classOf[Tagged]
  end TaggedCodec

  final case class TaggedMap(custom: String, m: Map[String, Tagged])
end MapValueDecodingModels
