package t5

import scala.collection.{immutable as im, mutable as mu}
import scala.util.Try
import org.bson.BsonDocument
import org.bson.codecs.configuration.CodecRegistry
import scala.compiletime.testing.typeCheckErrors
import _root_.io.github.mbannour.mongo.codecs.{CodecTestKit, RegistryBuilder}
import _root_.io.github.mbannour.mongo.codecs.RegistryBuilder.{*, given}

object K:
  case class KList(v: List[Int]); case class KSeq(v: Seq[Int]); case class KVector(v: Vector[Int]); case class KSet(v: Set[Int])
  case class KIndexedSeq(v: IndexedSeq[Int]); case class KIterable(v: Iterable[Int]); case class KArraySeq(v: im.ArraySeq[Int])
  case class KListSet(v: im.ListSet[Int]); case class KTreeSet(v: im.TreeSet[Int]); case class KSortedSet(v: im.SortedSet[Int])
  case class KHashSet(v: im.HashSet[Int]); case class KLazyList(v: LazyList[Int]); case class KQueue(v: im.Queue[Int])
  case class KArrayBuffer(v: mu.ArrayBuffer[Int]); case class KMuSet(v: mu.Set[Int]); case class KMuMap(v: mu.Map[String, Int])
  case class KTreeMap(v: im.TreeMap[String, Int]); case class KListMap(v: im.ListMap[String, Int]); case class KSortedMap(v: im.SortedMap[String, Int])
  case class KArrayInt(v: Array[Int]); case class KJavaList(v: java.util.List[Int]); case class KCollSeq(v: scala.collection.Seq[Int])
  case class KMap(v: Map[String, Int])

object T5Kinds:
  import K.*
  def p(m: String): Unit = println(s"@@ D04 | $m")
  def show(t: Try[?]): String = t.fold(e => s"FAIL ${e.getClass.getSimpleName}: ${String.valueOf(e.getMessage).take(140)}", v => s"$v [${v match { case p: Product => p.productElement(0).getClass.getName; case x => x.getClass.getName }}]")
  val base = T5Main.bsonDefaults
  inline def rt[T](name: String, v: T)(using ct: scala.reflect.ClassTag[T]): Unit =
    val r: Try[CodecRegistry] = Try(RegistryBuilder.from(base).register[T].build)
    r.fold(e => p(s"$name | build FAIL ${e.getMessage.take(140)}"), reg =>
      val k = Try(CodecTestKit(reg.get(ct.runtimeClass.asInstanceOf[Class[T]])))
      val enc = k.flatMap(kk => Try(kk.encode(v)))
      p(s"$name | encode ${enc.fold(e => s"FAIL ${e.getClass.getSimpleName}: ${String.valueOf(e.getMessage).take(140)}", _.toJson)}")
      val doc = BsonDocument.parse(if name.contains("Map") then """{"v":{"b":2,"a":1}}""" else """{"v":[3,1,2]}""")
      p(s"$name | decode ${show(k.flatMap(kk => Try(kk.decode(doc))))}")
    )
  def main(args: Array[String]): Unit =
    rt("List", KList(List(1))); rt("Seq", KSeq(Seq(1))); rt("Vector", KVector(Vector(1))); rt("Set", KSet(Set(1)))
    rt("IndexedSeq", KIndexedSeq(IndexedSeq(1))); rt("Iterable", KIterable(Iterable(1))); rt("ArraySeq", KArraySeq(im.ArraySeq(1)))
    rt("ListSet", KListSet(im.ListSet(1))); rt("TreeSet", KTreeSet(im.TreeSet(1))); rt("SortedSet", KSortedSet(im.SortedSet(1)))
    rt("HashSet", KHashSet(im.HashSet(1))); rt("LazyList", KLazyList(LazyList(1))); rt("Queue", KQueue(im.Queue(1)))
    rt("ArrayBuffer", KArrayBuffer(mu.ArrayBuffer(1))); rt("mutable.Set", KMuSet(mu.Set(1))); rt("mutable.Map", KMuMap(mu.Map("a" -> 1)))
    rt("TreeMap", KTreeMap(im.TreeMap("a" -> 1))); rt("ListMap", KListMap(im.ListMap("a" -> 1))); rt("SortedMap", KSortedMap(im.SortedMap("a" -> 1)))
    rt("Array[Int]", KArrayInt(Array(1))); rt("java.util.List", KJavaList(java.util.List.of(1))); rt("collection.Seq", KCollSeq(scala.collection.Seq(1)))
    rt("Map", KMap(Map("a" -> 1)))
