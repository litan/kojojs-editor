package scalafiddle.server.utils.auth

import com.mohiva.play.silhouette.api.util.HTTPLayer
import com.mohiva.play.silhouette.impl.exceptions.ProfileRetrievalException
import com.mohiva.play.silhouette.impl.providers.oauth2.GitHubProvider
import com.mohiva.play.silhouette.impl.providers.{OAuth2Info, OAuth2Settings, SocialStateHandler}
import play.api.http.HeaderNames

import scala.concurrent.Future

/**
  * GitHub provider that sends the access token in the `Authorization` header.
  *
  * Silhouette 5.0.1 sends it as the query parameter `access_token`, which GitHub no longer accepts.
  * Apart from how the token is sent, `buildProfile` follows Silhouette's `BaseGitHubProvider` (Apache License 2.0).
  */
class GitHubHeaderProvider(httpLayer: HTTPLayer, stateHandler: SocialStateHandler, settings: OAuth2Settings)
    extends GitHubProvider(httpLayer, stateHandler, settings) {

  // Silhouette logs GitHub's answers, access token included, at DEBUG. Log under its own name, where that is off,
  // and not under this package's name.
  override val logger = play.api.Logger(classOf[GitHubProvider])

  override protected def buildProfile(authInfo: OAuth2Info): Future[Profile] = {
    httpLayer
      .url(settings.apiURL.getOrElse(GitHubHeaderProvider.API))
      .withHttpHeaders(HeaderNames.AUTHORIZATION -> s"Bearer ${authInfo.accessToken}")
      .get()
      .flatMap { response =>
        val json = response.json
        (json \ "message").asOpt[String] match {
          case Some(msg) =>
            val docURL = (json \ "documentation_url").asOpt[String]
            throw new ProfileRetrievalException(GitHubProvider.SpecifiedProfileError.format(id, msg, docURL))
          case _ => profileParser.parse(json, authInfo)
        }
      }
  }

  override def withSettings(f: (Settings) => Settings) =
    new GitHubHeaderProvider(httpLayer, stateHandler, f(settings))
}

object GitHubHeaderProvider {
  val API = "https://api.github.com/user"
}
