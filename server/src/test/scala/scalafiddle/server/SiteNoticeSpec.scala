package scalafiddle.server

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import controllers.Application.noticeFor

class SiteNoticeSpec extends AnyFlatSpec with Matchers {
  "The notice" should "be in the language of the page, else the default one" in {
    val notices = Map("default" -> "Test server", "sv" -> "Testserver")
    noticeFor(notices, "sv") shouldBe "Testserver"
    noticeFor(notices, "tr") shouldBe "Test server"
  }

  it should "be empty when the site has none" in {
    noticeFor(Map("default" -> ""), "sv") shouldBe ""
    noticeFor(Map.empty, "en") shouldBe ""
  }
}
