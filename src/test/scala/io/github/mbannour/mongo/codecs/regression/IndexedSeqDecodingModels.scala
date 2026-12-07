package io.github.mbannour.mongo.codecs.regression

/** Models for [[IndexedSeqDecodingSpec]] (F-11, ADR-004 option A). Names are unique on purpose: model identity is still resolved by simple
  * name in places (F-06).
  */
object IndexedSeqDecodingModels:

  // Declared forms. `IndexedSeq` is scala.IndexedSeq, an alias of scala.collection.immutable.IndexedSeq.
  final case class IxInt(v: IndexedSeq[Int])
  final case class IxImmutable(v: scala.collection.immutable.IndexedSeq[Int])
  final case class IxCollection(v: scala.collection.IndexedSeq[Int])

  // Element types.
  final case class IxString(v: IndexedSeq[String])
  final case class IxFloat(v: IndexedSeq[Float])
  final case class IxItem(n: Int, s: String)
  final case class IxModels(v: IndexedSeq[IxItem])
  final case class IxByte(v: IndexedSeq[Byte])
  final case class IxShort(v: IndexedSeq[Short])
  final case class IxChar(v: IndexedSeq[Char])

  // Nested positions.
  final case class IxOption(v: Option[IndexedSeq[Int]])
  final case class IxInList(v: List[IndexedSeq[Int]])
  final case class IxOfList(v: IndexedSeq[List[Int]])
  final case class IxInMap(v: Map[String, IndexedSeq[Int]])

  // Other declared types in the approved contract, decoded as before (a List conforms to both).
  final case class IxIterable(v: Iterable[Int])
  final case class IxCollectionSeq(v: scala.collection.Seq[Int])

  // Kinds that stay unsupported (ADR-004): they must not start decoding by accident.
  final case class IxArraySeq(v: scala.collection.immutable.ArraySeq[Int])
  final case class IxArrayBuffer(v: scala.collection.mutable.ArrayBuffer[Int])
  final case class IxMutableIndexedSeq(v: scala.collection.mutable.IndexedSeq[Int])
end IndexedSeqDecodingModels
