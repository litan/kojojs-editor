package scalafiddle.client

import org.scalajs.dom

import scala.scalajs.js
import scala.util.Try
import scalafiddle.shared.{FiddleData, FiddleId, FiddleVersions, Library}

/**
  * The programs in My fiddles that were saved without log in: the browser remembers which programs were saved in it.
  * Only the list is here. The programs are on the server, where anybody with the link can open them.
  *
  * Without localStorage, or with something unexpected in it, the list is empty. Saving works anyway.
  */
object LocalFiddles {
  private val StorageKey = "kojo.myFiddles"
  private val MaxSize    = 500

  /** Latest change first. */
  def list(): Seq[FiddleVersions] =
    Try {
      val stored = Option(dom.window.localStorage.getItem(StorageKey)).getOrElse("[]")
      js.JSON.parse(stored).asInstanceOf[js.Array[js.Dynamic]].toList.flatMap(entry => Try(fromJson(entry)).toOption)
    }.getOrElse(Nil)

  def remember(id: FiddleId, fiddle: FiddleData): Unit = {
    val saved =
      FiddleVersions(id.id, fiddle.name, fiddle.libraries.map(Library.stringify), id.version, System.currentTimeMillis())
    // read again just before writing: other tabs save too
    write((saved +: list().filterNot(_.id == id.id)).take(MaxSize))
  }

  def clear(): Unit = Try(dom.window.localStorage.removeItem(StorageKey))

  private def write(fiddles: Seq[FiddleVersions]): Unit =
    Try(dom.window.localStorage.setItem(StorageKey, js.JSON.stringify(js.Array(fiddles.map(toJson): _*))))

  private def toJson(f: FiddleVersions): js.Any =
    js.Dynamic.literal(
      id = f.id,
      name = f.name,
      libraries = js.Array(f.libraries: _*),
      latestVersion = f.latestVersion,
      updated = f.updated.toDouble
    )

  private def fromJson(entry: js.Dynamic): FiddleVersions =
    FiddleVersions(
      entry.id.asInstanceOf[String],
      entry.name.asInstanceOf[String],
      entry.libraries.asInstanceOf[js.Array[String]].toList,
      entry.latestVersion.asInstanceOf[Int],
      entry.updated.asInstanceOf[Double].toLong
    )
}
