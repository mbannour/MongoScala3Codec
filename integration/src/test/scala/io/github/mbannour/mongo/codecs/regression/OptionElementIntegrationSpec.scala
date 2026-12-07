package io.github.mbannour.mongo.codecs.regression

import com.dimafeng.testcontainers.{ForAllTestContainer, MongoDBContainer}
import org.bson.codecs.configuration.CodecRegistry
import org.bson.types.ObjectId
import org.bson.{BsonArray, BsonDocument, BsonInt32, BsonNull, BsonObjectId, BsonString}
import org.mongodb.scala.*
import org.mongodb.scala.model.Filters
import org.scalatest.concurrent.ScalaFutures
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.time.{Millis, Seconds, Span}

import io.github.mbannour.mongo.codecs.RegistryBuilder
import io.github.mbannour.mongo.codecs.RegistryBuilder.{*, given}

object OptionElementIntegrationModels:
  final case class OptionalScores(_id: ObjectId, scores: List[Option[Int]], tags: Map[String, Option[String]], seen: Set[Option[Int]])

/** F-03 reader milestone (ADR-003) against a real server: a document holding `null` elements and `null` map values, inserted as raw BSON
  * (the writer is deferred, so nothing here goes through the encoder), reads back through the derived codec with the driver's default
  * registry as `None` elements, `key -> None` entries and `Some` values, with every key preserved.
  */
class OptionElementIntegrationSpec extends AnyFlatSpec with ForAllTestContainer with Matchers with ScalaFutures:
  import OptionElementIntegrationModels.*

  implicit val defaultPatience: PatienceConfig = PatienceConfig(timeout = Span(60, Seconds), interval = Span(500, Millis))

  override val container: MongoDBContainer = MongoDBContainer("mongo:6.0.19")

  private lazy val client: MongoClient = MongoClient(s"mongodb://${container.containerIpAddress}:${container.mappedPort(27017)}")

  private lazy val registry: CodecRegistry =
    RegistryBuilder.from(MongoClient.DEFAULT_CODEC_REGISTRY).register[OptionalScores].build

  private def db = client.getDatabase("option_elements_db")

  "A stored document with null elements and null map values" should "read back as None elements and key -> None entries" in {
    val id = new ObjectId("507f1f77bcf86cd799439011")
    val scores = new BsonArray(); List(BsonInt32(3), BsonNull.VALUE, BsonInt32(3), BsonNull.VALUE).foreach(v => scores.add(v))
    val seen = new BsonArray(); List(BsonNull.VALUE, BsonInt32(1), BsonNull.VALUE).foreach(v => seen.add(v))
    val stored = new BsonDocument("_id", BsonObjectId(id))
      .append("scores", scores)
      .append("tags", new BsonDocument("a", BsonString("x")).append("b", BsonNull.VALUE))
      .append("seen", seen)

    db.getCollection[BsonDocument]("raw_scores").insertOne(stored).toFuture().futureValue

    val read = db.withCodecRegistry(registry).getCollection[OptionalScores]("raw_scores").find(Filters.eq("_id", id)).head().futureValue

    read shouldBe OptionalScores(id, List(Some(3), None, Some(3), None), Map("a" -> Some("x"), "b" -> None), Set(None, Some(1)))
    read.scores.foreach(e => e shouldBe a[Option[?]])
    read.tags.keySet shouldBe Set("a", "b")
    read.tags.values.foreach(e => e shouldBe a[Option[?]])
  }

end OptionElementIntegrationSpec
