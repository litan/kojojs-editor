package scalafiddle.client.component

import japgolly.scalajs.react._
import org.scalajs.dom

import scala.scalajs.js
import scala.util.Try
import scalafiddle.client.ScalaFiddleConfig

/** What the site wants to tell all visitors (`scalafiddle.notice`). A visitor who has closed it sees it again only when the text is changed. */
object SiteNotice {
  private val StorageKey = "kojo.closedNotice"

  private def text = ScalaFiddleConfig.notice

  // without localStorage it comes back at every visit
  private def isClosed: Boolean = Try(dom.window.localStorage.getItem(StorageKey) == text).getOrElse(false)

  private def close(): Unit = {
    Try(dom.window.localStorage.setItem(StorageKey, text))
    // the editor gets more room when the notice has gone
    js.timers.setTimeout(50)(dom.window.dispatchEvent(new dom.Event("resize")))
  }

  private val component = ScalaComponent
    .builder[Unit]("SiteNotice")
    .initialState(text.nonEmpty && !isClosed)
    .render { $ =>
      import japgolly.scalajs.react.vdom.all._

      if ($.state)
        div(cls := "site-notice", role := "status")(
          p(text),
          div(cls := "ui basic button", onClick --> (Callback(close()) >> $.setState(false)))("OK")
        )
      else div(display.none)
    }
    .build

  def apply() = component()
}
