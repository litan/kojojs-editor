import sbtcrossproject.CrossPlugin.autoImport.{crossProject, CrossType}
import LocalFonts.localFonts

// The Scala versions differ: Play 3 needs 2.13, and the client's libraries are for 2.12
lazy val shared = crossProject(JSPlatform, JVMPlatform)
  .crossType(CrossType.Pure)
  .in(file("shared"))
  .settings(version := Settings.version)
  .jsSettings(name := "sharedJS", scalaVersion := Settings.versions.scalaJS)
  .jvmSettings(name := "sharedJVM", scalaVersion := Settings.versions.scala)

lazy val sharedJVM = shared.jvm

lazy val sharedJS = shared.js

// instantiate the JS project for SBT with some additional settings
lazy val client = (project in file("client"))
  .settings(
    name := "client",
    version := Settings.version,
    scalaVersion := Settings.versions.scalaJS,
    scalacOptions ++= Settings.scalacOptions,
    libraryDependencies ++= Settings.clientDependencies.value ++ Settings.scalajsDependencies.value,
    jsDependencies ++= Settings.jsDependencies.value,
    // yes, we want to package JS dependencies
    packageJSDependencies / skip := false,
    // use Scala.js provided launcher code to start the client app
    scalaJSUseMainModuleInitializer := true
  )
  .enablePlugins(ScalaJSPlugin)
  .dependsOn(sharedJS)

// instantiate the JVM project for SBT with some additional settings
lazy val server = (project in file("server"))
  .settings(
    name := "server",
    version := Settings.version,
    scalaVersion := Settings.versions.scala,
    scalacOptions ++= Settings.scalacOptions,
    libraryDependencies ++= Settings.jvmDependencies ++ Seq(filters, guice),
    dependencyOverrides ++= Settings.securityOverrides,
    excludeDependencies ++= Settings.unusedDependencies,
    // the finished client, by the names that index.scala.html uses
    Assets / resourceGenerators += Def.task {
      val dir = (Assets / resourceManaged).value
      val files = Seq(
        (client / Compile / fullOptJS).value.data                       -> dir / "client-opt.js",
        (client / Compile / packageMinifiedJSDependencies).value -> dir / "client-jsdeps.min.js"
      )
      IO.copy(files)
      files.map(_._2)
    }.taskValue,
    localFonts := LocalFonts.stage((Assets / target).value / "local-fonts"),
    pipelineStages := Seq(localFonts, digest, gzip),
    // compress CSS
    Assets / LessKeys.compress := true,
    scriptClasspath := Seq("../config/") ++ scriptClasspath.value,
    Universal / mappings := (Universal / mappings).value.filter {
      case (_, fileName) => !fileName.endsWith("local.conf")
    },
    Compile / packageDoc / mappings := Seq(),
    Universal / javaOptions ++= Seq(
      "-Dpidfile.path=/dev/null",
      // GitHub's answers at log in can have headers over 8 kB, the limit of Play's HTTP client. Play has no setting for it.
      // Bülent Başaran found this in October 2026.
      "-Dplay.shaded.ahc.org.asynchttpclient.httpClientCodecMaxHeaderSize=65536"
    ),
    docker / dockerfile := {
      val appDir: File = stage.value
      val targetDir    = "/app"

      new Dockerfile {
        from("eclipse-temurin:21-jre-jammy")
        entryPoint(s"$targetDir/bin/${executableScriptName.value}")
        copy(appDir, targetDir)
        expose(8080)
      }
    },
    docker / imageNames := Seq(
      ImageName(
        namespace = Some("scalafiddle"),
        repository = "scalafiddle-editor",
        tag = Some("latest")
      ),
      ImageName(
        namespace = Some("scalafiddle"),
        repository = "scalafiddle-editor",
        tag = Some(version.value)
      )
    )
  )
  .enablePlugins(PlayScala, sbtdocker.DockerPlugin)
  .disablePlugins(PlayLayoutPlugin) // use the standard directory layout instead of Play's custom
  .dependsOn(sharedJVM)

// loads the Play server project at sbt startup
Global / onLoad := (Global / onLoad).value.andThen(state => "project server" :: state)
