package scalafiddle.server.accounts

import java.security.{MessageDigest, SecureRandom}
import java.text.Normalizer
import java.util.Base64
import java.util.concurrent.{LinkedBlockingQueue, ThreadPoolExecutor, TimeUnit}
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

import scala.concurrent.{ExecutionContext, Future}
import scala.util.Try

/**
  * PBKDF2 with HMAC-SHA256, which is part of Java. A hash looks like `pbkdf2-sha256$<iterations>$<salt>$<hash>`, so the
  * number of iterations can be raised later.
  *
  * It is slow on purpose. It has two threads of its own and a queue with a limit, so that many log ins at once can't
  * take the server from those who write programs. When the queue is full the future fails with RejectedExecutionException.
  */
class PasswordHasher(iterations: Int = 600000, threads: Int = 2, queue: Int = 200) {
  private val random = new SecureRandom
  private val pool = new ThreadPoolExecutor(threads, threads, 1, TimeUnit.MINUTES, new LinkedBlockingQueue[Runnable](queue), (r: Runnable) => {
    val t = new Thread(r, "password-hasher")
    t.setDaemon(true)
    t
  })
  private val ec = ExecutionContext.fromExecutor(pool, _ => ())

  def hash(password: String): Future[String] = run {
    val salt = new Array[Byte](16)
    random.nextBytes(salt)
    s"pbkdf2-sha256$$$iterations$$${encode(salt)}$$${encode(derive(password, salt, iterations))}"
  }

  /** Is it the password? With no hash, since there is no such user, it takes as long and says no. */
  def check(password: String, hash: Option[String]): Future[Boolean] = run {
    hash.getOrElse(nobody).split('$') match {
      case Array("pbkdf2-sha256", n, salt, wanted) =>
        MessageDigest.isEqual(derive(password, decode(salt), n.toInt), decode(wanted)) && hash.isDefined
      case _ => false
    }
  }

  private val nobody = s"pbkdf2-sha256$$$iterations$$${encode(new Array[Byte](16))}$$${encode(new Array[Byte](32))}"

  private def run[T](work: => T): Future[T] =
    Try(Future(work)(ec)).recover { case e => Future.failed(e) }.get

  private def derive(password: String, salt: Array[Byte], n: Int): Array[Byte] = {
    val spec = new PBEKeySpec(Normalizer.normalize(password, Normalizer.Form.NFC).toCharArray, salt, n, 256)
    try SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded
    finally spec.clearPassword()
  }

  private def encode(bytes: Array[Byte]) = Base64.getEncoder.withoutPadding.encodeToString(bytes)
  private def decode(text: String)       = Base64.getDecoder.decode(text)
}

object PasswordHasher {
  // no letters that look alike
  private val letters = "abcdefghjkmnpqrstuvwxyz23456789"

  /** A password to read aloud and type, about 59 bits. */
  def random(): String = {
    val random = new SecureRandom
    Seq.fill(3)(Seq.fill(4)(letters(random.nextInt(letters.length))).mkString).mkString("-")
  }
}
