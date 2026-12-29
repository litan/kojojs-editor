package scalafiddle.server.accounts

import java.util.concurrent.RejectedExecutionException

import controllers.AccountController
import org.scalatest.matchers.should.Matchers
import org.scalatest.wordspec.AnyWordSpec
import play.api.Configuration
import play.api.mvc.Headers

import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.duration._
import scala.concurrent.{Await, Future}
import scala.io.Source

class AccountRulesSpec extends AnyWordSpec with Matchers {
  private def await[T](f: Future[T]): T = Await.result(f, 15.seconds)

  "A user name" should {
    "have 3 to 20 Latin letters, digits, - and _, and start with a letter" in {
      for (n <- Seq("abc", "Åsa_99", "çiçek", "ığdır", "a-b", "x" * 20)) withClue(n)(Names.nameError(n) shouldBe None)
      for (n <- Seq("", "ab", "x" * 21, "1abc", "-abc", "a b c", "a#b1", "a\nbc", "<b>x", "a@b.se", "ra\u0441\u0441", "\u0251dmin", "k\u1d0fjo", "a\u0000bc", "a\u00d7b")) // also Cyrillic, and Latin letters that look like others
        withClue(n)(Names.nameError(n) shouldBe Some("account.error.name"))
    }
    "not look like an official one" in {
      for (n <- Seq("admin", "Admin", "ADMİN", "Kojo")) withClue(n)(Names.nameError(n) shouldBe Some("account.error.nameTaken"))
    }
    "be the same whatever the case, also in Turkish" in {
      Names.key("ÅSA") shouldBe Names.key("åsa")
      Names.key("IŞIK") shouldBe Names.key("ışık")
      Names.key("İnci") shouldBe Names.key("inci")
      Names.key("A\u030asa") shouldBe Names.key("Åsa") // a letter and a ring
      Names.key("asa") should not be Names.key("åsa")
    }
  }

  "A password" should {
    "be long enough and not the easiest" in {
      Names.passwordError("kalle", "grön-katt-7") shouldBe None
      Names.passwordError("kalle", "kort") shouldBe Some("account.error.passwordShort")
      Names.passwordError("kalle", "x" * 201) shouldBe Some("account.error.passwordLong")
      for (p <- Seq("12345678", "Password", "aaaaaaaa", "KalleKula")) Names.passwordError("kallekula", p) shouldBe Some("account.error.passwordEasy")
    }
  }

  "PasswordHasher" should {
    val hasher = new PasswordHasher(iterations = 1000)
    "accept the password and nothing else" in {
      val hash = await(hasher.hash("lösen ord 1"))
      hash should startWith("pbkdf2-sha256$1000$")
      hash should not include "lösen"
      await(hasher.check("lösen ord 1", Some(hash))) shouldBe true
      await(hasher.check("lo\u0308sen ord 1", Some(hash))) shouldBe true // ö as two characters, from another keyboard
      await(hasher.check("lösen ord 2", Some(hash))) shouldBe false
      await(hasher.check("lösen ord 1", None)) shouldBe false
      await(hasher.check("", Some("nonsense"))) shouldBe false
    }
    "use a new salt each time" in {
      await(hasher.hash("samma lösen")) should not be await(hasher.hash("samma lösen"))
    }
    "take hashes made with another number of iterations" in {
      await(new PasswordHasher(iterations = 2000).check("samma lösen", Some(await(hasher.hash("samma lösen"))))) shouldBe true
    }
    "say no at once when the queue is full" in {
      val small   = new PasswordHasher(iterations = 300000, threads = 1, queue = 1)
      val results = Seq.fill(6)(small.hash("samma lösen").map(_ => true).recover { case _: RejectedExecutionException => false })
      await(Future.sequence(results)).count(identity) shouldBe 2
    }
    "make temporary passwords that pass the rules" in {
      val p = PasswordHasher.random()
      p should fullyMatch regex "[a-z2-9]{4}-[a-z2-9]{4}-[a-z2-9]{4}"
      Names.passwordError("kalle", p) shouldBe None
    }
  }

  "Limiter" should {
    "stop at the limit, for each key, and start over when the time has passed" in {
      var time = 0L
      val l    = new Limiter(2, 1000, () => time)
      Seq.fill(3)(l.tryAcquire("a")) shouldBe Seq(true, true, false)
      l.tryAcquire("b") shouldBe true
      time = 999; l.tryAcquire("a") shouldBe false
      time = 1000; l.tryAcquire("a") shouldBe true
    }
    "take back, and forget" in {
      val l = new Limiter(1, 1000, () => 0)
      l.tryAcquire("a"); l.release("a"); l.tryAcquire("a") shouldBe true
      l.clear("a"); l.tryAcquire("a") shouldBe true
    }
    "not grow without end" in {
      val l = new Limiter(1, 1000, () => 0, maxKeys = 10)
      (1 to 100).foreach(i => l.tryAcquire(i.toString))
      l.tryAcquire("100") shouldBe false
      l.tryAcquire("1") shouldBe true
    }
    "see the addresses of one IPv6 network as one" in {
      Limiter.addressKey("2001:db8:1:2::1") shouldBe Limiter.addressKey("2001:db8:1:2:ffff::9")
      Limiter.addressKey("2001:db8:1:2::1") should not be Limiter.addressKey("2001:db8:1:3::1")
      Limiter.addressKey("192.0.2.1") shouldBe "192.0.2.1"
    }
  }

  "A form" should {
    def from(origin: String*) = AccountController.fromOwnPage(Headers(origin.map("Origin" -> _): _*), "kojo.example", secure = true)
    "only be taken from a page of ours" in {
      from("https://kojo.example") shouldBe true
      for (o <- Seq("http://kojo.example", "https://evil.example", "null", "", "https://kojo.example.evil", "https://kojo.example:8443", "https://kojo.example@evil.example"))
        withClue(o)(from(o) shouldBe false)
      from() shouldBe false
    }
  }

  "The settings" should {
    val config = Configuration.load(play.api.Environment.simple())
    "be off by default" in {
      AccountSettings(config).enabled shouldBe false
    }
    "stay off without a secure cookie or with the keys that everybody knows" in {
      val keys = Seq("signer", "crypter").map(k => s"silhouette.authenticator.$k.key" -> "a key of our own")
      def on(more: (String, Any)*) = AccountSettings(Configuration.from(Map("scalafiddle.accounts.enabled" -> true) ++ more).withFallback(config)).enabled
      val secure = "silhouette.authenticator.secureCookie" -> true
      on() shouldBe false
      on(keys: _*) shouldBe false
      on(secure) shouldBe false
      on(secure, keys.head) shouldBe false
      on(secure +: keys: _*) shouldBe true
      on(("scalafiddle.accounts.requireHttps" -> false) +: keys: _*) shouldBe true
    }
  }

  "The texts" should {
    def texts(file: String) =
      Source.fromResource(file)(scala.io.Codec.UTF8).getLines().filter(l => l.contains("=") && !l.startsWith("#")).map(_.span(_ != '=')).toMap
    "be the same in all languages, with the same arguments" in {
      val en = texts("messages")
      def args(s: String) = """\{\d\}""".r.findAllIn(s).toSet
      for (lang <- Seq("tr", "sv"); tr = texts(s"messages.$lang"); (key, text) <- en if key.startsWith("account.")) withClue(s"$lang $key") {
        tr.keySet should contain(key)
        args(tr(key)) shouldBe args(text)
        // MessageFormat takes a single apostrophe away
        (text + tr(key)) should not include "'"
      }
    }
  }
}
