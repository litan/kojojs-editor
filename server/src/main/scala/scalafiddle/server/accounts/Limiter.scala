package scalafiddle.server.accounts

import java.net.{Inet6Address, InetAddress}

import scala.collection.mutable
import scala.util.Try

/** At most `max` per key in each window of time. Kept in memory, so a restart starts over. */
class Limiter(max: Int, windowMillis: Long, now: () => Long, maxKeys: Int = 100000) {
  private case class Window(start: Long, count: Int)
  // in the order the windows began
  private val windows = mutable.LinkedHashMap.empty[String, Window]

  /** Counts one, unless the limit is reached. Call it before the work, so that many at once can't slip through. */
  def tryAcquire(key: String): Boolean = synchronized {
    removeOld()
    val w = windows.getOrElse(key, Window(now(), 0))
    if (w.count >= max) false
    else {
      windows(key) = w.copy(count = w.count + 1)
      true
    }
  }

  /** Takes back one that should not count. */
  def release(key: String): Unit = synchronized {
    windows.get(key).foreach(w => if (w.count <= 1) windows.remove(key) else windows(key) = w.copy(count = w.count - 1))
  }

  def clear(key: String): Unit = synchronized(windows.remove(key))

  private def removeOld(): Unit =
    while (windows.headOption.exists { case (_, w) => w.start + windowMillis <= now() || windows.size > maxKeys })
      windows.remove(windows.head._1)
}

object Limiter {

  /** One visitor usually has a whole /64 of IPv6 addresses. */
  def addressKey(address: String): String =
    if (!address.contains(':')) address
    else
      Try(InetAddress.getByName(address)).toOption match {
        case Some(a: Inet6Address) => a.getAddress.take(8).map(b => f"$b%02x").mkString + "/64"
        case Some(a)               => a.getHostAddress
        case None                  => address
      }
}
