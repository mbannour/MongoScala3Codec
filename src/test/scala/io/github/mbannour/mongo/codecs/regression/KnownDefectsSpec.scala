package io.github.mbannour.mongo.codecs.regression

import org.scalatest.exceptions.{TestFailedException, TestPendingException}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** The `knownDefect` marker must neither hide unrelated failures nor outlive a fix. */
class KnownDefectsSpec extends AnyFlatSpec with Matchers with KnownDefects:

  private val boom = failsWith[IllegalStateException]("boom")

  "knownDefect" should "report the recorded failure as pending" in {
    a[TestPendingException] should be thrownBy knownDefect("F-00", boom)(throw new IllegalStateException("boom"))
  }

  it should "fail, naming the finding, when the assertion passes" in {
    val e = the[TestFailedException] thrownBy knownDefect("F-00", boom)(())
    e.getMessage should include("F-00 no longer reproduces")
  }

  it should "rethrow a failure of a different type" in {
    an[IllegalArgumentException] should be thrownBy knownDefect("F-00", boom)(throw new IllegalArgumentException("boom"))
  }

  it should "rethrow a failure of the recorded type with a different message" in {
    an[IllegalStateException] should be thrownBy knownDefect("F-00", boom)(throw new IllegalStateException("other"))
  }

  "failsWith" should "match a recorded failure found in the cause chain" in {
    boom(new RuntimeException("wrapper", new IllegalStateException("boom"))) shouldBe true
  }
end KnownDefectsSpec
