package scalafiddle.server

import scalafiddle.shared._

/** The JSON that the web client reads and writes. The client has an older upickle, see `WireFormatSpec`. */
object JsonFormats extends upickle.AttributeTagged {
  // as a string, which is what the client expects
  override implicit val LongWriter: Writer[Long] = StringWriter.comap[Long](_.toString)

  implicit val libraryRW: ReadWriter[Library]               = macroRW
  implicit val userInfoRW: ReadWriter[UserInfo]             = macroRW
  implicit val fiddleDataRW: ReadWriter[FiddleData]         = macroRW
  implicit val fiddleIdRW: ReadWriter[FiddleId]             = macroRW
  implicit val fiddleVersionsRW: ReadWriter[FiddleVersions] = macroRW
  implicit val loginProviderRW: ReadWriter[LoginProvider]   = macroRW
}
