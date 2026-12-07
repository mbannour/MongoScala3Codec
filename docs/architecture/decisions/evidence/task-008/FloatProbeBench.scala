package b
import java.util.concurrent.TimeUnit
import org.bson.{BsonDocument, BsonDocumentWriter}
import org.bson.codecs.{Codec, EncoderContext}
import org.mongodb.scala.MongoClient
import org.openjdk.jmh.annotations.*
import _root_.io.github.mbannour.mongo.codecs.RegistryBuilder
import _root_.io.github.mbannour.mongo.codecs.RegistryBuilder.*

final case class Floats(xs: List[Float])
final case class Doubles(xs: List[Double])

@State(Scope.Benchmark) @BenchmarkMode(Array(Mode.AverageTime)) @OutputTimeUnit(TimeUnit.MICROSECONDS)
class FloatProbeBench:
  private val reg = RegistryBuilder.from(MongoClient.DEFAULT_CODEC_REGISTRY).registerAll[(Floats, Doubles)].build
  private val fc: Codec[Floats] = reg.get(classOf[Floats])
  private val dc: Codec[Doubles] = reg.get(classOf[Doubles])
  private val f = Floats(List.tabulate(1000)(_.toFloat))
  private val d = Doubles(List.tabulate(1000)(_.toDouble))
  private val ctx = EncoderContext.builder().build()
  @Benchmark def listFloat1000(): BsonDocument = { val doc = new BsonDocument(); fc.encode(new BsonDocumentWriter(doc), f, ctx); doc }
  @Benchmark def listDouble1000(): BsonDocument = { val doc = new BsonDocument(); dc.encode(new BsonDocumentWriter(doc), d, ctx); doc }
