package io.github.mbannour.mongo.codecs.regression

import scala.reflect.ClassTag
import scala.util.control.NonFatal

import org.scalatest.Assertions
import org.scalatest.exceptions.TestPendingException

/** Keeps confirmed defects visible without letting them fail the build, and without hiding anything else.
  *
  * `knownDefect` runs the assertion of the behavior the library should have, and then:
  *
  *   - if it fails in the way recorded for the finding (`reproduces` returns true), the test is reported as **pending** — visible in every
  *     run's summary, never silently skipped;
  *   - if it fails in any other way, the failure is rethrown and the test **fails**: a different defect, or an infrastructure problem, is
  *     never absorbed by the marker;
  *   - if it passes, the test **fails** with a message saying the finding no longer reproduces, so the marker cannot outlive the fix.
  *
  * ScalaTest's own `pendingUntilFixed` covers the first and third cases but treats every exception as the expected one, which is why it is
  * not used here.
  *
  * The finding identifiers are those of `docs/architecture/TECHNICAL_AUDIT.md`; the status of every marker is listed in
  * `docs/architecture/BSON_TEST_COVERAGE_MATRIX.md`.
  */
trait KnownDefects:
  self: Assertions =>

  protected def knownDefect(findingId: String, reproduces: Throwable => Boolean)(body: => Any): Unit =
    val failure: Option[Throwable] =
      try
        body
        None
      catch
        case pendingAlready: TestPendingException => throw pendingAlready
        case NonFatal(e)                          => Some(e)

    failure match
      case None =>
        fail(
          s"$findingId no longer reproduces: the assertion now passes. Replace knownDefect with the plain assertion and update " +
            "docs/architecture/BSON_TEST_COVERAGE_MATRIX.md."
        )
      case Some(e) if reproduces(e) => pending
      case Some(e)                  => throw e
    end match
  end knownDefect

  /** The failure is an instance of `E` (or has one in its cause chain) whose message contains every fragment. */
  protected def failsWith[E <: Throwable: ClassTag](fragments: String*): Throwable => Boolean =
    val expected = summon[ClassTag[E]].runtimeClass
    def chain(t: Throwable): List[Throwable] = if t == null then Nil else t :: (if t.getCause eq t then Nil else chain(t.getCause))
    t => chain(t).exists(c => expected.isInstance(c) && fragments.forall(f => String.valueOf(c.getMessage).contains(f)))
end KnownDefects
