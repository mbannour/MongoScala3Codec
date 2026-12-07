package io.github.mbannour.mongo.codecs.regression

/** Models for [[NumericNarrowingSpec]] (F-05, ADR-002): `Byte`, `Short` and `Char` in every position the derived decoder reads them. Names
  * are unique on purpose: model identity is still resolved by simple name in places (F-06).
  */
object NumericNarrowingModels:

  final case class NnByteDirect(v: Byte)
  final case class NnByteOption(v: Option[Byte])
  final case class NnByteList(v: List[Byte])
  final case class NnByteVector(v: Vector[Byte])
  final case class NnByteSet(v: Set[Byte])
  final case class NnByteMap(v: Map[String, Byte])
  final case class NnByteListList(v: List[List[Byte]])
  final case class NnByteMapList(v: Map[String, List[Byte]])
  final case class NnByteOptionList(v: Option[List[Byte]])

  final case class NnShortDirect(v: Short)
  final case class NnShortOption(v: Option[Short])
  final case class NnShortList(v: List[Short])
  final case class NnShortVector(v: Vector[Short])
  final case class NnShortSet(v: Set[Short])
  final case class NnShortMap(v: Map[String, Short])
  final case class NnShortListList(v: List[List[Short]])
  final case class NnShortMapList(v: Map[String, List[Short]])
  final case class NnShortOptionList(v: Option[List[Short]])

  final case class NnCharDirect(v: Char)
  final case class NnCharOption(v: Option[Char])
  final case class NnCharList(v: List[Char])
  final case class NnCharVector(v: Vector[Char])
  final case class NnCharSet(v: Set[Char])
  final case class NnCharMap(v: Map[String, Char])
  final case class NnCharListList(v: List[List[Char]])
  final case class NnCharMapList(v: Map[String, List[Char]])
  final case class NnCharOptionList(v: Option[List[Char]])
end NumericNarrowingModels
