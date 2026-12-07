package io.github.mbannour.bson.macros

import scala.annotation.StaticAnnotation

/** Marks an enum field of a case class. '''It does not change how the field is encoded or decoded.'''
  *
  * Codecs derived through `RegistryBuilder` do not read this annotation. An enum field is written and read only by the enum codec in the
  * registry: `EnumValueCodecProvider.forStringEnum` stores the case name, `forOrdinalEnum` the ordinal, and `EnumValueCodecProvider[E,
  * V](toValue, fromValue)` whatever `toValue` returns. To store a custom member such as `code`, register that provider; the annotation can
  * stay as documentation for readers but has no effect. See `docs/ENUM_SUPPORT.md`.
  *
  * @param nameField
  *   The name of an enum member intended for serialization. Currently not used by encoding or decoding.
  *
  * {{{
  * enum Status(val code: Int):
  *   case Ok extends Status(200)
  *   case NotFound extends Status(404)
  *
  * // Stored as the case name if the base registry has EnumValueCodecProvider.forStringEnum[Status],
  * // with or without the annotation:
  * case class Response(@BsonEnum(nameField = "code") status: Status)
  * }}}
  */
case class BsonEnum(nameField: String = "") extends StaticAnnotation
