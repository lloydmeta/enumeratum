package enumeratum.values

import java.io.File
import java.nio.file.{Files, Path}

import dotty.tools.dotc.Driver
import dotty.tools.dotc.reporting.StoreReporter

import org.scalatest.funspec.AnyFunSpec
import org.scalatest.matchers.should.Matchers

/** Compiles value enums in-process, with and without `-Yretain-trees`.
  *
  * The macro must not depend on compiler internals to read that setting (see
  * https://github.com/lloydmeta/enumeratum/issues/477); it relies on whether the definition trees
  * of the entries are available instead.
  */
final class ValueEnumRetainTreesSpec extends AnyFunSpec with Matchers {

  private val baseClasspath: Seq[File] =
    enumeratum.BuildInfo.macrosJVMClassesDir +: enumeratum.BuildInfo.coreJVMClasspath

  private def compile(
      source: String,
      extraClasspath: Seq[Path] = Seq.empty,
      retainTrees: Boolean
  ): (Path, List[String]) = {
    val dir = Files.createTempDirectory("enumeratum-retain-trees")
    val src = dir.resolve("Source.scala")
    val out = Files.createDirectories(dir.resolve("classes"))

    Files.writeString(src, source)

    val classpath =
      (extraClasspath.map(_.toFile) ++ baseClasspath)
        .map(_.getAbsolutePath)
        .mkString(File.pathSeparator)
    val options = Seq("-classpath", classpath, "-d", out.toString) ++
      (if (retainTrees) Seq("-Yretain-trees") else Seq.empty)

    val reporter = new StoreReporter(null)
    new Driver().process((options :+ src.toString).toArray, reporter)

    out -> reporter.allErrors.map(_.message)
  }

  private val entries = """
package retaintrees

import enumeratum.values._

sealed abstract class Level(val value: Int) extends IntEnumEntry

object Level {
  case object Low  extends Level(1)
  case object High extends Level(2)
}
"""

  private val enumFromPreviousRun = """
package retaintrees

import enumeratum.values._

object LevelEnum extends IntEnum[Level] {
  val values = findValues
}
"""

  private val sameRunEnum = """
package retaintrees

import enumeratum.values._

sealed abstract class Color(val value: String) extends StringEnumEntry

object Color extends StringEnum[Color] {
  case object Red  extends Color("red")
  case object Blue extends Color("blue")

  val values = findValues
}
"""

  private def retainTreesHint(entry: String): String =
    s"""Cannot read the value of $entry: its definition tree is not available.
       |Option -Yretain-trees must be set in scalacOptions.
       |In SBT settings:
       |
       |  scalacOptions += "-Yretain-trees"
       |""".stripMargin

  describe("ValueEnum findValues") {

    it("should compile entries from the same run with -Yretain-trees") {
      val (_, errors) = compile(sameRunEnum, retainTrees = true)

      errors shouldBe empty
    }

    it("should compile entries from a previous run with -Yretain-trees") {
      val (entriesOut, entriesErrors) = compile(entries, retainTrees = false)
      entriesErrors shouldBe empty

      val (_, errors) = compile(enumFromPreviousRun, Seq(entriesOut), retainTrees = true)

      errors shouldBe empty
    }

    it("should report the -Yretain-trees hint for entries from the same run without it") {
      val (_, errors) = compile(sameRunEnum, retainTrees = false)

      errors shouldBe List(retainTreesHint("retaintrees.Color.Red"))
    }

    it("should report the -Yretain-trees hint for entries from a previous run without it") {
      val (entriesOut, entriesErrors) = compile(entries, retainTrees = false)
      entriesErrors shouldBe empty

      val (_, errors) = compile(enumFromPreviousRun, Seq(entriesOut), retainTrees = false)

      errors shouldBe List(retainTreesHint("retaintrees.Level.Low"))
    }

    it("should still fail to check a non-literal value with -Yretain-trees") {
      val (_, errors) = compile(
        """
package retaintrees

import enumeratum.values._

sealed abstract class Size(val value: Int) extends IntEnumEntry

object Size extends IntEnum[Size] {
  case object Small extends Size(1 + 1)

  val values = findValues
}
""",
        retainTrees = true
      )

      errors shouldBe List(
        "Fails to check value entry retaintrees.Size.Small for enum retaintrees.Size"
      )
    }
  }
}
