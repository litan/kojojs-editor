package scalafiddle.server

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class OneNameSpec extends AnyFlatSpec with Matchers {
  def target(name: String, path: String, query: String = "", method: String = "GET") =
    OneNameFilter.target("https://main.example", Seq("other.example"), method, name, path, path + query)

  "Visitors by another name" should "be sent to the same page by the main name" in {
    target("other.example", "/") shouldBe Some("https://main.example/")
    target("OTHER.example", "/sf/abc/1") shouldBe Some("https://main.example/sf/abc/1")
    target("other.example", "/authenticate/github", "?a=b") shouldBe Some("https://main.example/authenticate/github?a=b")
    target("other.example", "/", "?zrc=x/y//z") shouldBe Some("https://main.example/?zrc=x/y//z")
  }

  they should "never be sent to another site" in {
    target("other.example", "//evil.example/") shouldBe None
    OneNameFilter.target("https://main.example", Seq("other.example"), "GET", "other.example", "/sf/x", "http://evil.example/sf/x") shouldBe
      Some("https://main.example/sf/x")
  }

  "Everything else" should "be answered as before" in {
    target("main.example", "/") shouldBe None
    target("localhost", "/") shouldBe None
    target("other.example", "/api/x", method = "POST") shouldBe None
    for (path <- Seq("/raw/abc/0", "/html/abc/0", "/libraries/2.12", "/assets/x.js", "/oembed.json", "/resultframe"))
      target("other.example", path) shouldBe None
  }
}
