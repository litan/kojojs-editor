# Running iKojo on a server

This describes one way to run iKojo on a Linux server with systemd, nginx and PostgreSQL. `kojo.example.org` is the address of the editor,
and `run.kojo.example.org` the address of the router. Use your own names.

```
browser ── https ── nginx ─┬─ kojo.example.org ────── editor server  127.0.0.1:9000 ── PostgreSQL
                           └─ run.kojo.example.org ── router         127.0.0.1:8880 ── compilers
```

Give the router an address of its own, a name or at least a port. Its `/embed` page runs programs that others have written, and must not share address with the editor, where people are logged in.

## 1. Build

Build the three packages as described in the README of [this repository](../README.md) and of [kojojs-core](https://github.com/litan/kojojs-core), and unpack them on the server, for example in `/opt/kojo`:

```
/opt/kojo/server-1.1.0
/opt/kojo/scalafiddle-router-1.1.1
/opt/kojo/scalafiddle-core-1.1.1
```

The server needs Java 21. Plan for about 1 GB of memory per compiler, and 0.5 GB each for the editor server and the router.
Two compilers are enough to try it out; a class that presses Run at the same time needs more.

## 2. Database

Create a database and a user, and the tables in `server/src/main/resources/tables.sql`:

```
sudo -u postgres createuser --pwprompt kojo
sudo -u postgres createdb --owner=kojo kojo
sed -E '/^CREATE (ROLE|DATABASE)/d; /^GRANT/d' tables.sql | psql -h localhost -U kojo kojo
```

Without a database the server uses H2 in memory, and everything saved is gone when it stops.

The tables hold personal data: names, email addresses and pictures from the log in, and the IP address of everyone who opens a program. Decide how long to keep it.

## 3. Log in with GitHub

Create an OAuth app in GitHub (Settings, Developer settings, OAuth Apps) with the callback URL `https://kojo.example.org/authenticate/github`. You need its client id and a client secret in the next step.
Log in only works by the address that is registered there, so send all other names to it. The proxy can do that, or the editor server: `scalafiddle.otherNames = ["www.kojo.example.org"]` in `local.conf`.

## 4. Settings

The editor server reads `/opt/kojo/server-1.1.0/conf/local.conf`. Make a random value for each key, for example with `openssl rand -base64 48`, and let only the user that runs the server read the file:

```
play.http.secret.key = "RANDOM-1"
http.port = 9000
http.address = "127.0.0.1"
play.http.forwarded.trustedProxies = ["127.0.0.1", "::1"]

scalafiddle.scalafiddleURL = "https://kojo.example.org"
scalafiddle.compilerURL = "https://run.kojo.example.org"

scalafiddle.dbConfig = "postgre"
postgre.db {
  url = "jdbc:postgresql://localhost/kojo"
  user = "kojo"
  password = "THE-DATABASE-PASSWORD"
}

silhouette {
  authenticator.signer.key = "RANDOM-2"
  authenticator.crypter.key = "RANDOM-3"
  authenticator.secureCookie = true
  socialStateHandler.signer.key = "RANDOM-4"
  csrfStateItemHandler.signer.key = "RANDOM-5"
  csrfStateItemHandler.secureCookie = true
  oauth1TokenSecretProvider.cookie.signer.key = "RANDOM-6"
  oauth1TokenSecretProvider.crypter.key = "RANDOM-7"
  github.redirectURL = "https://kojo.example.org/authenticate/github"
  github.clientID = "THE-CLIENT-ID"
  github.clientSecret = "THE-CLIENT-SECRET"
}
```

The default keys are public, in this repository. With them, anyone can make a valid session.

The bottom of the page says who hosts it. Give your own `scalafiddle.hostName` and `scalafiddle.hostURL`, or an empty name to leave it out.
If you run a changed version, `scalafiddle.sourceURL = "https://..."` adds a link to its source code there.

To tell all visitors something, such as that programs may be removed, set `scalafiddle.notice.default = "..."`, and `scalafiddle.notice.sv` and so on for other languages.
It is shown at the top of the page until the visitor closes it.

The router and the compilers read environment variables. Put them in `/etc/kojo/kojo.env`, also readable only by those who need it:

```
SCALAFIDDLE_SECRET=RANDOM-8
SCALAFIDDLE_INTERFACE=127.0.0.1
SCALAFIDDLE_LIBRARIES_URL={"2.13": "http://127.0.0.1:9000/libraries/2.13"}
SCALAFIDDLE_SOURCE_URL=https://kojo.example.org/raw/
SCALAFIDDLE_EDIT_URL=https://kojo.example.org/
```

`SCALAFIDDLE_SOURCE_URL` and `SCALAFIDDLE_EDIT_URL` are read by the visitor's browser, so they can't be `localhost`.
More settings are described in the README of kojojs-core.

## 5. Start

The order matters: the editor server, then the router, which fetches the list of libraries from it, and then the compilers. Three systemd units, to begin with:

```
# /etc/systemd/system/kojo-server.service
[Unit]
After=network-online.target postgresql.service
Wants=network-online.target
[Service]
User=kojo
Environment=JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
Environment=JAVA_OPTS=-Xmx512m
StateDirectory=kojo/server
WorkingDirectory=/var/lib/kojo/server
ExecStart=/opt/kojo/server-1.1.0/bin/server
ExecStartPost=/usr/bin/curl -sf -o /dev/null --retry 60 --retry-delay 1 --retry-connrefused http://127.0.0.1:9000/libraries/2.13
Restart=on-failure
SuccessExitStatus=143
[Install]
WantedBy=multi-user.target
```

```
# /etc/systemd/system/kojo-router.service
[Unit]
After=kojo-server.service
Requires=kojo-server.service
[Service]
User=kojo
Environment=JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
Environment="JAVA_OPTS=-Xmx512m -Dfiddle.corsOrigins.0=https://kojo.example.org"
EnvironmentFile=/etc/kojo/kojo.env
StateDirectory=kojo/router
WorkingDirectory=/var/lib/kojo/router
ExecStart=/opt/kojo/scalafiddle-router-1.1.1/bin/scalafiddle-router
Restart=on-failure
SuccessExitStatus=143
[Install]
WantedBy=multi-user.target
```

```
# /etc/systemd/system/kojo-compiler@.service
[Unit]
After=kojo-router.service
Wants=kojo-router.service
[Service]
User=kojo
Environment=JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
Environment=JAVA_OPTS=-Xmx1g
EnvironmentFile=/etc/kojo/kojo.env
Environment=COURSIER_CACHE=/var/cache/kojo
CacheDirectory=kojo
StateDirectory=kojo/compiler-%i
WorkingDirectory=/var/lib/kojo/compiler-%i
ExecStart=/opt/kojo/scalafiddle-core-1.1.1/bin/scalafiddle-core
Restart=on-failure
SuccessExitStatus=143
[Install]
WantedBy=multi-user.target
```

```
sudo useradd --system --home-dir /var/lib/kojo kojo
sudo systemctl daemon-reload
sudo systemctl enable --now kojo-server kojo-router kojo-compiler@1 kojo-compiler@2
```

Each process has a directory of its own under `/var/lib/kojo`. The compilers download the libraries from Maven Central to `/var/cache/kojo` when they start, so they need to reach the internet.

## 6. nginx and https

```
server {
    listen 80;
    server_name kojo.example.org run.kojo.example.org;
    return 301 https://kojo.example.org$request_uri;
}

server {
    listen 443 ssl;
    server_name kojo.example.org;
    ssl_certificate     /etc/ssl/kojo/fullchain.pem;
    ssl_certificate_key /etc/ssl/kojo/privkey.pem;

    location / {
        proxy_pass http://127.0.0.1:9000;
        proxy_set_header Host $http_host;
        proxy_set_header X-Forwarded-For $remote_addr;
        proxy_set_header X-Forwarded-Proto $scheme;
    }
}

server {
    listen 443 ssl;
    server_name run.kojo.example.org;
    ssl_certificate     /etc/ssl/kojo/fullchain.pem;
    ssl_certificate_key /etc/ssl/kojo/privkey.pem;

    # only what browsers use: /compiler and /status are for the machine itself
    location ~ ^/(compile|complete|compileResult|embed|codeframe|translate|cache/.+)$ {
        proxy_pass http://127.0.0.1:8880;
        proxy_set_header Host $http_host;
        proxy_set_header X-Forwarded-For $remote_addr;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_read_timeout 60s;
    }
    location / { return 404; }
}
```

The certificate has to cover both names. Close ports 9000 and 8880 in the firewall.

## 7. Check

- `curl 'http://127.0.0.1:8880/status?secret=RANDOM-8'` (your `SCALAFIDDLE_SECRET`) says `"ready":2`, after a minute at most. If compilers are registered but never ready, read `journalctl -u kojo-compiler@1`
- For monitoring, `/health?min=2` answers 200 when two compilers are registered, ready or not
- Open the page, press Run on a program that draws, save it, log in, and open it again
- Restart the machine and do it once more

## New versions

Unpack the new packages beside the old ones, copy `local.conf`, change the paths in the units, and empty `/var/lib/kojo/router/target`, since programs compiled with the old version would otherwise be served from the cache. Keep the old version until the new one has worked for a while. Take a copy of the database first.
