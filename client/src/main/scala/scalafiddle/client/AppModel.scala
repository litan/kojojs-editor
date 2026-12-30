package scalafiddle.client

import diode._
import diode.data.Pot

import scalafiddle.shared._

case class EditorAnnotation(row: Int, col: Int, text: Seq[String], tpe: String)

sealed trait CompilerStatus

object CompilerStatus {
  case object Result    extends CompilerStatus
  case object Compiling extends CompilerStatus
  case object Compiled  extends CompilerStatus
  case object Running   extends CompilerStatus
  case object Error     extends CompilerStatus
}

sealed trait OutputData

case class CompilerData(
    status: CompilerStatus,
    jsCode: Option[String],
    annotations: Seq[EditorAnnotation],
    errorMessage: Option[String],
    log: String
) extends OutputData

/**
  * @param local the list is from this browser, not from the user's account
  * @param before what the list covers, shown again when the list is closed
  */
case class UserFiddleData(
    fiddles: Seq[FiddleVersions],
    local: Boolean,
    before: OutputData
) extends OutputData

case class ScalaFiddleHelp(url: String) extends OutputData

case class LoginData(
    userInfo: Pot[UserInfo],
    loginProviders: Pot[Seq[LoginProvider]]
) {
  def isLoggedIn: Boolean = userInfo.exists(_.loggedIn)
}

case class AppModel(
    navLocation: Page,
    fiddleId: Option[FiddleId],
    fiddleData: FiddleData,
    outputData: OutputData,
    loginData: LoginData
)

case class NavigateTo(page: Page) extends Action

case class NavigateSilentTo(page: Page) extends Action
