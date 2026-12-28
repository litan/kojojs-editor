package scalafiddle.server

import controllers.Application._
import org.scalatest.{FlatSpec, Matchers}

import scalafiddle.shared.FiddleData
import upickle.default._

class IsolationSpec extends FlatSpec with Matchers {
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
}
