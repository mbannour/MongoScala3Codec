package io.github.mbannour.mongo.codecs

import java.util.UUID

import scala.collection.mutable
import scala.quoted.*
import scala.reflect.ClassTag

import org.bson.codecs.configuration.{CodecRegistries, CodecRegistry}
import org.bson.codecs.{Codec, DecoderContext, Encoder, EncoderContext}
import org.bson.{BsonInvalidOperationException, BsonReader, BsonType, BsonWriter}

import io.github.mbannour.bson.macros.*

/** Macro-based codec generator for BSON serialization/deserialization of case classes, supporting nested and sealed hierarchies.
  */
object CaseClassCodecGenerator:

  /** Generates a BSON codec for the given type `T`.
    *
    * @param config
    *   Configuration object for codec generation behavior.
    * @param codecRegistry
    *   The base CodecRegistry to be used for nested codec lookups.
    * @tparam T
    *   The case class type for which the codec is generated.
    * @return
    *   A BSON Codec[T] instance.
    */
  private[codecs] inline def generateCodec[T](config: CodecConfig, codecRegistry: CodecRegistry)(using
      classTag: ClassTag[T]
  ): Codec[T] =
    ${ generateCodecImpl[T]('config, 'codecRegistry, 'classTag) }

  /** Macro implementation for generating a BSON Codec for a case class or sealed hierarchy.
    *
    * This macro inspects the type T at compile time, verifies it is a case class, and generates serialization/deserialization logic for all
    * fields, including support for nested case classes and sealed traits.
    *
    * Improvements in this version:
    *   - Uses CodecConfig instead of boolean flags for better extensibility
    *   - Enhanced error messages with compile-time validation
    *   - Better handling of discriminator fields
    *   - Improved type safety
    *
    * @param config
    *   The codec configuration object.
    * @param baseRegistry
    *   The CodecRegistry used for nested lookups.
    * @param classTag
    *   The ClassTag for type T.
    * @return
    *   An Expr representing a Codec[T] instance.
    */
  private def generateCodecImpl[T: Type](
      config: Expr[CodecConfig],
      baseRegistry: Expr[CodecRegistry],
      classTag: Expr[ClassTag[T]]
  )(using Quotes): Expr[Codec[T]] =
    import quotes.reflect.*

    // Ensure T is a case class OR redirect sealed traits to SealedTraitCodecGenerator
    val tpeSym = TypeRepr.of[T].typeSymbol
    if !tpeSym.flags.is(Flags.Case) then
      val typeName = tpeSym.name
      val isSealed = tpeSym.flags.is(Flags.Sealed)

      // If it's a sealed type, redirect to SealedTraitCodecGenerator
      if isSealed then return SealedTraitCodecGenerator.generateSealedCodecImpl[T](config, baseRegistry, classTag)

      // Otherwise, generate error for non-case, non-sealed types
      val typeKind =
        if tpeSym.flags.is(Flags.Trait) then "trait"
        else if tpeSym.flags.is(Flags.Abstract) then "abstract class"
        else if tpeSym.isClassDef then "regular class"
        else "type"

      val errorMessage =
        s"MongoScala3Codec cannot derive a codec for '$typeName': it is a $typeKind, not a case class or a sealed type." +
          "\n\nDerivation reads a case class's primary constructor, or a sealed type's subtypes, to decide what to write." +
          "\n\nSuggestions:" +
          s"\n  • Convert '$typeName' to a case class: case class $typeName(...)" +
          s"\n  • For a sealed trait or class, use registerSealed[$typeName] instead of register[$typeName]" +
          "\n  • For a regular class, wrap it in a case class" +
          "\n  • For an abstract class, use a sealed trait with case class subtypes instead"

      report.errorAndAbort(errorMessage)
    end if

    val bsonIdSymbol = TypeRepr.of[BsonId].typeSymbol
    val constructorParams = tpeSym.primaryConstructor.paramSymss.flatten

    // Checked before the missing-default rule below: the two annotations contradict each other whether or not a default exists.
    constructorParams
      .filter(param => param.hasAnnotation(bsonIdSymbol) && AnnotationName.isIgnored[T](param.name))
      .foreach { param =>
        report.errorAndAbort(
          s"MongoScala3Codec cannot derive a codec for '${tpeSym.name}': field '${param.name}' cannot be annotated with both" +
            " @BsonId and @BsonIgnore." +
            "\n\n@BsonId maps the field to MongoDB's '_id', while @BsonIgnore excludes the field from BSON entirely." +
            "\n\nSuggestions:" +
            s"\n  • Keep @BsonId to persist '${param.name}' as '_id'" +
            s"\n  • Or keep @BsonIgnore to leave '${param.name}' out of BSON"
        )
      }

    // An @BsonIgnore field is never read from BSON, so decoding can only supply its constructor default.
    constructorParams
      .filter(param => AnnotationName.isIgnored[T](param.name) && !param.flags.is(Flags.HasDefault))
      .foreach { param =>
        val fieldType = param.tree.asInstanceOf[ValDef].tpt.tpe.show(using Printer.TypeReprShortCode)

        report.errorAndAbort(
          s"MongoScala3Codec cannot derive a codec for '${tpeSym.name}': @BsonIgnore field '${param.name}' requires a" +
            " constructor default value." +
            s"\n\nFields annotated with @BsonIgnore are never read from BSON, so decoding has no value to supply for '${param.name}'." +
            "\n\nSuggestions:" +
            s"\n  • Add a default value: @BsonIgnore ${param.name}: $fieldType = <default>" +
            s"\n  • Or remove @BsonIgnore so '${param.name}' is stored in BSON and read back"
        )
      }

    // Every @BsonId field maps to the same '_id' name, so more than one would silently overwrite the others.
    val idFields = constructorParams.filter(_.hasAnnotation(bsonIdSymbol))
    if idFields.sizeIs > 1 then
      val names = idFields.map(param => s"'${param.name}'").mkString(", ")

      report.errorAndAbort(
        s"MongoScala3Codec cannot derive a codec for '${tpeSym.name}': it declares multiple @BsonId fields: $names." +
          "\n\nA MongoDB document can have only one '_id' field, so only one field may be annotated with @BsonId." +
          "\n\nSuggestions:" +
          "\n  • Keep @BsonId on the single field that represents the document identifier" +
          "\n  • Give the other field a distinct BSON name with @BsonProperty(\"...\")"
      )
    end if

    '{
      new Codec[T]:
        /** The runtime class for type T, used for reflection and type checks.
          */
        private val encoderClass: Class[T] = $classTag.runtimeClass.asInstanceOf[Class[T]]

        /** Configuration for codec behavior (None handling, etc.)
          */
        private val codecConfig: CodecConfig = $config

        // Maps from discriminator values to classes and vice versa.
        // Same resolution as the sealed codec, for the same reason: when this codec is registered as a
        // sealed subtype it writes the discriminator itself, and a value encoded here must stay decodable
        // through the sealed codec.
        private val caseClassesMap: Map[String, Class[?]] =
          DiscriminatorResolver.discriminatorMap(
            CaseClassMapper.caseClassSubtypes[T],
            codecConfig.discriminatorStrategy,
            encoderClass.getName
          )
        private val classToCaseClassMap: Map[Class[?], Boolean] = ClassToCaseFlagMap.classToCaseClassMap[T]
        private val fieldTypeArgsMapByClass: Map[String, Map[String, List[Class[?]]]] = CaseClassFieldMapper.createClassFieldTypeArgsMap[T]
        private lazy val caseClassesMapInv: Map[Class[?], String] = caseClassesMap.map(_.swap)

        // Compose the base registry using the provided baseRegistry and the codec for this type.
        private val baseRegistryWithThis: CodecRegistry = CodecRegistries.fromRegistries(
          $baseRegistry,
          CodecRegistries.fromCodecs(this)
        )

        /** Lazy on-demand codec cache using CachedCodecRegistry.
          *
          * Performance improvement: Instead of eagerly pre-fetching all codecs at initialization (which can cause circular dependencies and
          * slow startup), we use a CachedCodecRegistry that fetches codecs on-demand as they're needed. The CachedCodecRegistry uses a
          * thread-safe ConcurrentHashMap for lock-free caching.
          *
          * Benefits:
          *   - Avoids circular dependency issues during initialization
          *   - Faster codec creation (no upfront codec fetching)
          *   - Thread-safe for concurrent encoding/decoding
          *   - Memory efficient (only caches codecs that are actually used)
          */
        private lazy val registry: CodecRegistry = new CachedCodecRegistry(baseRegistryWithThis)

        /** Gets a codec from the cached registry.
          * @param clazz
          *   The class to get a codec for
          * @return
          *   The codec for the given class
          */
        private def getCodec[V](clazz: Class[V]): Codec[V] = registry.get(clazz)

        private def getInstance(fieldsData: Map[String, Any]): T =
          CaseClassFactory.getInstance[T](fieldsData)

        override def encode(writer: BsonWriter, value: T, encoderContext: EncoderContext): Unit =
          if value == null then
            throw new BsonInvalidOperationException(
              s"Invalid value for $encoderClass: found a null value. BSON codecs do not support null root values."
            )
          else writeValue(writer, value, encoderContext)

        /** Writes a value of type V to the BSON writer. */
        private def writeValue[V](writer: BsonWriter, value: V, encoderContext: EncoderContext): Unit =
          writer.writeStartDocument()
          val clazz = value.getClass
          caseClassesMapInv.get(clazz) match
            case Some(discriminator) =>
              // When this codec is registered as a sealed subtype, write the discriminator so
              // that Updates.set and similar operations produce a self-describing BSON document
              // that the sealed-trait codec can decode later.
              if codecConfig.writeDiscriminator then writer.writeString(codecConfig.discriminatorField, discriminator)
              // For case classes, delegate to the helper writer with the discriminator.
              CaseClassBsonWriter.writeCaseClassData(
                discriminator,
                writer,
                value.asInstanceOf[T],
                encoderContext,
                codecConfig.shouldEncodeNone,
                registry
              )
            case None =>
              // Fallback: use the codec from the cache (or registry if not cached).
              val codec = getCodec(clazz).asInstanceOf[Encoder[V]]
              encoderContext.encodeWithChildContext(codec, writer, value)
          end match
          writer.writeEndDocument()
        end writeValue

        override def decode(reader: BsonReader, decoderContext: DecoderContext): T =
          // Keyed by the type's own name, not by its discriminator: @BsonDiscriminator may move the
          // discriminator away from the simple name, while this map is always keyed by the simple name.
          val fieldTypeArgs: Map[String, List[Class[?]]] =
            fieldTypeArgsMapByClass.getOrElse(${ Expr(tpeSym.name) }, Map.empty)
          val fieldsData = mutable.Map.empty[String, Any]
          reader.readStartDocument()
          while reader.readBsonType != BsonType.END_OF_DOCUMENT do
            val name = reader.readName

            // Skip discriminator field if present (for sealed trait hierarchies)
            // The discriminator is used by SealedTraitCodecGenerator to determine the concrete type
            if name == codecConfig.discriminatorField then reader.skipValue()
            else
              val typeArgs = fieldTypeArgs.getOrElse(name, List.empty)
              if typeArgs.isEmpty then reader.skipValue()
              else
                val value = readValue(reader, decoderContext, typeArgs.head, typeArgs.tail)
                fieldsData += (name -> value)
          end while
          reader.readEndDocument()
          getInstance(fieldsData.toMap)
        end decode

        // Mapping from primitive types to their boxed counterparts.
        private val primitiveToBoxed: Map[Class[?], Class[?]] = Map(
          classOf[scala.Int] -> classOf[java.lang.Integer],
          classOf[scala.Long] -> classOf[java.lang.Long],
          classOf[scala.Double] -> classOf[java.lang.Double],
          classOf[scala.Float] -> classOf[java.lang.Float],
          classOf[scala.Boolean] -> classOf[java.lang.Boolean],
          classOf[scala.Short] -> classOf[java.lang.Short],
          classOf[scala.Byte] -> classOf[java.lang.Byte],
          classOf[scala.Char] -> classOf[java.lang.Character]
        )

        /** Specialized primitive readers to avoid boxing overhead.
          *
          * These methods read primitives directly from BSON without going through the codec lookup mechanism, avoiding unnecessary
          * boxing/unboxing and improving performance for primitive-heavy data structures.
          */
        @inline private def readInt(reader: BsonReader): Int = reader.readInt32()
        @inline private def readLong(reader: BsonReader): Long = reader.readInt64()
        @inline private def readDouble(reader: BsonReader): Double = reader.readDouble()
        @inline private def readBoolean(reader: BsonReader): Boolean = reader.readBoolean()
        @inline private def readString(reader: BsonReader): String = reader.readString()

        // F-05 (ADR-002, option A): an Int32 outside the target range is rejected, never wrapped. The message has the driver's own form
        // (NumberCodecHelper.decodeByte/decodeShort), so the same out-of-range number fails alike whether it is stored as Int32, Int64,
        // Double or Decimal128. The driver's CharacterCodec reads only strings, so Char's Int32 range is checked here alone.
        @inline private def readByte(reader: BsonReader): Byte =
          val value = reader.readInt32()
          if value < Byte.MinValue || value > Byte.MaxValue then
            throw new BsonInvalidOperationException(s"$value can not be converted into a Byte.")
          value.toByte
        @inline private def readShort(reader: BsonReader): Short =
          val value = reader.readInt32()
          if value < Short.MinValue || value > Short.MaxValue then
            throw new BsonInvalidOperationException(s"$value can not be converted into a Short.")
          value.toShort
        @inline private def readChar(reader: BsonReader): Char =
          val value = reader.readInt32()
          if value < Char.MinValue || value > Char.MaxValue then
            throw new BsonInvalidOperationException(s"$value can not be converted into a Char.")
          value.toChar

        @inline private def readFloat(reader: BsonReader): Float =
          // MongoDB stores Float as Double
          val doubleValue = reader.readDouble()
          if doubleValue.isNaN || doubleValue.isInfinite then doubleValue.toFloat
          else if doubleValue > Float.MaxValue || doubleValue < Float.MinValue then
            throw new BsonInvalidOperationException(
              s"Double value $doubleValue exceeds Float range (${Float.MinValue} to ${Float.MaxValue})"
            )
          else doubleValue.toFloat
        end readFloat

        /** Reads a value of type V from the BSON reader based on the current BSON type.
          *
          * Optimized with specialized primitive fast paths to avoid boxing overhead and unnecessary codec lookups for common primitive
          * types.
          */
        private def readValue[V](
            reader: BsonReader,
            decoderContext: DecoderContext,
            clazz: Class[V],
            typeArgs: List[Class[?]]
        ): V =
          if clazz eq classOf[Option[?]] then readOptionalElement(reader, decoderContext, typeArgs).asInstanceOf[V]
          else
            reader.getCurrentBsonType match
              case BsonType.DOCUMENT =>
                readDocument(reader, decoderContext, clazz, typeArgs)
              case BsonType.ARRAY =>
                readArray(reader, decoderContext, clazz, typeArgs)
              case BsonType.NULL =>
                reader.readNull()
                null.asInstanceOf[V]

              // Specialized fast paths for primitives (avoid boxing and codec lookup)
              case BsonType.INT32 if clazz == classOf[Int] || clazz == classOf[java.lang.Integer] =>
                readInt(reader).asInstanceOf[V]
              case BsonType.INT64 if clazz == classOf[Long] || clazz == classOf[java.lang.Long] =>
                readLong(reader).asInstanceOf[V]
              case BsonType.DOUBLE if clazz == classOf[Double] || clazz == classOf[java.lang.Double] =>
                readDouble(reader).asInstanceOf[V]
              case BsonType.BOOLEAN if clazz == classOf[Boolean] || clazz == classOf[java.lang.Boolean] =>
                readBoolean(reader).asInstanceOf[V]
              case BsonType.STRING if clazz == classOf[String] =>
                readString(reader).asInstanceOf[V]
              case BsonType.INT32 if clazz == classOf[Byte] || clazz == classOf[java.lang.Byte] =>
                readByte(reader).asInstanceOf[V]
              case BsonType.INT32 if clazz == classOf[Short] || clazz == classOf[java.lang.Short] =>
                readShort(reader).asInstanceOf[V]
              case BsonType.INT32 if clazz == classOf[Char] || clazz == classOf[java.lang.Character] =>
                readChar(reader).asInstanceOf[V]
              case BsonType.DOUBLE if clazz == classOf[Float] || clazz == classOf[java.lang.Float] =>
                readFloat(reader).asInstanceOf[V]

              // UUID handling
              case BsonType.STRING if clazz == classOf[UUID] =>
                val stringValue = readString(reader)
                try UUID.fromString(stringValue).asInstanceOf[V]
                catch
                  case _: IllegalArgumentException =>
                    throw new IllegalArgumentException(s"Invalid UUID string format: $stringValue")

              // Fallback to codec lookup for complex types
              case _ =>
                val effectiveClass = primitiveToBoxed.getOrElse(clazz, clazz).asInstanceOf[Class[V]]
                val codec = getCodec(effectiveClass)
                codec.decode(reader, decoderContext)

        /** F-03 (ADR-003, reader milestone): an `Option` element or map value. BSON `null` is `None` and never reaches a codec; any other
          * value is decoded as the inner type by the usual path and wrapped. `Option(...)`, not `Some(...)`: a custom codec that returns
          * JVM null gives `None`, as it does for a product-level `Option` field. Errors of the inner decoder propagate; nothing becomes
          * `None` by catching. `Option[Option[T]]` cannot be told apart from `Option[T]` in BSON, so a non-null value is rejected (N-1).
          */
        private def readOptionalElement(reader: BsonReader, decoderContext: DecoderContext, typeArgs: List[Class[?]]): Option[Any] =
          if reader.getCurrentBsonType == BsonType.NULL then
            reader.readNull()
            None
          else if typeArgs.isEmpty then
            throw new BsonInvalidOperationException("Invalid BSON format for an Option element: no element type information available.")
          else if typeArgs.head eq classOf[Option[?]] then
            throw new BsonInvalidOperationException(
              "Option[Option[T]] is not supported as a collection element or map value: BSON null cannot distinguish None from Some(None), " +
                "so only null can be decoded. Found: " + reader.getCurrentBsonType
            )
          else Option(readValue(reader, decoderContext, typeArgs.head, typeArgs.tail))

        /** Reads an array from the BSON reader and converts it to the proper collection type. */
        private def readArray[V](
            reader: BsonReader,
            decoderContext: DecoderContext,
            clazz: Class[V],
            typeArgs: List[Class[?]]
        ): V =
          if typeArgs.isEmpty then
            throw new BsonInvalidOperationException(
              s"Invalid BSON format for '${clazz.getSimpleName}'. Found an array but no type information available."
            )
          reader.readStartArray()
          val elements = mutable.ListBuffer.empty[Any]
          while reader.readBsonType != BsonType.END_OF_DOCUMENT do
            elements.append(readValue(reader, decoderContext, typeArgs.head, typeArgs.tail))
          reader.readEndArray()
          // F-11 (ADR-004 option A): a field declared as the IndexedSeq interface itself (scala.IndexedSeq = immutable.IndexedSeq, or
          // collection.IndexedSeq) is built as a Vector, which conforms to both. Exact class match on purpose: concrete or mutable
          // IndexedSeq kinds (ArraySeq, ArrayBuffer, mutable.IndexedSeq) stay unsupported and keep failing as before.
          val result =
            if classOf[Set[?]].isAssignableFrom(clazz) then elements.toSet
            else if classOf[Vector[?]].isAssignableFrom(clazz) then elements.toVector
            else if (clazz eq classOf[scala.collection.immutable.IndexedSeq[?]]) || (clazz eq classOf[scala.collection.IndexedSeq[?]]) then
              elements.toVector
            else elements.toList
          result.asInstanceOf[V]
        end readArray

        /** Reads a document from the BSON reader and returns either a decoded object or a Map.
          *
          * A product (case class or sealed type), or a type without type arguments, is decoded by its own codec, which owns its field
          * metadata. Any other document reaching this branch is read as a `Map[String, V]`, whose `typeArgs` are V's flattened type: every
          * entry is read as V, whatever its key. The key is data, so it must never be looked up in the enclosing model's field table (F-04:
          * a key equal to a sibling field's name used to select that field's type).
          */
        private def readDocument[V](
            reader: BsonReader,
            decoderContext: DecoderContext,
            clazz: Class[V],
            typeArgs: List[Class[?]]
        ): V =
          if classToCaseClassMap.getOrElse(clazz, false) || typeArgs.isEmpty then getCodec(clazz).decode(reader, decoderContext)
          else
            val valueClass = typeArgs.head
            val valueTypeArgs = typeArgs.tail
            val docFields = mutable.Map.empty[String, Any]
            reader.readStartDocument()
            while reader.readBsonType != BsonType.END_OF_DOCUMENT do
              val name = reader.readName
              docFields += (name -> readValue(reader, decoderContext, valueClass, valueTypeArgs))
            end while
            reader.readEndDocument()
            docFields.toMap.asInstanceOf[V]

        override def getEncoderClass: Class[T] = encoderClass
    }
  end generateCodecImpl
end CaseClassCodecGenerator
