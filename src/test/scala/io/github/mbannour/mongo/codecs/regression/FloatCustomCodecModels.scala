package io.github.mbannour.mongo.codecs.regression

import org.bson.codecs.configuration.CodecConfigurationException
import org.bson.codecs.{Codec, DecoderContext, EncoderContext}
import org.bson.{BsonReader, BsonWriter}

/** Models and user codecs for `FloatCustomCodecCompatibilitySpec` (TASK-006).
  *
  * Self-contained on purpose: the spec is also compiled against the v1.0.1 sources and the TASK-004 tree to compare revisions, so it uses
  * nothing that did not exist in v1.0.1.
  */
object FloatCustomCodecModels:

  final case class CDirect(f: Float)
  final case class COption(f: Option[Float])
  final case class CList(f: List[Float])
  final case class CVector(f: Vector[Float])
  final case class CSet(f: Set[Float])
  final case class CMap(f: Map[String, Float])
  final case class COptionList(f: Option[List[Float]])
  final case class CListList(f: List[List[Float]])
  final case class CMapList(f: Map[String, List[Float]])
  final case class CHolder(d: Float, o: Option[Float], l: List[Float])
  final case class CHolderOwner(h: CHolder, hs: List[CHolder])

  /** `n` is a sibling field whose name is also used as a map key (F-04 together with a custom Float codec). */
  final case class CMapWithSibling(n: Double, f: Map[String, Float])

  /** Registered for the primitive `float` class (Scala `classOf[Float]`): the natural way to write a Scala `Codec[Float]`, and the class
    * v1.0.1 looked up for `Option`, single-level collection and map-value positions. Writes a string, so its use is visible.
    */
  object PrimitiveFloatCodec extends Codec[Float]:
    override def encode(writer: BsonWriter, value: Float, ctx: EncoderContext): Unit = writer.writeString(s"p$value")
    override def decode(reader: BsonReader, ctx: DecoderContext): Float = reader.readString().drop(1).toFloat
    override def getEncoderClass: Class[Float] = classOf[Float]

  /** Registered for `java.lang.Float`: the class the driver's collection codecs look up for nested collections, and the class decoding
    * falls back to for a non-double BSON value.
    */
  object BoxedFloatCodec extends Codec[java.lang.Float]:
    override def encode(writer: BsonWriter, value: java.lang.Float, ctx: EncoderContext): Unit = writer.writeString(s"b$value")
    override def decode(reader: BsonReader, ctx: DecoderContext): java.lang.Float = java.lang.Float.valueOf(reader.readString().drop(1))
    override def getEncoderClass: Class[java.lang.Float] = classOf[java.lang.Float]

  final class CustomCodecRejection(message: String) extends RuntimeException(message)

  /** A primitive `float` codec that deliberately refuses every value. */
  object RejectingFloatCodec extends Codec[Float]:
    override def encode(writer: BsonWriter, value: Float, ctx: EncoderContext): Unit =
      throw new CustomCodecRejection(s"custom codec refuses $value")
    override def decode(reader: BsonReader, ctx: DecoderContext): Float = throw new CustomCodecRejection("custom codec refuses to decode")
    override def getEncoderClass: Class[Float] = classOf[Float]

  /** A primitive `float` codec that refuses with the driver's configuration exception, which the writer has always re-wrapped. */
  object ConfigRejectingFloatCodec extends Codec[Float]:
    override def encode(writer: BsonWriter, value: Float, ctx: EncoderContext): Unit =
      throw new CodecConfigurationException(s"custom codec cannot encode $value")
    override def decode(reader: BsonReader, ctx: DecoderContext): Float = throw new CodecConfigurationException(
      "custom codec cannot decode"
    )
    override def getEncoderClass: Class[Float] = classOf[Float]
end FloatCustomCodecModels
