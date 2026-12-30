package scalafiddle.client.component

import diode.ModelR
import diode.data.Ready
import japgolly.scalajs.react.vdom.all._
import japgolly.scalajs.react.{BackendScope, _}

import scalafiddle.client.{AppCircuit, AppModel, LoadUserFiddles, LoginData, Messages}

object UserLogin {

  case class Props(loginData: ModelR[AppModel, LoginData])

  case class Backend($ : BackendScope[Props, Unit]) {
    var unsubscribe: () => Unit = () => ()

    def render(props: Props): VdomElement = {
      val loginData = props.loginData()
      // accounts with a user name and a password, if the server has them on
      val hasAccounts = loginData.loginProviders.exists(_.exists(_.id == "password"))
      loginData.userInfo match {
        case Ready(userInfo) if userInfo.loggedIn =>
          div(cls := "userinfo")(
            img(cls := "author", src := userInfo.avatarUrl.getOrElse("/assets/images/anon.png")),
            div(cls := "username", userInfo.name),
            myFiddles,
            a(href := "/account", div(cls := "ui basic button", Messages("ui.account"))).when(hasAccounts),
            a(href := "/signout", div(cls := "ui basic button", Messages("ui.signOut")))
          )
        case Ready(userInfo) if !userInfo.loggedIn =>
          div(cls := "userinfo")(myFiddles, waysToLogIn(loginData, hasAccounts))
        case _ =>
          div(img(src := "/assets/images/wait-ring.gif"))
      }
    }

    /** For everybody: programs saved without log in are listed in the browser. */
    private def myFiddles: VdomElement =
      div(cls := "ui basic button", onClick --> Callback(AppCircuit.dispatch(LoadUserFiddles)))(
        Icon.list,
        Messages("ui.myFiddles"))

    private def waysToLogIn(loginData: LoginData, hasAccounts: Boolean): VdomElement =
      loginData.loginProviders match {
        case Ready(_) if hasAccounts =>
          // a page with all ways to log in
          a(href := "/account")(div(cls := "ui button login")(Messages("ui.signIn")))
        case Ready(loginProviders) if loginProviders.size == 1 =>
          val provider = loginProviders.head
          a(href := s"/authenticate/${provider.id}")(
            div(cls := "ui button login")(
              img(src := provider.logoUrl),
              Messages("ui.signInWith", provider.name)
            ))
        case Ready(loginProviders) =>
          Dropdown("top basic button embed-options", span(Messages("ui.signIn"), Icon.caretDown))(_ =>
            div(cls := "menu", display.block)(div(Messages("ui.loginProviders"))))
        case _ =>
          div(img(src := "/assets/images/wait-ring.gif"))
      }

    def mounted(props: Props): Callback = {
      Callback {
        // subscribe to changes in compiler data
        unsubscribe = AppCircuit.subscribe(props.loginData)(_ => $.forceUpdate.runNow())
      }
    }

    def unmounted: Callback = {
      Callback(unsubscribe())
    }
  }

  val component = ScalaComponent
    .builder[Props]("UserLogin")
    .renderBackend[Backend]
    .componentDidMount(scope => scope.backend.mounted(scope.props))
    .componentWillUnmount(scope => scope.backend.unmounted)
    .build

  def apply(loginInfo: ModelR[AppModel, LoginData]) = component(Props(loginInfo))
}
