package scalafiddle.server.accounts

import java.sql.DriverManager

import org.apache.pekko.actor.{ActorSystem, Props}
import org.apache.pekko.pattern.ask
import org.apache.pekko.util.Timeout
import org.scalatest.BeforeAndAfterAll
import org.scalatest.matchers.should.Matchers
import org.scalatest.wordspec.AnyWordSpec
import play.api.Configuration
import play.silhouette.api.LoginInfo

import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.duration._
import scala.concurrent.{Await, Future}
import scala.io.Source
import scala.util.Try
import scalafiddle.server._
import scalafiddle.server.dao.Fiddle
import scalafiddle.server.models.User
import scalafiddle.shared.{FiddleData, FiddleId}

/** With the real Persistence actor, the in-memory database, and the table made by accounts.sql. */
class AccountServiceSpec extends AnyWordSpec with Matchers with BeforeAndAfterAll {
  implicit val timeout: Timeout = 15.seconds
  val system                    = ActorSystem("accounts-spec")

  val connection = DriverManager.getConnection("jdbc:h2:mem:tsql1;MODE=PostgreSQL;DB_CLOSE_DELAY=-1")
  private def sql(file: String) =
    Source.fromResource(file)(scala.io.Codec.UTF8).getLines().filterNot(_.trim.startsWith("--")).mkString("\n").split(";").map(_.trim).filter(_.nonEmpty)
  sql("tables.sql")
    .filter(s => s.startsWith("CREATE TABLE") && !s.contains("password_account"))
    .foreach(s => connection.createStatement().execute(s.replace("CREATE TABLE", "CREATE TABLE IF NOT EXISTS")))
  sql("accounts.sql").filterNot(_.startsWith("GRANT")).foreach(s => connection.createStatement().execute(s))

  val persistence = system.actorOf(Props(new Persistence(Configuration.from(Map("scalafiddle.dbConfig" -> "h2")))))
  val hasher      = new PasswordHasher(iterations = 1000)

  override def afterAll(): Unit = {
    Await.result(system.terminate(), 15.seconds)
    connection.close()
  }

  private def await[T](f: Future[T]): T = Await.result(f, 15.seconds)

  private class Site(settings: AccountSettings = AccountSettings(enabled = true), hasher: PasswordHasher = hasher) {
    @volatile var later = List.empty[() => Unit]
    @volatile var time = System.currentTimeMillis()
    val accounts       = new AccountService(settings, persistence, hasher, () => time, work => later ::= work)
    await(accounts.checkTable())
    def create(name: String, password: String = "grön-katt-7", from: String = "192.0.2.1") = await(accounts.create(name, password, from))
    def created(name: String): LoggedIn                                                    = create(name).fold(fail(_), identity)
    def logIn(name: String, password: String = "grön-katt-7", from: String = "192.0.2.1")  = await(accounts.logIn(name, password, from))
    def who(in: LoggedIn): Option[User]                                                    = await(accounts.retrieve(in.cookieInfo))
  }

  private def save(user: Option[User]): FiddleId =
    await(new ApiService(persistence, user, Nil).save(FiddleData("n", "", "code", Nil, Nil, "2.13", None))).fold(fail(_), identity)
  private def saved(id: FiddleId) = await((persistence ? FindFiddle(id.id, id.version)).mapTo[Try[Fiddle]]).toOption
  private def count(table: String, where: String) = {
    val r = connection.createStatement().executeQuery(s"""SELECT COUNT(*) FROM "$table" WHERE $where""")
    r.next(); r.getInt(1)
  }

  "An account" should {
    "be created, logged in to and recognized by its cookie" in {
      val s  = new Site
      val in = s.created("Åsa_1")
      s.who(in).flatMap(_.name) shouldBe Some("Åsa_1")
      s.logIn("åSA_1").map(_.user.userID) shouldBe Right(in.user.userID)
      count("password_account", s""""user_id" = '${in.user.userID}' AND "password_hash" LIKE 'pbkdf2-sha256$$%'""") shouldBe 1
    }
    "not take a name that is taken, also when two ask at once" in {
      val s = new Site
      s.created("dubbel")
      s.create("Dubbel") shouldBe Left("account.error.nameTaken")
      val both = await(Future.sequence(Seq("samtidig", "Samtidig").map(n => s.accounts.create(n, "grön-katt-7", "192.0.2.1"))))
      both.count(_.isRight) shouldBe 1
      both should contain(Left("account.error.nameTaken"))
      count("user", """LOWER("full_name") = 'samtidig'""") shouldBe 1
    }
    "say the same for a wrong name as for a wrong password" in {
      val s = new Site
      s.created("riktig")
      s.logIn("riktig", "fel-lösenord") shouldBe Left("account.error.wrong")
      s.logIn("finns-inte") shouldBe Left("account.error.wrong")
    }
    "not be reached with a made up cookie" in {
      val s  = new Site
      val in = s.created("kaka")
      for (key <- Seq(in.user.userID, in.user.userID + "#1", in.user.userID + "#", "#0", "", in.user.userID + "#0#0"))
        withClue(key)(await(s.accounts.retrieve(LoginInfo("password", key))) shouldBe None)
    }
  }

  "Guessing" should {
    "be stopped after ten attempts at a name, also many at once and with the right password, for 15 minutes" in {
      val s = new Site
      s.created("gissad")
      val tries = await(Future.sequence((1 to 30).map(i => s.accounts.logIn("gissad", s"gissning-$i", s"192.0.2.$i"))))
      tries.count(_ == Left("account.error.wrong")) shouldBe 10
      tries.count(_ == Left("account.error.tooMany")) shouldBe 20
      s.logIn("gissad") shouldBe Left("account.error.tooMany")
      s.time += 15.minutes.toMillis
      s.logIn("gissad").isRight shouldBe true
    }
    "be stopped for an address that tries many names, while log ins that work don't count" in {
      val s = new Site(AccountSettings(enabled = true, failuresPerAddress = 5))
      s.created("klasskamrat")
      (1 to 20).foreach(_ => s.logIn("klasskamrat").isRight shouldBe true)
      (1 to 5).foreach(i => s.logIn(s"namn-$i") shouldBe Left("account.error.wrong"))
      s.logIn("klasskamrat") shouldBe Left("account.error.tooMany")
      s.logIn("klasskamrat", from = "192.0.2.77").isRight shouldBe true
    }
    "not count when we have no time to look, and one address can't fill the queue" in {
      val slow = new Site(hasher = new PasswordHasher(iterations = 100000, threads = 1))
      slow.created("köad")
      slow.created("granne")
      val many    = Future.sequence((1 to 200).map(_ => slow.accounts.logIn("köad", "grön-katt-7", "192.0.2.1")))
      val next    = slow.accounts.logIn("granne", "grön-katt-7", "192.0.2.2")
      val results = await(many)
      await(next).isRight shouldBe true
      results.count(_ == Left("account.error.wrong")) shouldBe 0
      results.count(_.isRight) should (be > 0 and be <= AccountService.MaxWaiting)
      slow.logIn("köad").isRight shouldBe true
    }
    "not work through the page for changing the password either" in {
      val s  = new Site
      val in = s.created("bytare")
      (1 to 10).foreach(i => await(s.accounts.changePassword(in.user, s"gissning-$i", "blå-hund-88", "192.0.2.1")) shouldBe Left("account.error.wrong"))
      await(s.accounts.deleteOwn(in.user, "grön-katt-7", "192.0.2.1")) shouldBe Left("account.error.tooMany")
      s.who(in) should not be None
    }
  }

  "New accounts" should {
    "be limited for each address and in total" in {
      val s = new Site(AccountSettings(enabled = true, newPerAddress = 2, newInTotal = 3))
      s.created("ny-a"); s.created("ny-b")
      s.create("ny-c") shouldBe Left("account.error.tooManyNew")
      s.create("ny-c", from = "192.0.2.2").isRight shouldBe true
      s.create("ny-d", from = "192.0.2.3") shouldBe Left("account.error.tooManyNew")
    }
  }

  "A new password" should {
    "end the other sessions and replace the old one" in {
      val s     = new Site
      val first = s.created("lösen-byte")
      val now   = await(s.accounts.changePassword(first.user, "grön-katt-7", "blå-hund-88", "192.0.2.1")).fold(fail(_), identity)
      s.who(first) shouldBe None
      s.who(now) should not be None
      s.logIn("lösen-byte") shouldBe Left("account.error.wrong")
      s.logIn("lösen-byte", "blå-hund-88").isRight shouldBe true
    }
    "be set by an administrator, as a temporary one, and let the user in at once" in {
      val s  = new Site
      val in = s.created("glömsk")
      (1 to 10).foreach(i => s.logIn("glömsk", s"gissning-$i"))
      val temporary = await(s.accounts.resetPassword(in.user.userID))
      s.who(in) shouldBe None
      val again = s.logIn("glömsk", temporary).fold(fail(_), identity)
      again.temporaryPassword shouldBe true
      await(s.accounts.changePassword(again.user, temporary, "blå-hund-88", "192.0.2.1")).map(_.temporaryPassword) shouldBe Right(false)
      s.logIn("glömsk", "blå-hund-88").map(_.temporaryPassword) shouldBe Right(false)
    }
  }

  "A change of password" should {
    "lose against an administrator's in the meantime" in {
      val s  = new Site
      val in = s.created("kapad")
      def change(session: Int) =
        await((persistence ? RunInTransaction(_.changePassword(in.user.userID, session, "tjuvens"))).mapTo[Try[Int]]).get
      val temporary = await(s.accounts.resetPassword(in.user.userID))
      change(session = 0) shouldBe 0
      s.logIn("kapad", temporary).isRight shouldBe true
      change(session = 1) shouldBe 1
    }
  }

  "A closed account" should {
    "not be used until it is opened, and then with a new log in" in {
      val s  = new Site
      val in = s.created("stängd")
      await(s.accounts.setDisabled(in.user.userID, disabled = true))
      s.who(in) shouldBe None
      s.logIn("stängd") shouldBe Left("account.error.disabled")
      s.logIn("stängd", "fel-lösenord") shouldBe Left("account.error.wrong")
      await(s.accounts.setDisabled(in.user.userID, disabled = false))
      s.who(in) shouldBe None
      s.logIn("stängd").isRight shouldBe true
    }
  }

  "Remove everything" should {
    "take the account, its programs and who opened what, and nothing else" in {
      val s     = new Site
      val in    = s.created("raderad")
      val other = s.created("kvar")
      val mine  = save(Some(in.user))
      val fork = await(new ApiService(persistence, Some(other.user), Nil).fork(FiddleData("n", "", "code", Nil, Nil, "2.13", None), mine.id, 0))
        .fold(fail(_), identity)
      val anonymous = save(None)
      await(persistence ? AddAccess(fork.id, 0, Some(in.user.userID), embedded = false, "192.0.2.1"))
      await(persistence ? AddAccess(fork.id, 0, Some(other.user.userID), embedded = false, "192.0.2.1"))

      await(s.accounts.deleteOwn(in.user, "fel-lösenord", "192.0.2.1")) shouldBe Left("account.error.wrong")
      saved(mine) should not be None
      await(s.accounts.deleteOwn(in.user, "grön-katt-7", "192.0.2.1")) shouldBe Right(())

      // a program that was being saved at the same moment
      val late = save(Some(in.user))
      s.later.foreach(_())
      Iterator.continually { Thread.sleep(20); saved(late) }.take(200).find(_.isEmpty) shouldBe Some(None)

      s.who(in) shouldBe None
      saved(mine) shouldBe None
      saved(fork).map(_.user) shouldBe Some(other.user.userID)
      saved(anonymous) should not be None
      s.who(other) should not be None
      count("user", s""""user_id" = '${in.user.userID}'""") shouldBe 0
      count("access", s""""user_id" = '${in.user.userID}'""") shouldBe 0
      count("access", s""""user_id" = '${other.user.userID}'""") shouldBe 1
      count("access", s""""fiddle_id" = '${fork.id}'""") shouldBe 2
      // somebody else may take the name, and gets nothing of the old account
      s.created("raderad").user.userID should not be in.user.userID
    }
    "work for a GitHub user, who has no password here" in {
      val s    = new Site
      val user = User("gh-1", LoginInfo("github", "4242"), None, None, Some("G H"), None, None, activated = true)
      await(persistence ? AddUser(user))
      val mine = save(Some(user))
      await(s.accounts.deleteOwn(user, "", "192.0.2.1")) shouldBe Right(())
      saved(mine) shouldBe None
      count("user", """"user_id" = 'gh-1'""") shouldBe 0
    }
  }

  "Unused accounts" should {
    "be removed after 400 days with their programs, but not GitHub users, administrators or those in use" in {
      val before        = new Site
      val Seq(a, b, c)  = Seq("oanvänd", "använd", "chef").map(before.created)
      val github        = User("gh-2", LoginInfo("github", "4343"), None, None, Some("Old One"), None, None, activated = true)
      await(persistence ? AddUser(github))
      val program = save(Some(a.user))
      val others  = Seq(save(Some(b.user)), save(Some(github)), save(None))
      val s       = new Site(AccountSettings(enabled = true, admins = Set(AccountService.adminId(c.user))))
      s.time = before.time + 399.days.toMillis
      await(s.accounts.removeUnused()) shouldBe 0
      s.who(b) should not be None // using it counts, also without a new log in
      Iterator.continually { Thread.sleep(20); count("password_account", s""""last_used" = ${s.time}""") }.take(200).find(_ == 1) shouldBe Some(1)
      s.time = before.time + 401.days.toMillis
      await(s.accounts.removeUnused()) should be >= 1
      s.who(a) shouldBe None
      s.who(b) should not be None
      s.who(c) should not be None
      saved(program) shouldBe None
      others.foreach(o => saved(o) should not be None)
      count("user", s""""user_id" = '${a.user.userID}'""") shouldBe 0
      count("user", """"user_id" = 'gh-2'""") shouldBe 1
    }
  }

  "Removal of unused accounts" should {
    "take a few at a time, and none that was used after all" in {
      val before = new Site
      val ids    = (1 to 25).map(i => before.created(f"gammal-$i%02d").user.userID)
      def left   = count("password_account", s""""user_id" IN (${ids.map(i => s"'$i'").mkString(",")})""")
      val s      = new Site
      s.time = before.time + 401.days.toMillis
      await((persistence ? RunInTransaction(_.deleteUnused(ids.last, 0))).mapTo[Try[Boolean]]).get shouldBe false
      await(s.accounts.removeUnused()) shouldBe AccountService.MaxRemoved
      left should be >= 5
      Iterator.continually(await(s.accounts.removeUnused())).takeWhile(_ > 0).foreach(_ => ())
      left shouldBe 0
    }
  }

  "An administrator" should {
    "be one that the settings name" in {
      val a = new Site().created("vanlig")
      val s = new Site(AccountSettings(enabled = true, admins = Set(AccountService.adminId(a.user))))
      s.accounts.isAdmin(a.user) shouldBe true
      s.accounts.isAdmin(s.created("annan").user) shouldBe false
    }
    "find accounts by a part of the name, taken literally" in {
      val s = new Site
      s.created("Sök_Mig")
      s.created("SökXMig")
      await(s.accounts.search("k_m")).map(_._1.name) shouldBe Seq(Some("Sök_Mig"))
      s.created("İnci_1")
      await(s.accounts.search("inci")).map(_._1.name) shouldBe Seq(Some("İnci_1"))
      await(s.accounts.search("İNCİ")).map(_._1.name) shouldBe Seq(Some("İnci_1"))
      await(s.accounts.search("%")) shouldBe Nil
      await(s.accounts.search(" ")) shouldBe Nil
    }
  }

  "Accounts that are off" should {
    "never ask the database" in {
      val nobody   = system.actorOf(Props(new org.apache.pekko.actor.Actor { def receive = { case m => fail(s"asked for $m") } }))
      val accounts = new AccountService(AccountSettings(enabled = false), nobody, hasher, () => 0L, _ => ())
      accounts.isOn shouldBe false
      await(accounts.retrieve(LoginInfo("password", "x#0"))) shouldBe None
      await(accounts.removeUnused()) shouldBe 0
    }
  }
}
