package scalafiddle.server.utils.auth

import scalafiddle.shared.LoginProvider

object AllLoginProviders {
  val providers: Map[String, LoginProvider] = Map(
    "github" -> LoginProvider("github", "GitHub", "/assets/images/providers/github.png"),
    // user name and password, on a page of our own (scalafiddle.accounts)
    "password" -> LoginProvider("password", "", "")
  )
}
