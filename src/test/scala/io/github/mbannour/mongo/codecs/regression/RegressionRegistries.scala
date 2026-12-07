package io.github.mbannour.mongo.codecs.regression

import org.bson.UuidRepresentation
import org.bson.codecs.configuration.{CodecRegistries, CodecRegistry}
import org.bson.codecs.jsr310.Jsr310CodecProvider
import org.bson.codecs.{BsonValueCodecProvider, UuidCodec, ValueCodecProvider}

/** The base registries the regression suites derive against.
  *
  * The unit module depends on `mongo-scala-bson` only, so `MongoClient.DEFAULT_CODEC_REGISTRY` (in `mongo-scala-driver`) is not available
  * here. `driverDefaults` is built from the providers of that registry that matter for codec derivation: the value codecs (which carry the
  * driver's default `UuidCodec`, whose representation is UNSPECIFIED), BSON values, JSR-310, and the Scala driver's own
  * `IterableCodecProvider`. The integration module repeats the registry-sensitive cases against the real
  * `MongoClient.DEFAULT_CODEC_REGISTRY` (`DefaultRegistryRegressionSpec`), so a divergence between the two would show up there.
  */
object RegressionRegistries:

  val driverDefaults: CodecRegistry = CodecRegistries.fromProviders(
    new ValueCodecProvider(),
    new BsonValueCodecProvider(),
    new Jsr310CodecProvider(),
    org.mongodb.scala.bson.codecs.IterableCodecProvider()
  )

  /** `driverDefaults` with the UUID representation explicitly configured as STANDARD (Binary subtype 4), the setting MongoDB recommends. */
  val uuidStandard: CodecRegistry = CodecRegistries.fromRegistries(
    CodecRegistries.fromCodecs(new UuidCodec(UuidRepresentation.STANDARD)),
    driverDefaults
  )
end RegressionRegistries
