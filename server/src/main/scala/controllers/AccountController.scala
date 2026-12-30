package controllers

import java.net.URI
import javax.inject.Inject

import play.api.Configuration
import play.api.i18n.{Lang, Messages, MessagesImpl}
import play.api.mvc._
import play.silhouette.api.actions.UserAwareRequest
import play.silhouette.api.{LoginEvent, LogoutEvent, Silhouette}
import play.twirl.api.Html

import scala.concurrent.{ExecutionContext, Future}
import scala.util.Try
import scalafiddle.server.accounts.{AccountService, LoggedIn}
import scalafiddle.server.models.User
import scalafiddle.server.utils.auth.{AllLoginProviders, DefaultEnv}

object AccountController {

  /**
    * Does the form come from a page of ours? Browsers send Origin with every POST, and it is "null" from the frame where
    * programs run. A request without it is refused.
    */
  def fromOwnPage(headers: Headers, host: String, secure: Boolean): Boolean =
    headers.get("Origin").flatMap(o => Try(new URI(o)).toOption).exists { origin =>
      origin.getRawAuthority != null && origin.getRawAuthority.equalsIgnoreCase(host) && (!secure || origin.getScheme == "https")
    }

  /** Nothing from other sites, no scripts, and not inside a page of somebody else. */
  val policy = "default-src 'none'; style-src 'self'; img-src 'self'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'"
}

/**
  * The pages for accounts: log in with a password, create, change and remove an account, and a page for administrators.
  * They are plain forms without scripts, so that the browser can save the password. All are "not found" when
  * `scalafiddle.accounts` is off.
  */
class AccountController @Inject()(silhouette: Silhouette[DefaultEnv], accounts: AccountService, config: Configuration)(
    implicit ec: ExecutionContext)
    extends InjectedController {
  import AccountController._

  private type Req = UserAwareRequest[DefaultEnv, AnyContent]

  private val otherProviders =
    config.get[Seq[String]]("scalafiddle.loginProviders").map(AllLoginProviders.providers).filterNot(_.id == AccountService.Provider)

  private implicit def messages(implicit request: RequestHeader): Messages = {
    val asked = request.getQueryString("lang").flatMap(code => controllerComponents.langs.availables.find(_.code == code))
    val lang: Lang = asked.getOrElse(messagesApi.preferred(request).lang)
    MessagesImpl(lang, messagesApi)
  }

  private def page(status: Status, title: String, content: Html)(implicit request: RequestHeader): Result =
    status(views.html.account.layout(title)(content)).withHeaders(
      CACHE_CONTROL             -> "no-store",
      "Content-Security-Policy" -> policy,
      "X-Frame-Options"         -> "DENY",
      "Referrer-Policy"         -> "same-origin",
      "X-Content-Type-Options"  -> "nosniff"
    )

  private def message(status: Status, key: String)(implicit request: RequestHeader): Result =
    page(status, "account.title", views.html.account.message(key))

  private def show(f: Req => Future[Result]): Action[AnyContent] = silhouette.UserAwareAction.async { implicit request =>
    if (!accounts.isOn) Future.successful(NotFound("Resource not found"))
    else if (accounts.settings.requireHttps && !request.secure) Future.successful(message(Forbidden, "account.error.https"))
    else f(request)
  }

  private def post(f: Req => Future[Result]): Action[AnyContent] = show { implicit request =>
    if (fromOwnPage(request.headers, request.host, request.secure)) f(request)
    else Future.successful(message(Forbidden, "account.error.origin"))
  }

  private def withUser(request: Req)(f: User => Future[Result]): Future[Result] =
    request.identity.fold(Future.successful(toAccount))(f)

  private def withAdmin(request: Req)(f: User => Future[Result]): Future[Result] =
    request.identity.filter(accounts.isAdmin).fold(Future.successful[Result](NotFound("Resource not found")))(f)

  private def field(name: String)(implicit request: Req): String =
    request.body.asFormUrlEncoded.flatMap(_.get(name)).flatMap(_.headOption).getOrElse("")

  private def toAccount = SeeOther(routes.AccountController.show.url)

  private def startSession(in: LoggedIn, result: Result)(implicit request: Req): Future[Result] = {
    val service = silhouette.env.authenticatorService
    for {
      authenticator <- service.create(in.cookieInfo)
      cookie        <- service.init(authenticator)
      withCookie    <- service.embed(cookie, result)
    } yield {
      silhouette.env.eventBus.publish(LoginEvent(in.user, request))
      withCookie
    }
  }

  private def endSession(user: User, result: Result)(implicit request: Req): Future[Result] = {
    silhouette.env.eventBus.publish(LogoutEvent(user, request))
    request.authenticator.fold(Future.successful(result))(a => silhouette.env.authenticatorService.discard(a, result))
  }

  private def status(error: String): Status = error match {
    case "account.error.tooMany" | "account.error.tooManyNew" => TooManyRequests
    case "account.error.busy"                                 => ServiceUnavailable
    case _                                                    => BadRequest
  }

  private def logInPage(status: Status, error: Option[String] = None, name: String = "")(implicit request: RequestHeader) =
    page(status, "account.logIn", views.html.account.logIn(error, name, otherProviders))

  private def ownPage(status: Status, user: User, error: Option[String] = None, done: Option[String] = None)(
      implicit request: RequestHeader) =
    page(status, "account.title", views.html.account.own(user, accounts.hasPassword(user), accounts.isAdmin(user), error, done))

  private def createPage(status: Status, error: Option[String] = None, name: String = "")(implicit request: RequestHeader) =
    page(status, "account.create", views.html.account.create(error, name))

  def show: Action[AnyContent] = show { implicit request =>
    Future.successful(request.identity match {
      case Some(user) => ownPage(Ok, user, done = if (request.getQueryString("temporary").isDefined) Some("account.temporary") else None)
      case None       => logInPage(Ok)
    })
  }

  def createForm: Action[AnyContent] = show { implicit request =>
    Future.successful(if (request.identity.isDefined) toAccount else createPage(Ok))
  }

  def create: Action[AnyContent] = post { implicit request =>
    val name = field("username")
    if (field("password") != field("again")) Future.successful(createPage(BadRequest, Some("account.error.notSame"), name))
    else
      accounts.create(name, field("password"), request.remoteAddress).flatMap {
        case Left(error) => Future.successful(createPage(status(error), Some(error), name))
        case Right(in)   => startSession(in, toEditor)
      }
  }

  private def toEditor = SeeOther(routes.Application.index("", "0").url)

  def logIn: Action[AnyContent] = post { implicit request =>
    val name = field("username")
    accounts.logIn(name, field("password"), request.remoteAddress).flatMap {
      case Left(error)                       => Future.successful(logInPage(status(error), Some(error), name))
      case Right(in) if in.temporaryPassword => startSession(in, SeeOther(routes.AccountController.show.url + "?temporary"))
      case Right(in)                         => startSession(in, toEditor)
    }
  }

  def changePassword: Action[AnyContent] = post { implicit request =>
    withUser(request) { user =>
      if (field("password") != field("again")) Future.successful(ownPage(BadRequest, user, Some("account.error.notSame")))
      else
        accounts.changePassword(user, field("current"), field("password"), request.remoteAddress).flatMap {
          case Left(error) => Future.successful(ownPage(status(error), user, Some(error)))
          case Right(in)   => startSession(in, ownPage(Ok, user, done = Some("account.passwordChanged")))
        }
    }
  }

  def delete: Action[AnyContent] = post { implicit request =>
    withUser(request) { user =>
      if (field("sure") != "yes") Future.successful(ownPage(BadRequest, user, Some("account.error.notSure")))
      else
        accounts.deleteOwn(user, field("current"), request.remoteAddress).flatMap {
          case Left(error) => Future.successful(ownPage(status(error), user, Some(error)))
          case Right(_)    => endSession(user, message(Ok, "account.deleted"))
        }
    }
  }

  def info: Action[AnyContent] = show { implicit request =>
    Future.successful(page(Ok, "account.info", views.html.account.info(accounts.settings)))
  }

  private def adminPage(q: String, done: Option[Html] = None)(implicit request: RequestHeader): Future[Result] =
    accounts.search(q).map(found => page(Ok, "account.admin", views.html.account.admin(q, found, done)))

  def admin(q: Option[String]): Action[AnyContent] = show { implicit request =>
    withAdmin(request)(_ => adminPage(q.getOrElse("")))
  }

  def adminAction(action: String): Action[AnyContent] = post { implicit request =>
    withAdmin(request) { admin =>
      val id = field("id")
      val q  = field("q")
      def did(key: String, args: Any*): Future[Result] = {
        // who did it, but not to whom
        play.api.Logger(getClass).info(s"${AccountService.adminId(admin)} did $action")
        adminPage(q, Some(views.html.account.done(Messages(key, args: _*))))
      }
      accounts.search(q).map(_.find(_._1.userID == id)).flatMap {
        case None => adminPage(q)
        // administrators are changed in the configuration, not here
        case Some((user, _)) if accounts.isAdmin(user) => adminPage(q, Some(views.html.account.done(Messages("account.admin.isAdmin"))))
        case Some((user, account)) =>
          val name = user.name.getOrElse("")
          action match {
            case "reset" if account.isDefined =>
              accounts.resetPassword(id).flatMap(password => did("account.admin.didReset", name, password))
            case "disable" if account.isDefined          => accounts.setDisabled(id, disabled = true).flatMap(_ => did("account.admin.didDisable", name))
            case "enable" if account.isDefined           => accounts.setDisabled(id, disabled = false).flatMap(_ => did("account.admin.didEnable", name))
            case "delete" if field("sure") == "yes" => accounts.deleteByAdmin(id).flatMap(_ => did("account.admin.didDelete", name))
            case "delete"                                => adminPage(q, Some(views.html.account.done(Messages("account.error.notSure"))))
            case _                                       => Future.successful(NotFound("Resource not found"))
          }
      }
    }
  }
}
