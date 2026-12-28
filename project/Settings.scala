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
    val scala        = "2.12.10"
    val scalatest    = "3.0.3"
    val scalaDom     = "0.9.8"
    val scalajsReact = "1.0.0"
    val scalaCSS     = "0.5.3"
    val autowire     = "0.2.6"
    val booPickle    = "1.2.4"
    val diode        = "1.1.2"
    val uTest        = "0.4.3"
    val upickle      = "0.4.4"
    val slick        = "3.2.0"
    val silhouette   = "5.0.1"
    val kamon        = "0.6.7"
    val base64       = "0.2.6"
    val scalaParse   = "0.4.3"
    val scalatags    = "0.6.7"

    val jQuery   = "3.2.0"
    val semantic = "2.3.1"
    val ace      = "1.2.2"

    val react = "15.5.4"

    val scalaJsScripts = "1.1.0"
  }

  /**
    * These dependencies are shared between JS and JVM projects
    * the special %%% function selects the correct version for each project
    */
  val sharedDependencies = Def.setting(
    Seq(
      "com.lihaoyi"   %%% "autowire"  % versions.autowire,
      "com.lihaoyi"   %%% "upickle"   % versions.upickle,
      "org.scalatest" %%% "scalatest" % versions.scalatest % "test"
    ))

  /** Dependencies only used by the JVM project */
  val jvmDependencies = Def.setting(
    Seq(
      "com.typesafe.slick"    %% "slick"                           % versions.slick,
      "com.typesafe.slick"    %% "slick-hikaricp"                  % versions.slick,
      "ch.qos.logback"        % "logback-classic"                  % "1.2.13",
      "net.logstash.logback"  % "logstash-logback-encoder"         % "4.11",
      "com.h2database"        % "h2"                               % "1.4.195",
      "org.postgresql"        % "postgresql"                       % "42.7.15",
      "com.mohiva"            %% "play-silhouette"                 % versions.silhouette,
      "com.mohiva"            %% "play-silhouette-password-bcrypt" % versions.silhouette,
      "com.mohiva"            %% "play-silhouette-persistence"     % versions.silhouette,
      "com.mohiva"            %% "play-silhouette-crypto-jca"      % versions.silhouette,
      "net.codingwell"        %% "scala-guice"                     % "4.1.0",
      "com.iheart"            %% "ficus"                           % "1.4.1",
      "com.github.marklister" %% "base64"                          % versions.base64,
      "com.lihaoyi"           %% "scalaparse"                      % versions.scalaParse,
      "com.lihaoyi"           %% "scalatags"                       % versions.scalatags,
      "com.vmunier"           %% "scalajs-scripts"                 % versions.scalaJsScripts,
      "io.kamon"              %% "kamon-core"                      % versions.kamon,
      "io.kamon"              %% "kamon-statsd"                    % versions.kamon,
      "org.webjars"           % "font-awesome"                     % "4.6.3" % Provided,
      "org.webjars"           % "Semantic-UI"                      % versions.semantic % Provided
      //"org.webjars"        % "ace"                              % versions.ace % Provided
    ))

  /** Fixed versions of vulnerable transitive dependencies of the server */
  val securityOverrides = Set(
    "ch.qos.logback"                 % "logback-core"            % "1.2.13",
    "com.typesafe.akka"              %% "akka-actor"             % "2.5.32",
    "com.typesafe.akka"              %% "akka-stream"            % "2.5.32",
    "com.typesafe.akka"              %% "akka-slf4j"             % "2.5.32",
    "com.typesafe.akka"              %% "akka-http-core"         % "10.1.15",
    "com.typesafe.akka"              %% "akka-parsing"           % "10.1.15",
    "org.apache.commons"             % "commons-lang3"           % "3.18.0",
    "com.fasterxml.jackson.core"     % "jackson-annotations"     % "2.18.13",
    "com.fasterxml.jackson.core"     % "jackson-core"            % "2.18.13",
    "com.fasterxml.jackson.core"     % "jackson-databind"        % "2.18.13",
    "com.fasterxml.jackson.datatype" % "jackson-datatype-jdk8"   % "2.18.13",
    "com.fasterxml.jackson.datatype" % "jackson-datatype-jsr310" % "2.18.13",
    "org.reactivestreams"            % "reactive-streams"        % "1.0.2",
    "net.sf.ehcache"                 % "ehcache"                 % "2.10.9.2",
    "com.google.guava"               % "guava"                   % "33.7.2-jre",
    // Silhouette asks for older ones than the Play plugin
    "com.typesafe.play"              %% "play-ws"                % "2.6.25",
    "com.typesafe.play"              %% "play-ahc-ws"            % "2.6.25",
    "com.typesafe.play"              %% "play-openid"            % "2.6.25"
  )

  /**
    * Transitive dependencies left out of the server. Only Silhouette's JWT authenticators use them, and the
    * server uses CookieAuthenticator. Remove the matching rules here before switching to a JWT authenticator.
    */
  val unusedDependencies = Seq(
    SbtExclusionRule("com.atlassian.jwt", "jwt-api"),
    SbtExclusionRule("com.atlassian.jwt", "jwt-core"),
    SbtExclusionRule("com.nimbusds", "nimbus-jose-jwt"),
    SbtExclusionRule("net.minidev", "json-smart"),
    SbtExclusionRule("net.minidev", "accessors-smart"),
    SbtExclusionRule("org.bouncycastle", "bcprov-jdk15on"),
    SbtExclusionRule("org.bouncycastle", "bcpkix-jdk15on"),
    SbtExclusionRule("commons-io", "commons-io")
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
