package scalafiddle.server

/**
  * Borrowed from https://github.com/lihaoyi/Ammonite/blob/master/amm/repl/src/main/scala/ammonite/repl/Highlighter.scala
  */
import fastparse._

import scala.annotation.tailrec
import scalaparse.Scala._

object Highlighter {
  sealed trait HighlightCode

  case object Normal  extends HighlightCode
  case object Comment extends HighlightCode
  case object Type    extends HighlightCode
  case object LString extends HighlightCode
  case object Literal extends HighlightCode
  case object Keyword extends HighlightCode
  case object Reset   extends HighlightCode

  private val alphaKeywords =
    ("abstract case catch class def do else extends false final finally for forSome if implicit import lazy macro match new null " +
      "object override package private protected return sealed super this throw trait true try type val var while with yield _")
      .split(" ")
      .toSet

  object BackTicked {
    private[this] val regex = "`([^`]+)`".r
    def unapplySeq(s: Any): Option[List[String]] = {
      regex.unapplySeq(s.toString)
    }
  }

  def defaultHighlightIndices(buffer: Array[Char]): Vector[HighlightLine] =
    highlightIndices(
      CompilationUnit(_),
      buffer, {
        case "Operator" | "SymbolicKeywords"                  => Keyword
        case "Interp"                                         => Reset
        case "Comment"                                        => Comment
        case "String"                                         => LString
        case "ExprLiteral"                                    => Literal
        case "TypeId"                                         => Type
        case BackTicked(body) if alphaKeywords.contains(body) => Keyword
      },
      Reset
    )

  type HighlightLine = Vector[(String, HighlightCode)]
  def highlightIndices(parser: P[_] => P[_],
                       buffer: Array[Char],
                       ruleColors: PartialFunction[String, HighlightCode],
                       endColor: HighlightCode): Vector[HighlightLine] = {
    val indices = collection.mutable.Buffer[(Int, HighlightCode)]((0, endColor))
    var started = List.empty[(Int, HighlightCode)]
    val input   = buffer.mkString
    parse(
      input,
      parser(_),
      instrument = new fastparse.internal.Instrument {
        def beforeParse(rule: String, idx: Int): Unit =
          for (color <- ruleColors.lift(rule)) {
            started ::= ((indices.length, indices.last._2))
            indices += ((idx, color))
          }

        def afterParse(rule: String, end: Int, success: Boolean): Unit =
          if (ruleColors.isDefinedAt(rule)) {
            val (startIndex, closeColor) = started.head
            started = started.tail
            if (success) {
              val idx  = indices(startIndex)._1
              val prev = indices(startIndex - 1)._1
              if (idx < prev && end <= prev) indices.remove(startIndex, indices.length - startIndex)
              while (idx < indices.last._1 && end <= indices.last._1) indices.remove(indices.length - 1)
              indices += ((end, closeColor))
            } else {
              // failed, or parsed nothing. Discard all progress
              indices.remove(startIndex, indices.length - startIndex)
            }
          }
      }
    )
    // Make sure there's an index right at the start and right at the end! This
    // resets the colors at the snippet's end so they don't bleed into later output
    indices += ((999999999, endColor))
    // create spans
    val spans = indices.toVector
      .sliding(2)
      .map {
        case Seq((i0, Reset), (i1, c1)) =>
          (new String(buffer.slice(i0, i1)), Normal)
        case Seq((i0, c0), (i1, Reset)) =>
          (new String(buffer.slice(i0, i1)), c0)
        case Seq((i0, c0), (i1, _)) =>
          (new String(buffer.slice(i0, i1)), c0)
      }
      .filter(_._1.nonEmpty)
      .toVector
    // split lines
    val (sourceLines, lastLine) =
      spans.foldLeft((Vector.empty[HighlightLine], Vector.empty[(String, HighlightCode)])) {
        case ((lines, line), (str, code)) =>
          if (str.contains('\n')) {
            @tailrec def splitLine(lines: Vector[HighlightLine] = lines, line: HighlightLine = line, str: String = str)
              : (Vector[HighlightLine], HighlightLine) = {
              if (str.isEmpty) {
                (lines, line)
              } else if (str.contains('\n')) {
                val pre = str.substring(0, str.indexOf('\n'))
                val rem = str.substring(str.indexOf('\n') + 1)
                splitLine(lines :+ (line :+ ((pre, code))), Vector.empty, rem)
              } else {
                (lines, line :+ ((str, code)))
              }
            }
            splitLine()
          } else {
            (lines, line :+ ((str, code)))
          }
      }

    sourceLines :+ lastLine
  }
}
