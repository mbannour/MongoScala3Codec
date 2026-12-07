package io.github.mbannour.mongo.codecs.regression

/** Models for [[OptionElementDecodingSpec]] (F-03 reader milestone, ADR-003). Names are unique on purpose: model identity is still resolved
  * by simple name in places (F-06).
  */
object OptionElementDecodingModels:

  // A. Ordered collections of Option[Int].
  final case class OeList(v: List[Option[Int]])
  final case class OeVector(v: Vector[Option[Int]])
  final case class OeSeq(v: Seq[Option[Int]])
  final case class OeIndexed(v: IndexedSeq[Option[Int]])

  // B. Set.
  final case class OeSet(v: Set[Option[Int]])

  // C. Map values, including a key equal to a sibling field's name (F-04 must stay fixed).
  final case class OeMap(v: Map[String, Option[Int]])
  final case class OeMapString(v: Map[String, Option[String]])
  final case class OeMapSibling(count: String, v: Map[String, Option[Int]])

  // D. Element types.
  final case class OeString(v: List[Option[String]])
  final case class OeBoolean(v: List[Option[Boolean]])
  final case class OeFloat(v: List[Option[Float]])
  final case class OeByte(v: List[Option[Byte]])
  final case class OeShort(v: List[Option[Short]])
  final case class OeChar(v: List[Option[Char]])
  final case class OeItem(n: Int, s: String)
  final case class OeProducts(v: IndexedSeq[Option[OeItem]])
  sealed trait OeShape
  final case class OeCircle(r: Int) extends OeShape
  final case class OeSquare(side: Int) extends OeShape
  final case class OeShapes(v: List[Option[OeShape]])

  // F. Nested shapes.
  final case class OeOptionList(v: Option[List[Option[Int]]])
  final case class OeListList(v: List[List[Option[Int]]])
  final case class OeMapList(v: Map[String, List[Option[Int]]])
  final case class OeListMap(v: List[Map[String, Option[Int]]])
  final case class OeOptionMap(v: Option[Map[String, Option[Int]]])

  // G. Product-field Option, which must not change.
  final case class OeField(o: Option[Int])
  final case class OeFieldDefault(o: Option[Int] = Some(5))

  // I. A type read by a custom codec (registered with withCodec): "12.34" <-> OeMoney(1234); "boom" throws; "nil" decodes to JVM null.
  final case class OeMoney(cents: Long)
  final case class OeMoneys(v: List[Option[OeMoney]])
  final case class OeMoneyMap(v: Map[String, Option[OeMoney]])
  final case class OeMoneyField(o: Option[OeMoney])

  // J. Nested Option as an element: not supported (ADR-003 N-1).
  final case class OeNested(v: List[Option[Option[Int]]])
end OptionElementDecodingModels
