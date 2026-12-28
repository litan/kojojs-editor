package scalafiddle.server

import java.net.InetSocketAddress

import akka.actor.ActorSystem
import akka.stream.ActorMaterializer
import com.mohiva.play.silhouette.api.util.PlayHTTPLayer
import com.mohiva.play.silhouette.impl.exceptions.ProfileRetrievalException
import com.mohiva.play.silhouette.impl.providers.{DefaultSocialStateHandler, OAuth2Info, OAuth2Settings}
import com.sun.net.httpserver.{HttpExchange, HttpHandler, HttpServer}
import org.scalatest.{BeforeAndAfterAll, FlatSpec, Matchers}
import play.api.libs.ws.ahc.AhcWSClient

import scala.concurrent.Await
import scala.concurrent.duration._
import scalafiddle.server.utils.auth.GitHubHeaderProvider

/** Runs the provider against a local stand-in for api.github.com that only accepts the token in the header. */
class GitHubHeaderProviderSpec extends FlatSpec with Matchers with BeforeAndAfterAll {
  implicit val system = ActorSystem()
  implicit val mat    = ActorMaterializer()
  import system.dispatcher

  @volatile var query: String = ""

  val api = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0)
  api.createContext("/user", new HttpHandler {
    def handle(e: HttpExchange): Unit = {
      query = e.getRequestURI.getRawQuery
      val ok = e.getRequestHeaders.getFirst("Authorization") == "Bearer good"
      val body = (if (ok) """{"id":42,"name":"Test User","email":"t@example.com","avatar_url":null}"""
                  else """{"message":"Bad credentials","documentation_url":"https://example.com"}""").getBytes("UTF-8")
      e.getResponseHeaders.set("Content-Type", "application/json")
      e.sendResponseHeaders(if (ok) 200 else 401, body.length.toLong)
      e.getResponseBody.write(body)
      e.close()
    }
  })
  api.start()

  val ws = AhcWSClient()
  val settings = OAuth2Settings(
    accessTokenURL = "http://unused",
    redirectURL = Some("http://unused"),
    clientID = "id",
    clientSecret = "secret",
    apiURL = Some(s"http://127.0.0.1:${api.getAddress.getPort}/user")
  )
  val provider = new GitHubHeaderProvider(new PlayHTTPLayer(ws), new DefaultSocialStateHandler(Set(), null), settings)

  override def afterAll(): Unit = {
    ws.close()
    system.terminate()
    api.stop(0)
  }

  "GitHubHeaderProvider" should "send the token in the header and parse the profile" in {
    val p = Await.result(provider.retrieveProfile(OAuth2Info("good")), 10.seconds)
    p.loginInfo.providerID shouldBe "github"
    p.loginInfo.providerKey shouldBe "42"
    p.fullName shouldBe Some("Test User")
    p.email shouldBe Some("t@example.com")
    query shouldBe null
  }

  it should "still do so after withSettings" in {
    val p = provider.withSettings(_.copy(scope = Some("user")))
    Await.result(p.retrieveProfile(OAuth2Info("good")), 10.seconds).loginInfo.providerKey shouldBe "42"
  }

  it should "fail with GitHub's message for a bad token" in {
    val e = intercept[ProfileRetrievalException] {
      Await.result(provider.retrieveProfile(OAuth2Info("bad")), 10.seconds)
    }
    e.getMessage should include("Bad credentials")
  }
}
