import sbt._
import com.typesafe.sbt.web.PathMapping
import com.typesafe.sbt.web.pipeline.Pipeline

/** Removes imports of remote style sheets (Google Fonts, from Semantic UI) from our CSS, and fails if any remote address is left. */
object LocalFonts {
  val localFonts = taskKey[Pipeline.Stage]("Remove imports of remote style sheets")

  def stage(dir: File): Pipeline.Stage = (mappings: Seq[PathMapping]) =>
    mappings.map {
      case (file, path) if path.matches("stylesheets/main.*\\.css") =>
        val css = IO.read(file).replaceAll("""@import\s+url\(['"]?(https?:)?//[^)]*\);?""", "")
        if (css.matches("""(?s).*url\(['"]?(https?:)?//.*""")) sys.error(s"$path still loads something from another site")
        val out = dir / path
        IO.write(out, css)
        out -> path
      case other => other
    }
}
