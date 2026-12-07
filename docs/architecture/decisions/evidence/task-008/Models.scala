package m
// Models live in their own module; codecs are derived in another module (cross-module derivation).
final case class Address(street: String, city: String)
final case class User(name: String, address: Address, tags: List[String])
final case class Sib(count: String, m: Map[String, Int])           // F-04
final case class FOpt(f: Option[Float])                            // F-01
final case class FList(f: List[Float])
final case class FMap(f: Map[String, Float])
final case class FDirect(f: Float)
