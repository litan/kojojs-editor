# kojojs-editor: the web page and server of iKojo

iKojo (KojoJS) is [Kojo](https://www.kogics.net/kojo) in the browser. This repository has the editor page and its server, which also handles
saved programs, log in and the list of libraries. Programs are compiled by the router and the compilers in
[kojojs-core](https://github.com/litan/kojojs-core), where there is an overview of how the parts fit together.

## Run it on your own computer

You need [sbt](https://www.scala-sbt.org/) and Java 8 for this repository (it uses sbt 0.13), and Java 21 for kojojs-core.

1. Clone both repositories.
2. In this repository, with `JAVA_HOME` set to Java 8:

   ```
   sbt run
   ```

   The first time takes many minutes, since sbt 0.13 downloads one library at a time. When it says that the server has started, open http://localhost:9000 and wait while it compiles.
3. In another terminal, start the router and a compiler as described in [kojojs-core](https://github.com/litan/kojojs-core).
4. Write a program and press Run.

Saved programs are kept in memory and disappear when the server stops. Log in does not work without the settings in [docs/DEPLOY.md](docs/DEPLOY.md).

IntelliJ IDEA: import the sbt project, and give the command `run` in the sbt shell.

## Test

| Command | What it tests |
|---|---|
| `sbt server/test` | the server, on Java 8. It also runs the tests of `client`, which need Node.js and `npm install jsdom@9.12.0` |
| `sbt test` in `librarian-test` | reading `libraries.json`, on Java 21. Also run by GitHub Actions |
| `npm test` in `cm-engine` | the CodeMirror editor, see [cm-engine/README.md](cm-engine/README.md). Also run by GitHub Actions |

## Build a package

```
sbt server/universal:packageBin
```

gives `server/target/universal/server-<version>.zip`, with a start script in `bin`. [docs/DEPLOY.md](docs/DEPLOY.md) describes how to run all of iKojo on a server.

## Find your way

- `server`: the Play server. Settings in `server/src/main/resources/application.conf` and `silhouette.conf`, the pages in `server/src/main/twirl/views`
- `server/src/main/resources/libraries.json`: the libraries that programs may use
- `client`: the editor page, in Scala.js
- `cm-engine`: the CodeMirror editor. Its result, `cm-engine.js`, is committed
- `shared`: what the server and the page have in common
