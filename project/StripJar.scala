import java.io.{BufferedOutputStream, FileOutputStream}
import java.util.zip.{ZipEntry, ZipFile, ZipOutputStream}

import sbt._

import scala.collection.JavaConverters._

object StripJar {

  /** Copies a jar without the entries below `prefix`. Fails if there are none, so a changed jar is noticed. */
  def apply(jar: File, prefix: String, out: File): File = {
    IO.createDirectory(out.getParentFile)
    val in  = new ZipFile(jar)
    val zip = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(out)))
    try {
      val (dropped, kept) = in.entries.asScala.toList.partition(_.getName.startsWith(prefix))
      if (dropped.isEmpty) sys.error(s"$jar has no $prefix")
      kept.foreach { e =>
        val copy = new ZipEntry(e.getName)
        copy.setTime(e.getTime)
        zip.putNextEntry(copy)
        if (!e.isDirectory) IO.transfer(in.getInputStream(e), zip)
        zip.closeEntry()
      }
    } finally {
      zip.close()
      in.close()
    }
    out
  }
}
