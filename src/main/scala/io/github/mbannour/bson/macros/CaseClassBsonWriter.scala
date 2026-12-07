package io.github.mbannour.bson.macros

import scala.annotation.unused
import scala.quoted.*
import scala.reflect.ClassTag

import org.bson.BsonWriter
import org.bson.codecs.EncoderContext
import org.bson.codecs.configuration.CodecRegistry

object CaseClassBsonWriter:

  private[mbannour] inline def writeCaseClassData[T](
      className: String,
      writer: BsonWriter,
      value: T,
      encoderContext: EncoderContext,
      encodeNone: Boolean,
      registry: CodecRegistry
  ): Unit =
    ${ writeCaseClassDataImpl[T]('className, 'writer, 'value, 'encoderContext, 'encodeNone, 'registry) }

  private[mbannour] def writeCaseClassDataImpl[T: Type](
      @unused className: Expr[String],
      writer: Expr[BsonWriter],
      value: Expr[T],
      encoderContext: Expr[EncoderContext],
      encodeNone: Expr[Boolean],
      registry: Expr[CodecRegistry]
  )(using Quotes): Expr[Unit] =
    import quotes.reflect.*

    val tpe = TypeRepr.of[T]
    val typeSymbol = tpe.typeSymbol

    if !typeSymbol.flags.is(Flags.Case) then report.errorAndAbort(s"${typeSymbol.name} is not a case class.")

    val writableFields = typeSymbol.caseFields.filterNot(field => AnnotationName.isIgnored[T](field.name))

    val fieldWrites = writableFields.map { field =>

      val res = AnnotationName.findAnnotationValue[T](Expr(field.name))

      val fieldName: Expr[String] = res match
        case '{ Some($annotationValue: String) } => annotationValue
        case '{ None }                           => Expr(field.name)

      val fieldValueExpr = Select(value.asTerm, field).asExpr

      field.tree.asInstanceOf[ValDef].tpt.tpe.asType match
        case '[String] =>
          '{
            $writer.writeString(${ fieldName }, $fieldValueExpr.asInstanceOf[String])
          }
        case '[Int] =>
          '{ $writer.writeInt32(${ fieldName }, $fieldValueExpr.asInstanceOf[Int]) }
        case '[Double] =>
          '{ $writer.writeDouble(${ fieldName }, $fieldValueExpr.asInstanceOf[Double]) }
        case '[Float] =>
          '{ $writer.writeDouble(${ fieldName }, $fieldValueExpr.asInstanceOf[Float].toDouble) }
        case '[Boolean] =>
          '{ $writer.writeBoolean(${ fieldName }, $fieldValueExpr.asInstanceOf[Boolean]) }
        case '[Long] =>
          '{ $writer.writeInt64(${ fieldName }, $fieldValueExpr.asInstanceOf[Long]) }
        case '[Byte] =>
          '{ $writer.writeInt32(${ fieldName }, $fieldValueExpr.asInstanceOf[Byte].toInt) }
        case '[Short] =>
          '{ $writer.writeInt32(${ fieldName }, $fieldValueExpr.asInstanceOf[Short].toInt) }
        case '[Char] =>
          '{ $writer.writeInt32(${ fieldName }, $fieldValueExpr.asInstanceOf[Char].toInt) }
        case '[java.util.UUID] =>
          '{ $writer.writeString(${ fieldName }, $fieldValueExpr.asInstanceOf[java.util.UUID].toString) }
        case '[Option[t]] =>
          '{
            $fieldValueExpr.asInstanceOf[Option[t]] match
              case Some(innerValue) =>
                $writer.writeName(${ fieldName })
                ${ writeOptionField(Type.of[t], 'innerValue, writer, encoderContext, encodeNone, registry) }
              case None =>
                if $encodeNone then $writer.writeNull(${ fieldName })
          }
        // F-01 for `Map[String, Float]` values and `Float` collection elements; see writeFloatMapField.
        case '[Map[String, t]] if TypeRepr.of[t] =:= TypeRepr.of[Float] =>
          writeFloatMapField(fieldName, fieldValueExpr, writer, encoderContext, registry)
        case '[Iterable[t]] if TypeRepr.of[t] =:= TypeRepr.of[Float] =>
          writeFloatIterableField(fieldName, fieldValueExpr, writer, encoderContext, registry)
        case '[Map[String, t]] =>
          '{
            $writer.writeStartDocument(${ fieldName })
            $fieldValueExpr.asInstanceOf[Map[String, t]].foreach { case (key, value) =>
              $writer.writeName(key)
              ${
                writeOptionField(Type.of[t], 'value, writer, encoderContext, encodeNone, registry)
              }
            }
            $writer.writeEndDocument()
          }
        case '[Iterable[t]] =>
          '{
            $writer.writeStartArray(${ fieldName })
            $fieldValueExpr.asInstanceOf[Iterable[t]].foreach { item =>
              ${
                writeOptionField(Type.of[t], 'item, writer, encoderContext, encodeNone, registry)
              }
            }
            $writer.writeEndArray()
          }
        case nestedType =>
          val nestedTypeRepr = nestedType match
            case t: scala.quoted.Type[?] =>
              val convertedTypeRepr = TypeRepr.of(using t)
              convertedTypeRepr
            case _ =>
              report.errorAndAbort("nestedType is not a scala.quoted.Type")

          // Check if this is a sealed type (trait, class, or abstract class) at compile time
          val isSealed = nestedTypeRepr.typeSymbol.flags.is(Flags.Sealed)

          nestedTypeRepr.asType match
            case '[nt] =>
              if isSealed then
                // For sealed traits, use the declared type's codec (which handles discriminators)
                '{
                  val fieldValue = $fieldValueExpr.asInstanceOf[nt]
                  val declaredClass = ${
                    Expr.summon[ClassTag[nt]] match
                      case Some(ct) => '{ $ct.runtimeClass.asInstanceOf[Class[nt]] }
                      case None     => report.errorAndAbort(s"Cannot summon ClassTag for sealed trait")
                  }
                  try
                    val codec = $registry.get(declaredClass)
                    $writer.writeName(${ fieldName })
                    codec.encode($writer, fieldValue, $encoderContext)
                  catch
                    case e: org.bson.codecs.configuration.CodecConfigurationException =>
                      throw new IllegalArgumentException(s"No codec found for sealed trait: " + declaredClass.getName, e)
                }
              else
                // For non-sealed types, use the runtime class (allows for polymorphism via subclassing)
                '{
                  val fieldValue = $fieldValueExpr.asInstanceOf[nt]
                  val actualClass = fieldValue.getClass.asInstanceOf[Class[nt]]
                  try
                    val codec = $registry.get(actualClass)
                    $writer.writeName(${ fieldName })
                    codec.encode($writer, fieldValue, $encoderContext)
                  catch
                    case e: org.bson.codecs.configuration.CodecConfigurationException =>
                      throw new IllegalArgumentException(s"No codec found for type: " + actualClass.getName, e)
                }
          end match
      end match
    }

    Expr.block(fieldWrites.toList, '{ () })
  end writeCaseClassDataImpl

  // F-01 for `Map[String, Float]` values and `Float` collection elements. Same decision as the Float case of writeOptionField (see
  // there), taken once per field write, at the first element, instead of once per element: a provider sweep of the driver's default
  // registry costs hundreds of nanoseconds (TASK-008, R-B). Nothing is remembered between writes. An empty map or collection looks
  // nothing up, and a failing lookup fails at the first element, both as in v1.0.1.
  //
  // These two helpers run at macro expansion time only and return the same quoted code that writeCaseClassDataImpl used to build
  // inline (TASK-011): they exist to keep writeCaseClassDataImpl below the coverage instrumenter's method size limit. Generated code
  // does not call them.
  private def writeFloatMapField(
      fieldName: Expr[String],
      fieldValueExpr: Expr[Any],
      writer: Expr[BsonWriter],
      encoderContext: Expr[EncoderContext],
      registry: Expr[CodecRegistry]
  )(using Quotes): Expr[Unit] =
    '{
      $writer.writeStartDocument(${ fieldName })
      val entries = $fieldValueExpr.asInstanceOf[Map[String, Float]].iterator
      var resolved = false
      var floatCodec: org.bson.codecs.Codec[Float] = null
      while entries.hasNext do
        val (key, element) = entries.next()
        $writer.writeName(key)
        try
          if !resolved then
            if $registry.get(classOf[Float], $registry) != null then floatCodec = $registry.get(classOf[Float])
            resolved = true
          if floatCodec == null then $writer.writeDouble(element.toDouble)
          else floatCodec.encode($writer, element, $encoderContext)
        catch
          case e: org.bson.codecs.configuration.CodecConfigurationException =>
            throw new IllegalArgumentException(s"No codec found for type: " + classOf[Float].getName, e)
        end try
      end while
      $writer.writeEndDocument()
    }

  private def writeFloatIterableField(
      fieldName: Expr[String],
      fieldValueExpr: Expr[Any],
      writer: Expr[BsonWriter],
      encoderContext: Expr[EncoderContext],
      registry: Expr[CodecRegistry]
  )(using Quotes): Expr[Unit] =
    '{
      $writer.writeStartArray(${ fieldName })
      val items = $fieldValueExpr.asInstanceOf[Iterable[Float]].iterator
      var resolved = false
      var floatCodec: org.bson.codecs.Codec[Float] = null
      while items.hasNext do
        val element = items.next()
        try
          if !resolved then
            if $registry.get(classOf[Float], $registry) != null then floatCodec = $registry.get(classOf[Float])
            resolved = true
          if floatCodec == null then $writer.writeDouble(element.toDouble)
          else floatCodec.encode($writer, element, $encoderContext)
        catch
          case e: org.bson.codecs.configuration.CodecConfigurationException =>
            throw new IllegalArgumentException(s"No codec found for type: " + classOf[Float].getName, e)
        end try
      end while
      $writer.writeEndArray()
    }

  def writeOptionField[T: Type](
      @unused fieldType: Type[T],
      value: Expr[Any],
      writer: Expr[BsonWriter],
      encoderContext: Expr[EncoderContext],
      @unused encodeNone: Expr[Boolean],
      registry: Expr[CodecRegistry]
  )(using
      Quotes
  ): Expr[Unit] =
    import quotes.reflect.*

    def getClassForType[T: Type](using Quotes): Expr[Class[T]] =
      Expr.summon[ClassTag[T]] match
        case Some(classTagExpr) => '{ $classTagExpr.runtimeClass.asInstanceOf[Class[T]] }
        case None               => report.errorAndAbort(s"Could not find ClassTag for type: ${Type.show[T]}")

    TypeRepr.of[T] match
      case t if t =:= TypeRepr.of[String] =>
        '{ $writer.writeString($value.asInstanceOf[String]) }
      case t if t =:= TypeRepr.of[Int] =>
        '{ $writer.writeInt32($value.asInstanceOf[Int]) }
      case t if t =:= TypeRepr.of[Double] =>
        '{ $writer.writeDouble($value.asInstanceOf[Double]) }
      case t if t =:= TypeRepr.of[Float] =>
        // F-01: no driver registry has a codec for the primitive `float` class (the driver's FloatCodec is keyed by java.lang.Float), so
        // when the registry has none the value is written as a direct Float field is, by binary widening to a BSON double. If the
        // application registered a codec for `float`, v1.0.1 wrote these positions through it (the generic branch below); that path,
        // its lookup and its error handling are kept unchanged (TASK-006).
        //
        // Absence is established through the CodecProvider contract, `get(clazz, registry)` returning null, never from an exception:
        // `get(clazz)` reports a missing codec and a failing provider with the same CodecConfigurationException, so treating that
        // exception as absence would turn a configuration error into a silently written double (TASK-008, R-A). The answer is not
        // remembered, as the driver's own registry does not remember absence (TASK-008, R-B). Only public driver methods are called, so
        // code generated here references no library-internal symbol. The decision is taken before anything is written.
        '{
          try
            if $registry.get(classOf[Float], $registry) == null then $writer.writeDouble($value.asInstanceOf[Float].toDouble)
            else $registry.get(classOf[Float]).encode($writer, $value.asInstanceOf[Float], $encoderContext)
          catch
            case e: org.bson.codecs.configuration.CodecConfigurationException =>
              throw new IllegalArgumentException(s"No codec found for type: " + classOf[Float].getName, e)
        }
      case t if t =:= TypeRepr.of[Boolean] =>
        '{ $writer.writeBoolean($value.asInstanceOf[Boolean]) }
      case t if t =:= TypeRepr.of[Long] =>
        '{ $writer.writeInt64($value.asInstanceOf[Long]) }
      case t if t =:= TypeRepr.of[Byte] =>
        '{ $writer.writeInt32($value.asInstanceOf[Byte].toInt) }
      case t if t =:= TypeRepr.of[Short] =>
        '{ $writer.writeInt32($value.asInstanceOf[Short].toInt) }
      case t if t =:= TypeRepr.of[Char] =>
        '{ $writer.writeInt32($value.asInstanceOf[Char].toInt) }
      case t =>
        // Check if this is a sealed trait at compile time
        val isSealed = t.typeSymbol.flags.is(Flags.Sealed) &&
          (t.typeSymbol.flags.is(Flags.Trait) ||
            t.typeSymbol.flags.is(Flags.Abstract))

        t.asType match
          case '[nt] =>
            if isSealed then
              // For sealed traits, use the declared type's codec
              '{
                val clazz = ${ getClassForType[nt] }
                try
                  val codec = $registry.get(clazz)
                  codec.encode($writer, $value.asInstanceOf[nt], $encoderContext)
                catch
                  case e: org.bson.codecs.configuration.CodecConfigurationException =>
                    throw new IllegalArgumentException(s"No codec found for sealed trait: " + clazz.getName, e)
              }
            else
              // For non-sealed types, use the declared class
              '{
                val clazz = ${ getClassForType[nt] }
                try
                  val codec = $registry.get(clazz)
                  codec.encode($writer, $value.asInstanceOf[nt], $encoderContext)
                catch
                  case e: org.bson.codecs.configuration.CodecConfigurationException =>
                    throw new IllegalArgumentException(s"No codec found for type: " + clazz.getName, e)
              }
        end match
    end match
  end writeOptionField
end CaseClassBsonWriter
