package scalafiddle.server

import com.mohiva.play.silhouette.api.LoginInfo
import com.mohiva.play.silhouette.api.crypto.CrypterAuthenticatorEncoder
import com.mohiva.play.silhouette.api.util.Clock
import com.mohiva.play.silhouette.crypto._
import com.mohiva.play.silhouette.impl.authenticators.{CookieAuthenticatorService, CookieAuthenticatorSettings}
import com.mohiva.play.silhouette.impl.util.{DefaultFingerprintGenerator, SecureRandomIDGenerator}
import org.scalatest.{FlatSpec, Matchers}
import play.api.http.{SecretConfiguration, SessionConfiguration}
import play.api.mvc._
import play.api.test.FakeRequest

import scala.concurrent.Await
import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.duration._

/** The log in cookie, put together as in SilhouetteModule, and Play's own signed session cookie. */
class CookieAuthenticatorSpec extends FlatSpec with Matchers {
  def service(key: String) = new CookieAuthenticatorService(
    CookieAuthenticatorSettings(),
    None,
    new JcaSigner(JcaSignerSettings("signer-" + key)),
    new DefaultCookieHeaderEncoding(),
    new CrypterAuthenticatorEncoder(new JcaCrypter(JcaCrypterSettings("crypter-" + key))),
    new DefaultFingerprintGenerator(),
    new SecureRandomIDGenerator(),
    Clock()
  )
  def await[T](f: scala.concurrent.Future[T]): T = Await.result(f, 10.seconds)

  val login        = LoginInfo("github", "42")
  val authService  = service("a")
  val cookie = {
    implicit val request = FakeRequest()
    await(authService.create(login).flatMap(authService.init(_)))
  }
  def retrieve(s: CookieAuthenticatorService, c: Cookie) = await(s.retrieve(FakeRequest().withCookies(c)))

  "The log in cookie" should "give back the user" in {
    val auth = retrieve(authService, cookie)
    auth.map(_.loginInfo) shouldBe Some(login)
    auth.exists(_.isValid) shouldBe true
  }
  it should "be refused when changed" in {
    val last = if (cookie.value.last == 'a') 'b' else 'a'
    retrieve(authService, cookie.copy(value = cookie.value.init + last)) shouldBe None
  }
  it should "be refused when made with other keys" in {
    retrieve(service("b"), cookie) shouldBe None
  }

  "Play's session cookie" should "survive a round trip and be refused when changed" in {
    val baker = new DefaultSessionCookieBaker(
      SessionConfiguration(), SecretConfiguration("a-test-secret-that-is-long-enough"),
      new play.api.libs.crypto.CookieSignerProvider(SecretConfiguration("a-test-secret-that-is-long-enough")).get)
    val c = baker.encodeAsCookie(Session(Map("k" -> "v")))
    baker.decodeFromCookie(Some(c)).get("k") shouldBe Some("v")
    baker.decodeFromCookie(Some(c.copy(value = "x" + c.value))).get("k") shouldBe None
  }
}
