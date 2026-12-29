package scalafiddle.server

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import scalafiddle.server.JsonFormats._
import scalafiddle.shared._

/** The texts were written by upickle 0.4.4, which the web client has. The two have to agree. */
class WireFormatSpec extends AnyFlatSpec with Matchers {
  val lib     = Library("n", "org", "art", "1.0", true, Seq("2.12"), Seq("a %%% b % 1"), "00:g", "http://x/å")
  val libJson = """{"name":"n","organization":"org","artifact":"art","version":"1.0","compileTimeOnly":true,"scalaVersions":["2.12"],"extraDeps":["a %%% b % 1"],"group":"00:g","docUrl":"http://x/å"}"""
  val user     = UserInfo("id", "Åsa \"<", Some("http://p"), loggedIn = true)
  val userJson = """{"id":"id","name":"Åsa \"<","avatarUrl":["http://p"],"loggedIn":true}"""

  def same[T: ReadWriter](value: T, json: String) = {
    write(value) shouldBe json
    read[T](json) shouldBe value
  }

  "The JSON" should "be as the client's" in {
    same(lib, libJson)
    same(user, userJson)
    same(user.copy(avatarUrl = None), """{"id":"id","name":"Åsa \"<","avatarUrl":[],"loggedIn":true}""")
    same(
      FiddleData("n", "d", "val x = \"\\n\t\"\n", Seq(lib), Nil, "2.12", Some(user)),
      s"""{"name":"n","description":"d","sourceCode":"val x = \\"\\\\n\\t\\"\\n","libraries":[$libJson],"available":[],"scalaVersion":"2.12","author":[$userJson]}"""
    )
    same(FiddleId("abc", 3), """{"id":"abc","version":3}""")
    same(Seq(FiddleVersions("abc", "n", Seq("l"), 3, 1798467601430L)),
         """[{"id":"abc","name":"n","libraries":["l"],"latestVersion":3,"updated":"1798467601430"}]""")
    same(Seq(LoginProvider("github", "GitHub", "/x.png")), """[{"id":"github","name":"GitHub","logoUrl":"/x.png"}]""")
    same[Either[String, FiddleId]](Right(FiddleId("abc", 0)), """[1,{"id":"abc","version":0}]""")
    same[Either[String, FiddleId]](Left("no"), """[0,"no"]""")
  }
}
