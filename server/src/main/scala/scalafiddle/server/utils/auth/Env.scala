package scalafiddle.server.utils.auth

import play.silhouette.api.Env
import play.silhouette.impl.authenticators.CookieAuthenticator

import scalafiddle.server.models.User

/**
  * The default env.
  */
trait DefaultEnv extends Env {
  type I = User
  type A = CookieAuthenticator
}
