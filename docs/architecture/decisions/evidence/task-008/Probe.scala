package app

import scala.util.Try
import org.bson.*
import org.bson.codecs.{Codec, DecoderContext, EncoderContext}
import org.bson.codecs.configuration.{CodecConfigurationException, CodecProvider, CodecRegistries, CodecRegistry}
import org.mongodb.scala.MongoClient
import _root_.io.github.mbannour.mongo.codecs.RegistryBuilder
import _root_.io.github.mbannour.mongo.codecs.RegistryBuilder.*
import m.*

object PrimFloat extends Codec[Float]:
  def encode(w: BsonWriter, v: Float, c: EncoderContext): Unit = w.writeString("p" + v)
  def decode(r: BsonReader, c: DecoderContext): Float = r.readString().drop(1).toFloat
  def getEncoderClass: Class[Float] = classOf[Float]

object FailingFloatProvider extends CodecProvider:
  def get[T](clazz: Class[T], registry: CodecRegistry): Codec[T] =
    if clazz == classOf[Float] then throw new CodecConfigurationException("float provider misconfigured") else null

object Probe:
  inline def reg(base: CodecRegistry): CodecRegistry =
    RegistryBuilder.from(base).registerAll[(Address, User, Sib, FOpt, FList, FMap, FDirect)].build

  def enc[T](r: CodecRegistry, v: T): String = Try {
    val d = new BsonDocument(); r.get(v.getClass.asInstanceOf[Class[T]]).encode(new BsonDocumentWriter(d), v, EncoderContext.builder().build()); d.toJson
  }.fold(e => s"FAIL ${e.getClass.getSimpleName}: ${e.getMessage}" + Option(e.getCause).fold("")(c => s" <- ${c.getClass.getSimpleName}: ${c.getMessage}"), identity)

  def dec[T](r: CodecRegistry, c: Class[T], json: String): String = Try {
    val v = r.get(c).decode(new BsonDocumentReader(BsonDocument.parse(json)), DecoderContext.builder().build())
    v match { case s: Sib => s"$s valueClasses=${s.m.values.map(_.asInstanceOf[Any].getClass.getSimpleName).mkString(",")}"; case o => o.toString }
  }.fold(e => s"FAIL ${e.getClass.getSimpleName}: ${e.getMessage}", identity)

  def main(args: Array[String]): Unit =
    val default = reg(MongoClient.DEFAULT_CODEC_REGISTRY)
    val custom = reg(CodecRegistries.fromRegistries(CodecRegistries.fromCodecs(PrimFloat), MongoClient.DEFAULT_CODEC_REGISTRY))
    val failing = reg(CodecRegistries.fromRegistries(CodecRegistries.fromProviders(FailingFloatProvider), MongoClient.DEFAULT_CODEC_REGISTRY))
    val user = User("Ada", Address("Main", "Paris"), List("a"))
    println("quickstart encode   | " + enc(default, user))
    println("quickstart decode   | " + dec(default, classOf[User], """{"name":"Ada","address":{"street":"Main","city":"Paris"},"tags":["a"]}"""))
    println("F-04 decode         | " + dec(default, classOf[Sib], """{"count":"x","m":{"count":1,"k":2}}"""))
    for (n, r) <- List("default" -> default, "custom-float" -> custom, "failing-provider" -> failing) do
      println(s"direct  $n | " + enc(r, FDirect(1.5f)))
      println(s"Option  $n | " + enc(r, FOpt(Some(1.5f))))
      println(s"List    $n | " + enc(r, FList(List(1.5f))))
      println(s"Map     $n | " + enc(r, FMap(Map("k" -> 1.5f))))
