package io.github.mbannour.mongo.codecs.regression

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.{Callable, CountDownLatch, Executors, TimeUnit}

import scala.jdk.CollectionConverters.*

import org.bson.codecs.configuration.{CodecConfigurationException, CodecProvider, CodecRegistries, CodecRegistry}
import org.bson.codecs.{Codec, EncoderContext}
import org.bson.{BsonArray, BsonDocument, BsonDocumentWriter, BsonDouble, BsonString, BsonValue}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import io.github.mbannour.mongo.codecs.RegistryBuilder
import io.github.mbannour.mongo.codecs.RegistryBuilder$package.RegistryBuilder.*
import io.github.mbannour.mongo.codecs.regression.FloatCustomCodecModels.*

/** TASK-008 release concerns R-A and R-B: how a `Float` inside `Option`, a single-level collection or a `Map` value tells "the registry has
  * no `float` codec" (write a BSON double, the F-01 fix) from "looking the codec up failed" (fail the write, as v1.0.1 did).
  *
  * `CodecRegistry.get(Class)` reports both with `CodecConfigurationException`, so its exception cannot tell them apart. The
  * `CodecProvider.get(Class, CodecRegistry)` contract can: `null` means "cannot provide", and anything thrown is a failure. Every test here
  * scripts a provider's answer for the primitive `float` class and checks the write against a hand-written document or the v1.0.1 error.
  * Before TASK-008 a lookup that threw `CodecConfigurationException` was taken as absence, remembered, and a double was written.
  */
class FloatLookupFailureSpec extends AnyFlatSpec with Matchers:

  /** A provider that answers only for the primitive `float` class, with `answer(n)` on its n-th lookup (1-based). */
  private final class ScriptedFloatProvider(answer: Int => Codec[Float]) extends CodecProvider:
    val lookups = new AtomicInteger
    override def get[T](clazz: Class[T], registry: CodecRegistry): Codec[T] =
      if clazz == classOf[Float] then answer(lookups.incrementAndGet()).asInstanceOf[Codec[T]] else null

  private val defaults = RegressionRegistries.driverDefaults

  private def misconfigured(n: Int): CodecConfigurationException = new CodecConfigurationException(s"float provider misconfigured ($n)")

  private inline def build(base: CodecRegistry): CodecRegistry =
    RegistryBuilder.from(base).registerAll[(CDirect, COption, CList, CVector, CSet, CMap, CHolder, CHolderOwner)].build

  private def withProvider(provider: CodecProvider): CodecRegistry =
    build(CodecRegistries.fromRegistries(CodecRegistries.fromProviders(provider), defaults))

  private def encode[T](reg: CodecRegistry, value: T): BsonDocument =
    val codec = reg.get(value.getClass.asInstanceOf[Class[T]])
    val document = new BsonDocument()
    codec.encode(new BsonDocumentWriter(document), value, EncoderContext.builder().build())
    document

  private def d(v: Double): BsonDouble = BsonDouble(v)
  private def s(v: String): BsonString = BsonString(v)
  private def arr(values: BsonValue*): BsonArray = BsonArray(values.asJava)
  private def doc(entries: (String, BsonValue)*): BsonDocument =
    val document = new BsonDocument()
    entries.foreach((k, v) => document.append(k, v))
    document

  /** The positions whose writer consults the registry for `float`, with the document each produces for an element BSON value. */
  private val positions: List[(String, Any, BsonValue => BsonDocument)] = List(
    ("Option", COption(Some(1.5f)), x => doc("f" -> x)),
    ("List", CList(List(1.5f)), x => doc("f" -> arr(x))),
    ("Vector", CVector(Vector(1.5f)), x => doc("f" -> arr(x))),
    ("Set", CSet(Set(1.5f)), x => doc("f" -> arr(x))),
    ("Map", CMap(Map("k" -> 1.5f)), x => doc("f" -> doc("k" -> x)))
  )

  // R-A — a failed lookup is a failure, not codec absence

  "A provider that throws CodecConfigurationException while looking up float" should "fail the write as v1.0.1 did, not write a double" in {
    for (name, value, _) <- positions do
      withClue(name) {
        val provider = ScriptedFloatProvider(n => throw misconfigured(n))
        val reg = withProvider(provider)
        reg.get(value.getClass) // the model's codec is obtained without looking float up
        provider.lookups.get shouldBe 0
        val error = the[IllegalArgumentException] thrownBy encode(reg, value)
        error.getMessage shouldBe "No codec found for type: float"
        error.getCause shouldBe a[CodecConfigurationException]
        error.getCause.getMessage shouldBe "float provider misconfigured (1)"
      }
  }

  it should "fail a Float inside a nested case class the same way" in {
    val reg = withProvider(ScriptedFloatProvider(n => throw misconfigured(n)))
    val error = the[IllegalArgumentException] thrownBy encode(reg, CHolderOwner(CHolder(1.5f, Some(2.5f), Nil), Nil))
    error.getMessage shouldBe "No codec found for type: float"
  }

  it should "keep failing on every later write: the failure is not remembered as absence" in {
    val provider = ScriptedFloatProvider(n => throw misconfigured(n))
    val reg = withProvider(provider)
    for attempt <- 1 to 3 do
      val error = the[IllegalArgumentException] thrownBy encode(reg, CList(List(1.5f)))
      error.getCause.getMessage shouldBe s"float provider misconfigured ($attempt)"
  }

  it should "not affect a direct Float field, which never consults the registry" in {
    val provider = ScriptedFloatProvider(n => throw misconfigured(n))
    encode(withProvider(provider), CDirect(1.5f)) shouldBe doc("f" -> d(1.5))
    provider.lookups.get shouldBe 0
  }

  it should "not be consulted for an empty collection or map, which v1.0.1 also wrote without a lookup" in {
    val provider = ScriptedFloatProvider(n => throw misconfigured(n))
    val reg = withProvider(provider)
    encode(reg, CList(Nil)) shouldBe doc("f" -> arr())
    encode(reg, CMap(Map.empty)) shouldBe doc("f" -> doc())
    encode(reg, COption(None)) shouldBe doc("f" -> org.bson.BsonNull.VALUE)
    provider.lookups.get shouldBe 0
  }

  it should "fail at the first element, after a single lookup" in {
    val provider = ScriptedFloatProvider(n => throw misconfigured(n))
    an[IllegalArgumentException] should be thrownBy encode(withProvider(provider), CList(List(1.5f, 2.5f, 3.5f)))
    provider.lookups.get shouldBe 1
  }

  "A provider that throws another exception while looking up float" should "propagate it unwrapped, as v1.0.1 did" in {
    val reg = withProvider(ScriptedFloatProvider(_ => throw new IllegalStateException("provider broken")))
    for (name, value, _) <- positions do
      withClue(name) {
        val error = the[IllegalStateException] thrownBy encode(reg, value)
        error.getMessage shouldBe "provider broken"
      }
  }

  "A provider whose first float lookup fails" should "use the codec it provides on a later write" in {
    val provider = ScriptedFloatProvider(n => if n == 1 then throw misconfigured(n) else PrimitiveFloatCodec)
    val reg = withProvider(provider)
    an[IllegalArgumentException] should be thrownBy encode(reg, CList(List(1.5f)))
    encode(reg, CList(List(1.5f))) shouldBe doc("f" -> arr(s("p1.5")))
  }

  it should "write a double on a later write once it reports that it has no codec" in {
    val provider = ScriptedFloatProvider(n => if n == 1 then throw misconfigured(n) else null)
    val reg = withProvider(provider)
    an[IllegalArgumentException] should be thrownBy encode(reg, CList(List(1.5f)))
    encode(reg, CList(List(1.5f))) shouldBe doc("f" -> arr(d(1.5)))
  }

  // Absence and presence established through the provider contract

  "A provider that reports no float codec" should "let every position write a BSON double (F-01)" in {
    val reg = withProvider(ScriptedFloatProvider(_ => null))
    for (name, value, shape) <- positions do withClue(name)(encode(reg, value) shouldBe shape(d(1.5)))
  }

  it should "not have that answer remembered, so a codec it provides later is used, as the driver's registry does" in {
    val provider = ScriptedFloatProvider(n => if n == 1 then null else PrimitiveFloatCodec)
    val reg = withProvider(provider)
    encode(reg, COption(Some(1.5f))) shouldBe doc("f" -> d(1.5))
    encode(reg, COption(Some(1.5f))) shouldBe doc("f" -> s("p1.5"))
  }

  "A provider that supplies a float codec" should "have that codec write every position (v1.0.1 behavior)" in {
    val reg = withProvider(ScriptedFloatProvider(_ => PrimitiveFloatCodec))
    for (name, value, shape) <- positions do withClue(name)(encode(reg, value) shouldBe shape(s("p1.5")))
  }

  "A codec supplied by a provider that refuses a value" should "fail with its own exception, not fall back to a double" in {
    val reg = withProvider(ScriptedFloatProvider(_ => RejectingFloatCodec))
    (the[CustomCodecRejection] thrownBy encode(reg, CMap(Map("k" -> 1.5f)))).getMessage shouldBe "custom codec refuses 1.5"
  }

  // R-B — one lookup per field write, no shared or stale state between registries, writes or threads

  "A Float collection or map field" should "ask the provider once per field write, at its first element" in {
    for (name, value, shape) <- List(
        ("List", CList(List.fill(20)(1.5f)), doc("f" -> arr(List.fill(20)(s("p1.5"))*))),
        ("Map", CMap((1 to 20).map(i => s"k$i" -> 1.5f).toMap), doc("f" -> doc((1 to 20).map(i => s"k$i" -> (s("p1.5"): BsonValue))*)))
      )
    do
      withClue(name) {
        val provider = ScriptedFloatProvider(_ => PrimitiveFloatCodec)
        val reg = withProvider(provider)
        encode(reg, value) shouldBe shape
        encode(reg, value) shouldBe shape
        // One probe per write (2), plus the one resolution of the codec itself, which is cached like any found codec, as in v1.0.1.
        provider.lookups.get shouldBe 3
        encode(reg, value) shouldBe shape
        provider.lookups.get shouldBe 4
      }
  }

  "Independent registries" should "each keep their own float answer when used alternately" in {
    val failing = withProvider(ScriptedFloatProvider(n => throw misconfigured(n)))
    val absent = build(defaults)
    val custom = withProvider(ScriptedFloatProvider(_ => PrimitiveFloatCodec))
    for _ <- 1 to 2 do
      an[IllegalArgumentException] should be thrownBy encode(failing, CList(List(1.5f)))
      encode(absent, CList(List(1.5f))) shouldBe doc("f" -> arr(d(1.5)))
      encode(custom, CList(List(1.5f))) shouldBe doc("f" -> arr(s("p1.5")))
  }

  "Concurrent writes through one codec" should "all produce the same document or the same failure" in {
    val threads = 8
    val writesPerThread = 50
    def runConcurrently(reg: CodecRegistry): List[Either[String, BsonDocument]] =
      val codec = reg.get(classOf[CList])
      val start = new CountDownLatch(1)
      val pool = Executors.newFixedThreadPool(threads)
      try
        val tasks = List.fill(threads)(
          pool.submit(
            new Callable[List[Either[String, BsonDocument]]]:
              override def call(): List[Either[String, BsonDocument]] =
                start.await()
                List.fill(writesPerThread) {
                  val document = new BsonDocument()
                  try
                    codec.encode(new BsonDocumentWriter(document), CList(List(1.5f, 2.5f)), EncoderContext.builder().build())
                    Right(document)
                  catch case e: IllegalArgumentException => Left(e.getMessage)
                }
              end call
          )
        )
        start.countDown()
        tasks.flatMap(_.get(60, TimeUnit.SECONDS))
      finally pool.shutdownNow()
      end try
    end runConcurrently

    val absentResults = runConcurrently(build(defaults))
    absentResults should have size (threads * writesPerThread).toLong
    absentResults.distinct shouldBe List(Right(doc("f" -> arr(d(1.5), d(2.5)))))

    runConcurrently(withProvider(ScriptedFloatProvider(_ => PrimitiveFloatCodec))).distinct shouldBe
      List(Right(doc("f" -> arr(s("p1.5"), s("p2.5")))))

    runConcurrently(withProvider(ScriptedFloatProvider(n => throw misconfigured(n)))).distinct shouldBe
      List(Left("No codec found for type: float"))
  }
end FloatLookupFailureSpec
