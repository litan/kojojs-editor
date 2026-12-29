package scalafiddle.server.accounts

import play.api.{Configuration, Logger}

/** `scalafiddle.accounts` in the configuration, where each setting is explained. */
case class AccountSettings(
    enabled: Boolean,
    requireHttps: Boolean = true,
    admins: Set[String] = Set.empty,
    contact: String = "",
    responsible: String = "",
    unusedDays: Int = 400,
    failuresPerName: Int = 10,
    failuresPerAddress: Int = 200,
    newPerAddress: Int = 200,
    newInTotal: Int = 1000
)

object AccountSettings {
  private val log = Logger(getClass)

  def apply(config: Configuration): AccountSettings = {
    val c            = config.get[Configuration]("scalafiddle.accounts")
    val requireHttps = c.get[Boolean]("requireHttps")
    val asked        = c.get[Boolean]("enabled")
    val problems = Seq(
      // without it the browser would send the log in cookie over http too
      (requireHttps && !config.get[Boolean]("silhouette.authenticator.secureCookie")) ->
        "it needs silhouette.authenticator.secureCookie = true",
      // with keys that everybody knows, anybody can make a log in cookie
      Seq("signer", "crypter").exists(k => config.get[String](s"silhouette.authenticator.$k.key") == "[changeme]") ->
        "it needs keys of your own in silhouette.authenticator.signer.key and crypter.key"
    ).collect { case (true, text) => text }
    if (asked) problems.foreach(p => log.error(s"scalafiddle.accounts stays off: $p"))
    val safe = problems.isEmpty
    if (asked && safe && config.get[Seq[String]]("play.http.forwarded.trustedProxies").exists(_.endsWith("/0")))
      log.warn("play.http.forwarded.trustedProxies trusts everybody, so visitors can choose the address that the limits of scalafiddle.accounts count")
    AccountSettings(
      enabled = asked && safe,
      requireHttps = requireHttps,
      admins = c.get[Seq[String]]("admins").toSet,
      contact = c.get[String]("contact"),
      responsible = c.get[String]("responsible"),
      unusedDays = c.get[Int]("unusedDays"),
      failuresPerName = c.get[Int]("limits.failuresPerName"),
      failuresPerAddress = c.get[Int]("limits.failuresPerAddress"),
      newPerAddress = c.get[Int]("limits.newPerAddress"),
      newInTotal = c.get[Int]("limits.newInTotal")
    )
  }
}
