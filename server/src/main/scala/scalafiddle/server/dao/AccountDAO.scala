package scalafiddle.server.dao

import scala.concurrent.ExecutionContext
import scalafiddle.server.models.User

/**
  * What is stored about an account with a password, besides its row in "user".
  *
  * @param nameKey The user name in the form that must be unique, see `Names.key`.
  * @param temporary The password was set by an administrator.
  * @param session Raised to end all sessions of the account, since the log in cookie itself can't be taken back.
  * @param lastUsed When the account was last used, to within a day.
  */
case class PasswordAccount(
    userId: String,
    nameKey: String,
    passwordHash: String,
    temporary: Boolean,
    session: Int,
    created: Long,
    lastUsed: Long,
    disabled: Boolean
)

trait AccountDAO { self: DriverComponent with FiddleDAO with UserDAO with AccessDAO =>

  import driver.api._

  class PasswordAccounts(tag: Tag) extends Table[PasswordAccount](tag, "password_account") {
    def userId       = column[String]("user_id", O.PrimaryKey)
    def nameKey      = column[String]("name_key", O.Unique)
    def passwordHash = column[String]("password_hash")
    def temporary    = column[Boolean]("temporary")
    def session      = column[Int]("session")
    def created      = column[Long]("created")
    def lastUsed     = column[Long]("last_used")
    def disabled     = column[Boolean]("disabled")

    def * =
      (userId, nameKey, passwordHash, temporary, session, created, lastUsed, disabled) <> (PasswordAccount.tupled, PasswordAccount.unapply)
  }

  val passwordAccounts = TableQuery[PasswordAccounts]

  def insertAccount(user: User, account: PasswordAccount) =
    DBIO.seq(insert(user), passwordAccounts += account)

  def findAccount(userId: String) =
    passwordAccounts.filter(_.userId === userId).result.headOption

  def findAccountByName(nameKey: String) =
    passwordAccounts.filter(_.nameKey === nameKey).result.headOption

  /** A new password also ends the sessions there are. */
  def setPassword(userId: String, hash: String, temporary: Boolean) =
    DBIO.seq(
      passwordAccounts.filter(_.userId === userId).map(a => (a.passwordHash, a.temporary)).update((hash, temporary)),
      endSessions(userId)
    )

  /** The user's own change, if nothing has ended session number `session` since the old password was checked. */
  def changePassword(userId: String, session: Int, hash: String) =
    passwordAccounts
      .filter(a => a.userId === userId && a.session === session && !a.disabled)
      .map(a => (a.passwordHash, a.temporary, a.session))
      .update((hash, false, session + 1))

  def setDisabled(userId: String, disabled: Boolean) =
    DBIO.seq(passwordAccounts.filter(_.userId === userId).map(_.disabled).update(disabled), endSessions(userId))

  private def endSessions(userId: String) =
    sqlu"""UPDATE "password_account" SET "session" = "session" + 1 WHERE "user_id" = $userId"""

  def setLastUsed(userId: String, time: Long) =
    passwordAccounts.filter(_.userId === userId).map(_.lastUsed).update(time)

  /** Users with this text in their name, and their accounts if they have a password. */
  def searchUsers(text: String, nameKey: String, max: Int) =
    users
      .joinLeft(passwordAccounts)
      .on(_.userID === _.userId)
      .filter {
        case (user, account) =>
          user.fullName.toLowerCase.like(s"%${likeText(text.toLowerCase)}%", '\\') ||
            account.map(_.nameKey).like(s"%${likeText(nameKey)}%", '\\').getOrElse(false)
      }
      .sortBy(_._1.fullName)
      .take(max)
      .result

  private def likeText(text: String) = text.replaceAll("""([\\%_])""", """\\$1""")

  /** The user, the password and who opened what, but not the programs. */
  def deleteUser(userId: String) =
    DBIO.seq(
      accesses.filter(_.userId === userId).map(_.userId).update(None),
      passwordAccounts.filter(_.userId === userId).delete,
      users.filter(_.userID === userId).delete
    )

  /** All versions of all programs that the user has saved. Copies by others are programs of their own. */
  def deletePrograms(userId: String) =
    fiddles.filter(_.user === userId).delete

  def findUnusedAccounts(before: Long) =
    passwordAccounts.filter(_.lastUsed < before).sortBy(_.lastUsed).map(_.userId).result

  /** The account and its programs, unless it has been used after all. */
  def deleteUnused(userId: String, before: Long)(implicit ec: ExecutionContext) =
    passwordAccounts.filter(a => a.userId === userId && a.lastUsed < before).delete.flatMap {
      case 1 => deletePrograms(userId).andThen(deleteUser(userId)).map(_ => true)
      case _ => DBIO.successful(false)
    }
}
