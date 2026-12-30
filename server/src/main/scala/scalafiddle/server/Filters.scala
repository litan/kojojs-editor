package scalafiddle.server

import javax.inject.Inject

import org.apache.pekko.stream.Materializer
import play.api.Configuration
import play.api.http.DefaultHttpFilters
import play.filters.cors.CORSFilter
import play.filters.gzip.GzipFilter
import play.api.mvc.{Filter, RequestHeader, Result, Results}

import scala.concurrent.{ExecutionContext, Future}

// SameSiteFilter is innermost so that it sees the cookies set by the action directly.
class Filters @Inject()(oneNameFilter: OneNameFilter,
                        corsFilter: CORSFilter,
                        gzipFilter: GzipFilter,
                        assetsFilter: AssetsFilter,
                        sameSiteFilter: SameSiteFilter)
    extends DefaultHttpFilters(oneNameFilter, corsFilter, gzipFilter, assetsFilter, sameSiteFilter)

/** Sends visitors who come by one of our other names to the main one. Log in only works there, since the cookies that
  * are set when it starts have to be back when GitHub sends the visitor to the address it knows. */
class OneNameFilter @Inject()(config: Configuration)(implicit val mat: Materializer) extends Filter {
  private val mainURL    = config.get[String]("scalafiddle.scalafiddleURL")
  private val otherNames = config.get[Seq[String]]("scalafiddle.otherNames")

  def apply(next: RequestHeader => Future[Result])(request: RequestHeader): Future[Result] =
    OneNameFilter.target(mainURL, otherNames, request.method, request.domain, request.path, request.uri) match {
      // not a permanent redirect: browsers would remember it even if the main name changes
      case Some(url) => Future.successful(Results.Redirect(url).withHeaders("Cache-Control" -> "no-cache"))
      case None      => next(request)
    }
}

object OneNameFilter {

  /** Only pages that people visit. Embedded programs and other sites' scripts get their answer directly, as before. */
  private def isPage(path: String): Boolean =
    path == "/" || path == "/signout" || path.startsWith("/sf/") || path.startsWith("/authenticate/")

  def target(mainURL: String, otherNames: Seq[String], method: String, name: String, path: String, uri: String): Option[String] =
    if (method == "GET" && isPage(path) && otherNames.exists(_.equalsIgnoreCase(name)))
      // the path and what follows, also when the request line holds a whole address
      Some(mainURL.stripSuffix("/") + uri.substring(math.max(0, uri.indexOf(path))))
    else None
}

/** The result frame has an origin of its own, so its programs may only read our (public) assets if we say so. */
class AssetsFilter @Inject()(implicit val mat: Materializer, ec: ExecutionContext) extends Filter {
  def apply(next: RequestHeader => Future[Result])(request: RequestHeader): Future[Result] =
    next(request).map { result =>
      if (request.path.startsWith("/assets/")) result.withHeaders("Access-Control-Allow-Origin" -> "*") else result
    }
}
