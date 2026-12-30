package scalafiddle.client.component

import japgolly.scalajs.react._
import org.scalajs.dom

import scala.scalajs.js
import scalafiddle.client.{CompilerStatus, Messages}

/** Tells what is going on with the program. While the user waits it moves and counts the seconds. */
object CompileStatus {
  import japgolly.scalajs.react.vdom.all._

  /** After this many seconds the user is told that it is worth waiting. */
  val LongWait = 5

  /** @param since when the compilation started, in milliseconds */
  case class Props(status: CompilerStatus, since: Double)

  case class Backend($ : BackendScope[Props, Unit]) {
    var timer: js.UndefOr[js.timers.SetIntervalHandle] = js.undefined

    def render(props: Props): VdomElement = props.status match {
      case CompilerStatus.Compiling if !dom.window.navigator.onLine =>
        box("failed", Messages("ui.status.offline"))
      case CompilerStatus.Compiling =>
        val seconds = Integer.max(0, ((js.Date.now() - props.since) / 1000).toInt)
        box(
          "working",
          span(cls := "spinner"),
          Messages("ui.status.compiling") + " ",
          // not read out every second by screen readers
          span(aria.hidden := true, Messages("ui.status.seconds", seconds)),
          div(cls := "hint", Messages("ui.status.longWait")).when(seconds >= LongWait)
        )
      case CompilerStatus.Compiled | CompilerStatus.Running =>
        box("working", span(cls := "spinner"), Messages("ui.status.running"))
      case CompilerStatus.Error =>
        box("failed", Messages("ui.status.error"))
      case CompilerStatus.Result =>
        box("done", Messages("ui.status.result"))
    }

    private def box(kind: String, content: TagMod*) =
      div(cls := s"compile-status $kind", role := "status", content.toTagMod)

    def mounted: Callback = Callback {
      timer = js.timers.setInterval(500) {
        $.props.flatMap(p => $.forceUpdate.when_(p.status == CompilerStatus.Compiling)).runNow()
      }
    }

    def unmounted: Callback = Callback(timer.foreach(js.timers.clearInterval))
  }

  val component = ScalaComponent
    .builder[Props]("CompileStatus")
    .renderBackend[Backend]
    .componentDidMount(_.backend.mounted)
    .componentWillUnmount(_.backend.unmounted)
    .build

  def apply(status: CompilerStatus, since: Double) = component(Props(status, since))
}
