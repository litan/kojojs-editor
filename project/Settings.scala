import sbt._
import org.scalajs.sbtplugin.ScalaJSPlugin.autoImport._
import org.portablescala.sbtplatformdeps.PlatformDepsPlugin.autoImport._

/**
  * Application settings. Configure the build for your application here.
  * You normally don't have to touch the actual build definition after this.
  */
object Settings {

  /** The version of your application */
  val version = "1.1.0"

  /** Options for the scala compiler */
  val scalacOptions = Seq(
    "-Xlint",
    "-unchecked",
    "-deprecation",
    "-feature"
  )

  /** Declare global dependency versions here to avoid mismatches in multi part dependencies */
  object versions {
    val scalaJS      = "2.12.10" // the client
    val scala        = "2.13.18" // the server
    val jackson      = "2.18.13"
    val scalaDom     = "0.9.8"
    val scalajsReact = "1.0.0"
    val scalaCSS     = "0.5.3"
    val diode        = "1.1.2"
    val slick        = "3.5.2"
    val silhouette   = "10.0.4"
    val base64       = "0.2.6"
    val scalaParse   = "3.1.1"
    val scalatags    = "0.13.1"

    val jQuery   = "3.2.0"
    val semantic = "2.3.1"
    val ace      = "1.2.2"

    val react = "15.5.4"

  }

  /**
    * The server and the client talk JSON by autowire and upickle. The versions differ, since the client's are not made for
    * Scala 2.13, but what they send looks the same: see `WireFormatSpec`. upickle 4 writes Option differently.
    */
  val clientDependencies = Def.setting(
    Seq(
      "com.lihaoyi" %%% "autowire" % "0.2.6",
      "com.lihaoyi" %%% "upickle"  % "0.4.4"
    ))

  /** Dependencies only used by the JVM project */
  val jvmDependencies = Seq(
    "com.lihaoyi"                       %% "autowire"                   % "0.3.3",
    "com.lihaoyi"                       %% "upickle"                    % "3.3.1",
    "com.typesafe.slick"                %% "slick"                      % versions.slick,
    "com.typesafe.slick"                %% "slick-hikaricp"             % versions.slick,
    "org.postgresql"                    % "postgresql"                  % "42.7.15",
    "org.playframework.silhouette"      %% "play-silhouette"            % versions.silhouette,
    "org.playframework.silhouette"      %% "play-silhouette-crypto-jca" % versions.silhouette,
    "net.codingwell"                    %% "scala-guice"                % "6.0.0",
    "com.iheart"                        %% "ficus"                      % "1.5.2",
    "com.lihaoyi"                       %% "scalaparse"                 % versions.scalaParse,
    "com.lihaoyi"                       %% "scalatags"                  % versions.scalatags,
    "org.webjars"                       % "font-awesome"                % "4.6.3" % Provided,
    "org.webjars"                       % "Semantic-UI"                 % versions.semantic % Provided,
    // H2 2.x can't read database files written by 1.x
    "com.h2database"                    % "h2"                          % "1.4.195",
    "org.scalatest"                     %% "scalatest"                  % "3.2.19" % Test
  )

  /** Fixed versions of vulnerable transitive dependencies of the server */
  val securityOverrides = Seq(
    "com.fasterxml.jackson.core"       % "jackson-annotations"            % versions.jackson,
    "com.fasterxml.jackson.core"       % "jackson-core"                   % versions.jackson,
    "com.fasterxml.jackson.core"       % "jackson-databind"               % versions.jackson,
    "com.fasterxml.jackson.dataformat" % "jackson-dataformat-cbor"        % versions.jackson,
    "com.fasterxml.jackson.datatype"   % "jackson-datatype-jdk8"          % versions.jackson,
    "com.fasterxml.jackson.datatype"   % "jackson-datatype-jsr310"        % versions.jackson,
    "com.fasterxml.jackson.module"     % "jackson-module-parameter-names" % versions.jackson,
    "com.fasterxml.jackson.module"     %% "jackson-module-scala"          % versions.jackson,
    "com.google.guava"                 % "guava"                          % "33.7.2-jre"
  )

  /**
    * Transitive dependencies left out of the server. Play writes its session cookie as a JWT with jjwt, of which no version is
    * without known faults. We don't use that cookie, and application.conf asks for Play's older format.
    */
  val unusedDependencies = Seq(
    ExclusionRule("io.jsonwebtoken", "jjwt-impl"),
    ExclusionRule("io.jsonwebtoken", "jjwt-jackson")
  )

  /** Dependencies only used by the JS project (note the use of %%% instead of %%) */
  val scalajsDependencies = Def.setting(
    Seq(
      "com.github.japgolly.scalajs-react" %%% "core"        % versions.scalajsReact,
      "com.github.japgolly.scalajs-react" %%% "extra"       % versions.scalajsReact,
      "com.github.japgolly.scalacss"      %%% "ext-react"   % versions.scalaCSS,
      "io.suzaku"                         %%% "diode"       % versions.diode,
      "io.suzaku"                         %%% "diode-react" % versions.diode,
      "com.github.marklister"             %%% "base64"      % versions.base64,
      "org.scala-js"                      %%% "scalajs-dom" % versions.scalaDom
    ))

  /** Dependencies for external JS libs that are bundled into a single .js file according to dependency order */
  val jsDependencies = Def.setting(
    Seq(
      "org.webjars.bower" % "react"       % versions.react / "react-with-addons.js" minified "react-with-addons.min.js" commonJSName "React",
      "org.webjars.bower" % "react"       % versions.react / "react-dom.js" minified "react-dom.min.js" dependsOn "react-with-addons.js" commonJSName "ReactDOM",
      "org.webjars"       % "jquery"      % versions.jQuery / "jquery.js" minified "jquery.min.js",
      "org.webjars"       % "Semantic-UI" % versions.semantic / "semantic.js" minified "semantic.min.js" dependsOn "jquery.js"
    ))
}
