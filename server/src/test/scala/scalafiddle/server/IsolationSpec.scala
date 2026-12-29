package scalafiddle.server

import ch.qos.logback.classic.{Level, LoggerContext}
import ch.qos.logback.classic.joran.JoranConfigurator
import play.silhouette.impl.providers.oauth2.GitHubProvider
import play.silhouette.api.util.HTTPLayer
import play.silhouette.impl.providers.OAuth2Settings
import controllers.Application._
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import scala.concurrent.ExecutionContext.Implicits.global
import scalafiddle.shared.FiddleData
import scalafiddle.server.JsonFormats._

class IsolationSpec extends AnyFlatSpec with Matchers {
  "Program data in the page" should "not be able to end the script element, and read back the same" in {
    val fd   = FiddleData("a</script>", "<!--", "val x = \"</script><b>\u2028\u2029\"", Nil, Nil, "2.12", None)
    val json = jsonForScript(write(fd))
    json should not include "<"
    json should not include "\u2028"
    json should not include "\u2029"
    read[FiddleData](json) shouldBe fd
  }

  "The result frame" should "not share origin with the editor, nor open windows that do" in {
    resultFramePolicy should startWith("sandbox ")
    resultFramePolicy should not include "allow-same-origin"
    resultFramePolicy should not include "escape-sandbox"
  }

  "The log" should "not get GitHub's answers, which hold the access token" in {
    val http = new HTTPLayer {
      def url(url: String)          = throw new UnsupportedOperationException
      implicit val executionContext = global
    }
    val settings = OAuth2Settings(None, "t", None, None, "id", "secret", None)
    val name     = new GitHubProvider(http, null, settings).logger.underlyingLogger.getName
    val context  = new LoggerContext
    val conf     = new JoranConfigurator
    conf.setContext(context)
    conf.doConfigure(getClass.getResource("/logback.xml"))
    for (n <- Seq(name, "scalafiddle.server.utils.auth.GitHubProvider", "scalafiddle.server.models.services.UserServiceImpl"))
      context.getLogger(n).getEffectiveLevel.isGreaterOrEqual(Level.INFO) shouldBe true
    name should startWith("play.silhouette")
  }
}
