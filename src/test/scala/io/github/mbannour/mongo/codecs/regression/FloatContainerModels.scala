package io.github.mbannour.mongo.codecs.regression

import org.bson.codecs.{Codec, DecoderContext, EncoderContext}
import org.bson.{BsonReader, BsonWriter}

/** Models for `FloatContainerSpec` (F-01). */
object FloatContainerModels:

  // A — direct reference
  final case class FloatDirect(f: Float)

  // B — Option
  final case class FloatOption(f: Option[Float])

  // C — collections
  final case class FloatList(f: List[Float])
  final case class FloatVector(f: Vector[Float])
  final case class FloatSet(f: Set[Float])
  final case class FloatSeq(f: Seq[Float])

  // D — maps; `n` is a sibling whose name is also used as a map key (F-04 together with F-01)
  final case class FloatMap(f: Map[String, Float])
  final case class FloatMapWithDoubleSibling(n: Double, f: Map[String, Float])

  // E — nested shapes
  final case class FloatOptionList(f: Option[List[Float]])
  final case class FloatListMap(f: List[Map[String, Float]])
  final case class FloatMapList(f: Map[String, List[Float]])
  final case class FloatListList(f: List[List[Float]])
  final case class FloatHolder(o: Option[Float], l: List[Float], m: Map[String, Float])
  final case class FloatHolderOwner(holder: FloatHolder, holders: List[FloatHolder])

  // I — custom codecs a user may have registered. Both write a string so that, if consulted, they are visible in the output.

  /** Registered for the primitive `float` class: the class the container writer looks up for single-level positions (v1.0.1, TASK-006). */
  object PrimitiveFloatAsString extends Codec[Float]:
    override def encode(writer: BsonWriter, value: Float, ctx: EncoderContext): Unit = writer.writeString(s"p$value")
    override def decode(reader: BsonReader, ctx: DecoderContext): Float = reader.readString().drop(1).toFloat
    override def getEncoderClass: Class[Float] = classOf[Float]

  /** Registered for `java.lang.Float`: the class the driver's collection codecs ask for, for boxed elements of nested collections. */
  object BoxedFloatAsString extends Codec[java.lang.Float]:
    override def encode(writer: BsonWriter, value: java.lang.Float, ctx: EncoderContext): Unit = writer.writeString(s"b$value")
    override def decode(reader: BsonReader, ctx: DecoderContext): java.lang.Float = java.lang.Float.valueOf(reader.readString().drop(1))
    override def getEncoderClass: Class[java.lang.Float] = classOf[java.lang.Float]
end FloatContainerModels
