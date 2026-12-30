package scalafiddle.server

import ch.qos.logback.classic.{Level, Logger}
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import org.apache.pekko.actor.{Actor, ActorSystem, Props}
import org.scalatest.BeforeAndAfterAll
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.slf4j.LoggerFactory
import play.silhouette.api.LoginInfo
import play.silhouette.impl.providers.CommonSocialProfile

import scala.concurrent.Await
import scala.concurrent.duration._
import scala.jdk.CollectionConverters._
import scala.util.Success
import scalafiddle.server.models.services.UserServiceImpl

class LogPrivacySpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll {
  val system = ActorSystem("log-privacy")

  override def afterAll(): Unit = Await.result(system.terminate(), 15.seconds)

  "A log in" should "be logged without who it was, also at DEBUG" in {
    val persistence = system.actorOf(Props(new Actor {
      def receive = { case AddUser(u) => sender() ! Success(u) }
    }))
    val logger = LoggerFactory.getLogger(classOf[UserServiceImpl]).asInstanceOf[Logger]
    val events = new ListAppender[ILoggingEvent]
    events.start()
    val level = logger.getLevel
    logger.setLevel(Level.DEBUG)
    logger.addAppender(events)
    try {
      val profile = CommonSocialProfile(LoginInfo("github", "424242"), None, None, Some("Test User"), Some("t@example.com"), Some("https://example.com/p"))
      Await.result(new UserServiceImpl(persistence, null).save(profile), 15.seconds)
    } finally {
      logger.detachAppender(events)
      logger.setLevel(level)
    }
    val lines = events.list.asScala.map(_.getFormattedMessage).toList
    lines shouldBe List("A user logged in with github")
  }
}
