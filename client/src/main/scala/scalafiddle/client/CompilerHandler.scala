package scalafiddle.client

import autowire._
import diode._
import diode.data.{Empty, Failed, Pending, Pot, Ready}
import org.scalajs.dom
import org.scalajs.dom.ext.Ajax
import upickle.default._

import scala.scalajs.js
import scala.scalajs.niocharset.StandardCharsets
import scala.concurrent.ExecutionContext.Implicits.global
import scalafiddle.shared.{Api, FiddleVersions}

sealed trait SJSOptimization {
  def flag: String
}

case object FastOpt extends SJSOptimization {
  val flag = "fast"
}

case object FullOpt extends SJSOptimization {
  val flag = "full"
}

case class CompileFiddle(source: String, optimization: SJSOptimization) extends Action

case class AutoCompleteFiddle(source: String, row: Int, col: Int, callback: (Seq[(String, String)]) => Unit) extends Action

case class CompilerResult(result: Either[Seq[EditorAnnotation], String], log: String) extends Action

case class ServerError(message: String) extends Action

case object LoadUserFiddles extends Action

case class UserFiddlesUpdated(fiddles: Pot[Seq[FiddleVersions]]) extends Action

/** Opens the tab with the programs in the account, or the one with the programs in this browser. */
case class ShowUserFiddles(account: Boolean) extends Action

case object ClearLocalFiddles extends Action

case object CloseUserFiddles extends Action

object CompilerHandler {

  /** Milliseconds. The compiler server answers within 30 s, also when it has to give up. */
  val Timeout = 40000

  /** What to tell the user when a compilation gives no result. Status 0 is no answer at all. */
  def explain(status: Int, text: String, waited: Long): String = status match {
    case 0 if waited >= Timeout => Messages("ui.error.timeout", Timeout / 1000)
    case 0                      => Messages("ui.error.noContact")
    // 400: from the compiler server, such as all compilers being busy. 429: too many requests
    case 400 | 429 if text.nonEmpty => text
    case _                          => Messages("ui.error.server", status)
  }
}

class CompilerHandler[M](modelRW: ModelRW[M, OutputData], loggedIn: ModelR[M, Boolean]) extends ActionHandler(modelRW) {

  case class CompilationResponse(jsCode: Option[String], annotations: Seq[EditorAnnotation], log: String)

  case class CompletionResponse(completions: List[(String, String)])

  override def handle = {
    case AutoCompleteFiddle(source, row, col, callback) =>
      val effect = {
        val intOffset = col + source
          .split("\n")
          .take(row)
          .map(_.length + 1)
          .sum
        // call the ScalaFiddle compiler to perform completion
        Ajax
          .post(
            url = s"${ScalaFiddleConfig.compilerURL}/complete?offset=$intOffset",
            data = source
          )
          .map { request =>
            val results = read[CompletionResponse](request.responseText)
//            println(s"Completion results: $results")
            callback(results.completions)
            NoAction
          }
      }
      effectOnly(Effect(effect))

    case CompileFiddle(source, optimization) =>
      val startTime = System.currentTimeMillis()
      def compilationTime = (System.currentTimeMillis() - startTime) / 1000.0
      val effect = Ajax
        .post(
          url = s"${ScalaFiddleConfig.compilerURL}/compile?opt=${optimization.flag}",
          data = source,
          timeout = CompilerHandler.Timeout
        )
        .map { request =>
          read[CompilationResponse](request.responseText) match {
            case CompilationResponse(Some(jsCode), _, log) =>
              println(f"Compilation (success) took: $compilationTime%.2f seconds")
              CompilerResult(Right(jsCode), log)
            case CompilationResponse(None, annotations, log) =>
              println(f"Compilation (error) took: $compilationTime%.2f seconds")
              CompilerResult(Left(annotations), log)
          }
        } recover {
        case e: dom.ext.AjaxException =>
          ServerError(CompilerHandler.explain(e.xhr.status, e.xhr.responseText, System.currentTimeMillis() - startTime))
        case e: Throwable =>
          ServerError(s"Unknown error while compiling")
      }
      updated(CompilerData(CompilerStatus.Compiling, None, Nil, None, ""), Effect(effect))

    case CompilerResult(Right(jsCode), log) =>
      updated(CompilerData(CompilerStatus.Compiled, Some(jsCode), Nil, None, log))

    case CompilerResult(Left(annotations), log) =>
      updated(CompilerData(CompilerStatus.Error, None, annotations, None, log))

    case ServerError(message) =>
      updated(CompilerData(CompilerStatus.Error, None, Nil, Some(message), ""))

    case LoadUserFiddles =>
      if (loggedIn()) {
        val load = AjaxClient[Api].listFiddles().call().map(fiddles => UserFiddlesUpdated(Ready(fiddles))).recover {
          case e: Throwable => UserFiddlesUpdated(Failed(e))
        }
        updated(UserFiddleData(LocalFiddles.list(), Pending(), showAccount = true, beforeList), Effect(load))
      } else
        updated(UserFiddleData(LocalFiddles.list(), Empty, showAccount = false, beforeList))

    // the answer may come when the list is already closed
    case UserFiddlesUpdated(fiddles) =>
      updateList(_.copy(account = fiddles))

    case ShowUserFiddles(account) =>
      updateList(_.copy(showAccount = account))

    case ClearLocalFiddles =>
      LocalFiddles.clear()
      updateList(_.copy(local = LocalFiddles.list()))

    // a program that was compiled runs again, without being compiled again
    case CloseUserFiddles =>
      updated(beforeList)

    case ShowHelp(url) =>
      updated(ScalaFiddleHelp(url))
  }

  private def updateList(change: UserFiddleData => UserFiddleData): ActionResult[M] = value match {
    case list: UserFiddleData => updated(change(list))
    case _                    => noChange
  }

  private def beforeList: OutputData = value match {
    case list: UserFiddleData => list.before
    case other                => other
  }

  def encodeSource(source: String): String = {
    import com.github.marklister.base64.Base64._
    import js.JSConverters._
    implicit def scheme: B64Scheme = base64Url
    val fullSource                 = source.getBytes(StandardCharsets.UTF_8)
    val compressedBuffer           = new Gzip(fullSource.toJSArray).compress()
    val compressedSource           = new Array[Byte](compressedBuffer.length)
    var i                          = 0
    while (i < compressedBuffer.length) {
      compressedSource(i) = compressedBuffer.get(i).toByte
      i += 1
    }
    Encoder(compressedSource).toBase64
  }
}
