package scalafiddle.server.accounts

import java.text.Normalizer
import java.util.Locale

/** Rules for user names and passwords. */
object Names {
  val MinName     = 3
  val MaxName     = 20
  val MinPassword = 8
  val MaxPassword = 200

  // The Latin letters of European languages only: others can look the same as another user's name
  private val letter   = """[\p{L}&&[A-Za-z\u00c0-\u024f]]"""
  private val allowed  = s"$letter(?:$letter|[0-9_-])*".r
  private val reserved = Set("admin", "administrator", "anonymous", "anonym", "anonim", "kojo", "ikojo", "root", "support")
  private val common   = Set("password", "lösenord", "qwertyui", "qwertyuiop", "iloveyou", "sifre123", "abcdefgh", "password1")

  def clean(name: String): String = Normalizer.normalize(name.trim, Normalizer.Form.NFKC)

  /** Two names with the same key are the same name: case and the Turkish i's make no difference. */
  def key(name: String): String =
    clean(name).toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT).replace("\u0307", "").replace('\u0131', 'i')

  /** The key of the message that says what is wrong with the name, if anything. */
  def nameError(name: String): Option[String] = {
    val n = clean(name)
    if (n.length < MinName || n.length > MaxName || !allowed.matches(n)) Some("account.error.name")
    else if (reserved(key(n))) Some("account.error.nameTaken")
    else None
  }

  def passwordError(name: String, password: String): Option[String] = {
    val p = password.toLowerCase(Locale.ROOT)
    if (password.length < MinPassword) Some("account.error.passwordShort")
    else if (password.length > MaxPassword) Some("account.error.passwordLong")
    else if (key(password) == key(name) || common(p) || p.distinct.length < 3 || "01234567890123456789".contains(p))
      Some("account.error.passwordEasy")
    else None
  }
}
