package scalafiddle.server.accounts

import java.sql.SQLException
import java.util.UUID
import java.util.concurrent.RejectedExecutionException
import javax.inject.{Inject, Named}

import org.apache.pekko.actor.{ActorRef, ActorSystem}
import org.apache.pekko.pattern.ask
import org.apache.pekko.util.Timeout
import play.api.{Environment, Logger, Mode}
import play.silhouette.api.LoginInfo
import slick.dbio.DBIO

import scala.concurrent.duration._
import scala.concurrent.{Await, ExecutionContext, Future}
import scala.util.{Failure, Success, Try}
import scalafiddle.server.RunInTransaction
import scalafiddle.server.dao.{FiddleDAL, PasswordAccount}
import scalafiddle.server.models.User

/** An account that somebody has just logged in to. */
case class LoggedIn(user: User, session: Int, temporaryPassword: Boolean) {

  /** For the log in cookie: whose it is, and which of the account's sessions. */
  def cookieInfo: LoginInfo = LoginInfo(AccountService.Provider, s"${user.userID}#$session")
}

object AccountService {
  val Provider = "password"

  /** Removed at most in one run, the oldest first: if the clock is wrong, there is time to notice. */
  val MaxRemoved = 20

  /** Passwords that one address can have waiting to be checked. A whole class may log in at once. */
  val MaxWaiting = 40

  /** The id of a user in `scalafiddle.accounts.admins`. */
  def adminId(user: User): String = s"${user.loginInfo.providerID}:${user.loginInfo.providerKey}"
}

/**
  * Accounts with a user name and a password, and removal of accounts of all kinds.
  *
  * A `Left` holds the key of a message for the user. Names never go to the log.
  */
class AccountService(val settings: AccountSettings,
                     persistence: ActorRef,
                     hasher: PasswordHasher,
                     now: () => Long,
                     soon: (() => Unit) => Unit)(implicit ec: ExecutionContext) {
  import AccountService._

  @Inject()
  def this(settings: AccountSettings, @Named("persistence") persistence: ActorRef, system: ActorSystem, env: Environment)(
      implicit ec: ExecutionContext) = {
    this(settings, persistence, new PasswordHasher, () => System.currentTimeMillis(), work => {
      system.scheduler.scheduleOnce(1.minute)(work())
      ()
    })
    if (settings.enabled) {
      if (env.mode != Mode.Prod) Await.ready(createTable(), 30.seconds)
      Await.ready(checkTable(), 30.seconds)
      system.scheduler.scheduleWithFixedDelay(10.minutes, 24.hours)(() => removeUnused())
    }
  }

  private implicit val timeout: Timeout = Timeout(15.seconds)
  private val log                       = Logger(getClass)

  private val failuresPerName    = new Limiter(settings.failuresPerName, 15.minutes.toMillis, now)
  private val failuresPerAddress = new Limiter(settings.failuresPerAddress, 15.minutes.toMillis, now)
  private val newPerAddress      = new Limiter(settings.newPerAddress, 1.hour.toMillis, now)
  private val newInTotal         = new Limiter(settings.newInTotal, 24.hours.toMillis, now)

  private val waiting            = new Limiter(MaxWaiting, Long.MaxValue / 4, now)

  @volatile private var tableFound = false
  @volatile private var tableAsked = 0L

  /** Turned on, and the table is there. If not, we look again at most every ten seconds. */
  def isOn: Boolean = settings.enabled && {
    if (!tableFound && now() - tableAsked > 10000) checkTable()
    tableFound
  }

  def checkTable(): Future[Unit] = {
    tableAsked = now()
    run(_.findAccount("")).transform {
      case Success(_) => tableFound = true; Success(())
      case Failure(e) =>
        log.error(s"scalafiddle.accounts is on, but the database can't be used for it. Has accounts.sql been run? ${e.getMessage}")
        Success(())
    }
  }

  private def createTable(): Future[Unit] =
    run(_.findAccount("")).map(_ => ()).recoverWith {
      case _ =>
        run { dal =>
          import dal.driver.api._
          dal.passwordAccounts.schema.create
        }
    }

  def isAdmin(user: User): Boolean = isOn && settings.admins(adminId(user))

  def hasPassword(user: User): Boolean = user.loginInfo.providerID == Provider

  private def run[T](action: FiddleDAL => DBIO[T]): Future[T] =
    ask(persistence, RunInTransaction(action)).mapTo[Try[T]].flatMap(Future.fromTry)

  /** So many log ins at once that the queue is full: a message rather than a fault. */
  private def orBusy[T](result: => Future[Either[String, T]]): Future[Either[String, T]] =
    result.recover { case _: RejectedExecutionException => Left("account.error.busy") }

  /** Slow work with a password. One address can't fill the queue for everybody else. */
  private def slowly[T](address: String)(work: => Future[T]): Future[T] = {
    val from = Limiter.addressKey(address)
    if (waiting.tryAcquire(from)) work.andThen { case _ => waiting.release(from) }
    else Future.failed(new RejectedExecutionException("too many from one address"))
  }

  def create(name: String, password: String, address: String): Future[Either[String, LoggedIn]] = orBusy {
    val key = Names.key(name)
    Names.nameError(name).orElse(Names.passwordError(name, password)) match {
      case Some(error) => Future.successful(Left(error))
      case None =>
        run(_.findAccountByName(key)).flatMap {
          case Some(_) => Future.successful(Left("account.error.nameTaken"))
          case None if !newPerAddress.tryAcquire(Limiter.addressKey(address)) || !newInTotal.tryAcquire("") =>
            Future.successful(Left("account.error.tooManyNew"))
          case None =>
            slowly(address)(hasher.hash(password)).flatMap { hash =>
              val id      = UUID.randomUUID().toString
              val user    = User(id, LoginInfo(Provider, id), None, None, Some(Names.clean(name)), None, None, activated = true)
              val account = PasswordAccount(id, key, hash, temporary = false, 0, now(), now(), disabled = false)
              run(_.insertAccount(user, account)).map { _ =>
                log.info("An account was created")
                Right(LoggedIn(user, 0, temporaryPassword = false))
              }.recover {
                // somebody else took the name in the meantime
                case e: SQLException if e.getSQLState == "23505" => Left("account.error.nameTaken")
              }
            }
        }
    }
  }

  def logIn(name: String, password: String, address: String): Future[Either[String, LoggedIn]] = {
    val key = Names.key(name)
    // a name that can't exist is not worth a question
    val account =
      if (Names.nameError(name).isDefined) Future.successful(Left("account.error.wrong"))
      else checked(key, password, address)(run(_.findAccountByName(key)))
    account.flatMap {
      case Left(error)                        => Future.successful(Left(error))
      case Right(account) if account.disabled => Future.successful(Left("account.error.disabled"))
      case Right(account) =>
        run { dal =>
          dal.setLastUsed(account.userId, now()).andThen(dal.findUser(account.userId))
        }.map {
          case Some(user) => Right(LoggedIn(user, account.session, account.temporary))
          case None       => Left("account.error.wrong")
        }
    }
  }

  /** The account, if the password is right. Wrong ones count against the name and the address. */
  private def checked(nameKey: String, password: String, address: String)(
      find: => Future[Option[PasswordAccount]]): Future[Either[String, PasswordAccount]] = orBusy {
    val from = Limiter.addressKey(address)
    if (password.length > Names.MaxPassword) Future.successful(Left("account.error.wrong"))
    else if (!failuresPerAddress.tryAcquire(from)) Future.successful(Left("account.error.tooMany"))
    else if (!failuresPerName.tryAcquire(nameKey)) {
      failuresPerAddress.release(from)
      Future.successful(Left("account.error.tooMany"))
    } else
      find
        .flatMap(account => slowly(address)(hasher.check(password, account.map(_.passwordHash))).map(ok => account.filter(_ => ok)))
        .andThen {
          // only wrong passwords count: not right ones, nor when we had no time to look
          case Success(None) =>
          case _ =>
            failuresPerAddress.release(from)
            failuresPerName.release(nameKey)
        }
        .map(_.toRight("account.error.wrong"))
  }

  private def checkedUser(user: User, password: String, address: String): Future[Either[String, PasswordAccount]] =
    run(_.findAccount(user.userID)).flatMap {
      case Some(account) => checked(account.nameKey, password, address)(Future.successful(Some(account)))
      case None          => Future.successful(Left("account.error.wrong"))
    }

  /** Ends the account's other sessions. */
  def changePassword(user: User, current: String, password: String, address: String): Future[Either[String, LoggedIn]] = orBusy {
    Names.passwordError(user.name.getOrElse(""), password) match {
      case Some(error) => Future.successful(Left(error))
      case None =>
        checkedUser(user, current, address).flatMap {
          case Left(error) => Future.successful(Left(error))
          case Right(account) =>
            slowly(address)(hasher.hash(password)).flatMap { hash =>
              // not if somebody else, such as an administrator, has changed it in the meantime
              run(_.changePassword(user.userID, account.session, hash)).map {
                case 1 => Right(LoggedIn(user, account.session + 1, temporaryPassword = false))
                case _ => Left("account.error.wrong")
              }
            }
        }
    }
  }

  /** The user of a log in cookie, unless the account is closed or that session has ended. */
  def retrieve(cookieInfo: LoginInfo): Future[Option[User]] =
    if (!isOn) Future.successful(None)
    else
      cookieInfo.providerKey.split('#') match {
        case Array(id, session) =>
          run(dal => dal.findAccount(id).zip(dal.findUser(id))).map {
            case (Some(account), Some(user)) if !account.disabled && account.session.toString == session =>
              if (now() - account.lastUsed > 1.day.toMillis) run(_.setLastUsed(id, now()))
              Some(user)
            case _ => None
          }.recover {
            case e =>
              log.error("Can't look up an account", e)
              None
          }
        case _ => Future.successful(None)
      }

  /** Removes the account and all its programs, for good. A user with a password must give it. */
  def deleteOwn(user: User, password: String, address: String): Future[Either[String, Unit]] =
    if (hasPassword(user))
      checkedUser(user, password, address).flatMap {
        case Left(error) => Future.successful(Left(error))
        case Right(_)    => deleteAll(user.userID).map(Right(_))
      } else deleteAll(user.userID).map(Right(_))

  private def deleteAll(userId: String): Future[Unit] = {
    def delete() = run(dal => dal.deletePrograms(userId).andThen(dal.deleteUser(userId)))
    delete().map { _ =>
      log.info("An account and its programs were removed")
      // and what was being saved at the same moment
      soon(() => delete().failed.foreach(e => log.error("Can't remove what was saved during a removal", e)))
    }
  }

  /** Removes accounts with a password that nobody has used for long, and their programs. */
  def removeUnused(): Future[Int] =
    if (!isOn || settings.unusedDays <= 0) Future.successful(0)
    else {
      val before = now() - settings.unusedDays.days.toMillis
      run(_.findUnusedAccounts(before))
        .map(_.filterNot(id => settings.admins(s"$Provider:$id")))
        .flatMap { ids =>
          if (ids.size > MaxRemoved)
            log.warn(s"${ids.size} accounts are unused since ${settings.unusedDays} days. $MaxRemoved are removed now and the rest later. Is the clock right?")
          ids.take(MaxRemoved).foldLeft(Future.successful(0)) { (done, id) =>
            done.flatMap(n => run(_.deleteUnused(id, before)).map(removed => if (removed) n + 1 else n))
          }
        }
        .transform {
          case Success(n) =>
            if (n > 0) log.info(s"$n unused accounts were removed")
            Success(n)
          case Failure(e) =>
            log.error("Can't remove unused accounts", e)
            Failure(e)
        }
    }

  // For administrators. The caller checks isAdmin

  def search(text: String): Future[Seq[(User, Option[PasswordAccount])]] =
    if (text.trim.isEmpty) Future.successful(Nil) else run(_.searchUsers(text.trim.filterNot(_.isControl), Names.key(text).filterNot(_.isControl), 50))

  /** Sets a new password, which is shown once. */
  def resetPassword(userId: String): Future[String] = {
    val password = PasswordHasher.random()
    for {
      hash <- hasher.hash(password)
      name <- run(dal => dal.setPassword(userId, hash, temporary = true).andThen(dal.findAccount(userId)))
    } yield {
      name.foreach(a => failuresPerName.clear(a.nameKey))
      password
    }
  }

  def setDisabled(userId: String, disabled: Boolean): Future[Unit] = run(_.setDisabled(userId, disabled))

  def deleteByAdmin(userId: String): Future[Unit] = deleteAll(userId)
}
