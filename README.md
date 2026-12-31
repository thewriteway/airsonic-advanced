<!--
# README.md
# thewriteway/airsonic-advanced
-->
Airsonic-Neo
=================

<div align="center">

[![Release](https://shieldcn.dev/github/release/thewriteway/airsonic-advanced.svg)](https://github.com/thewriteway/airsonic-advanced/releases)
[![Docker](https://shieldcn.dev/badge/Docker-amd64%20%7C%20arm64-2496ED.svg?logo=docker)](https://github.com/thewriteway/airsonic-advanced/pkgs/container/airsonic-advanced)
![Java](https://shieldcn.dev/badge/Java-25%2B-ED8B00.svg?logo=openjdk)
![Spring Boot](https://shieldcn.dev/badge/Spring%20Boot-4.2-6DB33F.svg?logo=springboot)
[![License](https://shieldcn.dev/github/license/thewriteway/airsonic-advanced.svg)](LICENSE.txt)

[![Edge build](https://github.com/thewriteway/airsonic-advanced/actions/workflows/edge.yml/badge.svg)](https://github.com/thewriteway/airsonic-advanced/actions/workflows/edge.yml)
[![Quality gate](https://shieldcn.dev/sonar/quality-gate/thewriteway_airsonic-advanced.svg)](https://sonarcloud.io/dashboard?id=thewriteway_airsonic-advanced)
[![CodeQL](https://github.com/thewriteway/airsonic-advanced/actions/workflows/codeql.yml/badge.svg)](https://github.com/thewriteway/airsonic-advanced/actions/workflows/codeql.yml)
[![Trivy scan](https://github.com/thewriteway/airsonic-advanced/actions/workflows/trivy_scan.yml/badge.svg)](https://github.com/thewriteway/airsonic-advanced/actions/workflows/trivy_scan.yml)
[![Snyk Security](https://github.com/thewriteway/airsonic-advanced/actions/workflows/snyk-security.yml/badge.svg)](https://github.com/thewriteway/airsonic-advanced/actions/workflows/snyk-security.yml)

[![Last commit](https://shieldcn.dev/github/last-commit/thewriteway/airsonic-advanced.svg)](https://github.com/thewriteway/airsonic-advanced/commits/main)
[![Commits](https://shieldcn.dev/github/commits/thewriteway/airsonic-advanced.svg)](https://github.com/thewriteway/airsonic-advanced/commits/main)
[![Contributors](https://shieldcn.dev/github/contributors/thewriteway/airsonic-advanced.svg)](https://github.com/thewriteway/airsonic-advanced/graphs/contributors)
[![Downloads](https://shieldcn.dev/github/downloads/thewriteway/airsonic-advanced.svg)](https://github.com/thewriteway/airsonic-advanced/releases)
[![Stars](https://shieldcn.dev/github/stars/thewriteway/airsonic-advanced.svg)](https://github.com/thewriteway/airsonic-advanced/stargazers)
[![Forks](https://shieldcn.dev/github/forks/thewriteway/airsonic-advanced.svg)](https://github.com/thewriteway/airsonic-advanced/forks)

</div>

Airsonic is a free, web-based media streamer providing ubiquitous access to your music. Use it to share your music with friends, or to listen to your own music while at work. You can stream to multiple players simultaneously, for instance to one player in your kitchen and another in your living room.

**Airsonic-Neo** continues [Airsonic-Advanced](https://github.com/airsonic-advanced/airsonic-advanced), a more modern implementation of the Airsonic fork with several key performance and feature enhancements. It adds and supersedes several features in Airsonic.

**This repository (thewriteway/airsonic-advanced)** is the home of Airsonic-Neo. It modernizes Airsonic-Advanced from the platform up: a current Spring Boot and Java baseline, security hardening, a rebuilt responsive web interface and broader Subsonic/OpenSubsonic API support. Tests on every supported database keep regressions out, and dependencies are kept up to date. The repository and Docker image keep their original `airsonic-advanced` names, so existing links and deployments keep working. PRs for additional features are welcome!

Highlights of this fork
-----------------------

Compared with [kagemomiji/airsonic-advanced](https://github.com/kagemomiji/airsonic-advanced), this fork adds:

- **A modern platform.** It runs on Spring Boot 4.2 and Java 25 or later, and is tested on JDK 25. Jackson 3 handles JSON and jUPnP replaces the unmaintained Cling for DLNA/UPnP. Caffeine replaces Ehcache for caching, and outbound requests share one pooled HTTP client. Libraries are kept current, including Lucene, CXF, Liquibase and Logback. Docker images run on Java 25 and are built for both x86-64 and ARM64.
- **Security hardening.**
  - Protection against SSRF, log injection, XSS, path traversal and mass assignment.
  - A Content-Security-Policy with per-request script nonces.
  - Login errors no longer reveal whether a username exists.
  - Status and actuator endpoints are admin-only, and so are all server settings.
  - Only administrators can view, change, clone or delete another user's players.
  - Music folder and playlist permissions are enforced everywhere, including streaming, downloads, shares, the play queue, ratings and websockets.
  - Limits on cover art sizes, API result counts and DLNA/UPnP message sizes guard against a single request exhausting memory.
  - JWT URL verification is fixed.
  - Legacy crypto methods are removed.
  - Admin password:
    - A random admin password is generated on first start, and the login page shows where to find it. You can also choose it yourself with `AIRSONIC_ADMIN_PASSWORD`.
    - Password hashes are upgraded safely, and credentials that apps need for token authentication are kept.
- **A rebuilt web interface.**
  - A single-page shell replaces the old iframe frameset.
  - The layout works on phones and tablets.
  - Themes are based on CSS variables. A button in the top bar switches between the new light and dark themes without interrupting playback, and an *Automatic* theme follows your device's setting.
  - Native dialogs and popovers replace jQuery UI and the old tooltip library.
  - The song that is playing is highlighted in song lists across the interface, and rating a song or album no longer reloads the page.
  - New profile pictures, and refreshed play, queue and rating icons.
  - Accessibility is improved.
- **Simpler settings.**
  - Settings are grouped into two rows, *Personal* and *Server*, with related options together on one page. Old bookmarks still work.
  - A save bar shows which sections have unsaved changes, and can undo them.
  - File types, ignored articles and shortcuts are edited as lists of chips instead of long lines of text.
  - The user page explains each permission in plain words, and shows when each user last played something, their devices, playlists and share links, and how much they streamed.
  - Share links and uploads have their own page, where you can share the files you just uploaded.
- **A redesigned play queue.** It now sits in a side panel above a persistent player bar. You can filter, select and reorder tracks, and drag music into the queue or into playlists. Seeking works from your device's media controls.
- **Smart playlists.** Save the shuffle play filters, such as starred songs you haven't played in 6 months, as a playlist that updates itself every day, or start from a ready-made one such as "Recently added" or "Never played". You can change the filters later. Subsonic apps see them as normal playlists.
- **Playlists and mixes together.** Playlists and shuffle mixes are two tabs of one page. The genre filter offers the library's 100 most-used genres, so it stays quick on large libraries.
- **Playlist tidy-up.** Find duplicate and missing songs in a playlist, and replace missing ones with another copy from your library.
- **A new status page.** It shows transfer history over 7 to 365 days and live streams with their bitrate. Admins also get system, storage, service, cache and scheduled-task details, plus recent log warnings and errors. All of this comes from one efficient endpoint.
- **Better Subsonic and OpenSubsonic API support.**
  - New: `getOpenSubsonicExtensions`, `getVideoInfo`, `getCaptions`, and lyrics read from tags embedded in audio files.
  - Optional limits on artist and album lists, for apps that can't cope with very large libraries (`Settings` > `Streaming`).
  - Failed API calls are logged with credentials removed, which makes app problems easier to diagnose.
  - Apps that ask for a newer minor API version are accepted.
  - Fixed: cover art requested by album ID, starred albums in `search3`, album play counts, seeking in iOS apps such as play:Sub, and `/stream` errors for unknown IDs.
- **A more accurate library.**
  - CUE sheets that span several audio files are indexed correctly, and the source file no longer appears next to its tracks.
  - Songs tagged with several genres show up under each one, in the web interface, apps, DLNA and Sonos.
  - Files come back after a rescan when a disconnected drive or network share returns.
  - Cover art whose image file is gone is removed during scans, or on demand under `Settings` > `Library`.
  - Plays are counted only once a meaningful part of a song has been streamed, so apps that just probe a file no longer inflate the numbers.
  - Lyrics come from LRC files and embedded tags, with a working online search for songs that have neither. You can also search again to replace lyrics that are wrong.
- **Performance and reliability.**
  - Much faster artist, album and song lists for apps on very large libraries, thanks to bulk database queries.
  - Shuffling a large folder no longer hangs the interface.
  - Browsers reuse cover art they already have when it hasn't changed.
  - Less lock contention.
  - Quicker HLS streaming.
  - Cache-busting asset URLs, so upgrades are never hidden by cached files.
  - Websockets reconnect automatically.
  - Bursts of playlist-folder changes are handled without slowdowns.
  - Leftover transcoding temp files are cleaned up automatically.
  - Fixes for podcasts, resuming from bookmarks, resource leaks, MariaDB transcoding and expired sessions.
- **Tooling and docs.** The test suite passes on all supported databases. Edge and stable release workflows are fixed, Renovate, CodeQL, Snyk and Trivy run in CI, and Docker images can be built on demand. The documentation is consolidated into [Advanced Topics](docs/ADVANCED.md).

Features
--------
- Handles very large music collections (hundreds of gigabytes). Although optimized for MP3 streaming, it works for any audio or video format that can stream over HTTP, for instance AAC and OGG.
- On-the-fly conversion and streaming of virtually any audio format (WMA, FLAC, APE, Musepack, WavPack, Shorten, ...) via transcoder plug-ins.
- Automatic resampling to a suitable bitrate if you set an upper limit for constrained bandwidth.
- Works well as a local jukebox: intuitive web interface with search and index facilities optimized for browsing large media libraries.
- Integrated Podcast receiver, with many of the same features as you find in iTunes.
- Written in Java, so it runs on most platforms: Windows, Mac, Linux and Unix variants.

![Screenshot](contrib/assets/screenshot.png)

Installation
------------

### Stand-alone binaries

Download from the [GitHub releases page](https://github.com/thewriteway/airsonic-advanced/releases). You need a _minimum_ Java Runtime Environment (JRE) of **25**.

Please use the [Airsonic documentation](https://airsonic.github.io/docs/) for instructions on running Airsonic. For the most part Airsonic-Neo shares similar running instructions unless stated otherwise. Notable exceptions are available as comments or resolutions in the Issues page (please search).

### Docker

Images are published to GitHub Container Registry as `ghcr.io/thewriteway/airsonic-advanced:latest`.

A minimal invocation:

```bash
docker run -d --name airsonic-advanced \
    -p 4040:4040 \
    -v /path/to/config:/var/airsonic \
    -v /path/to/music:/var/music \
    -v /path/to/playlists:/var/playlists \
    -v /path/to/podcasts:/var/podcasts \
    ghcr.io/thewriteway/airsonic-advanced:latest
```

Or with Docker Compose:

```yaml
services:
  airsonic-advanced:
    image: ghcr.io/thewriteway/airsonic-advanced:latest
    container_name: airsonic-advanced
    ports:
      - "4040:4040"
    environment:
      - PUID=1000
      - PGID=1000
    volumes:
      - /path/to/config:/var/airsonic
      - /path/to/music:/var/music
      - /path/to/playlists:/var/playlists
      - /path/to/podcasts:/var/podcasts
    restart: unless-stopped
```

#### Volumes

| Container path | Purpose |
| --- | --- |
| `/var/airsonic` | Configuration, database, logs, transcode binaries |
| `/var/music` | Default music folder |
| `/var/playlists` | Default playlist folder |
| `/var/podcasts` | Default podcast folder |

#### Ports

| Port | Purpose |
| --- | --- |
| `4040` | Web UI / API (HTTP) |
| `4041` | DLNA/UPnP streaming |
| `1900/udp` | DLNA/UPnP discovery |

#### Docker environment variables

| Variable | Default | Description |
| --- | --- | --- |
| `AIRSONIC_PORT` | `4040` | Port the server listens on inside the container |
| `AIRSONIC_DIR` | `/var` | Base directory; config, music, playlists and podcasts live under `$AIRSONIC_DIR/airsonic`, `$AIRSONIC_DIR/music`, `$AIRSONIC_DIR/playlists`, `$AIRSONIC_DIR/podcasts` |
| `CONTEXT_PATH` | `/` | Servlet context path (set when hosting under a sub-path behind a proxy) |
| `UPNP_PORT` | `4041` | Port used for DLNA/UPnP streaming |
| `PUID` | `0` | User ID the application runs as (created and switched to via `gosu` if the container starts as root) |
| `PGID` | `0` | Group ID the application runs as |
| `JAVA_OPTS` | _(empty)_ | Extra JVM arguments, e.g. `-Dserver.forward-headers-strategy=native` when running behind a reverse proxy |
| `AIRSONIC_ADMIN_PASSWORD` | _(unset)_ | Sets the initial `admin` password on first startup; if unset, a strong random password is generated and written to the logs |

The container also accepts any of the application [configuration environment variables](docs/ADVANCED.md#configuration-reference) (e.g. `AIRSONIC_SCAN_PARALLELISM`, `AIRSONIC_CUE_ENABLED`).

For jukebox (audio output on the server) inside Docker, see [Jukebox](docs/ADVANCED.md#using-docker).

### Building from source

You may compile the code yourself using Maven, with a JDK of **21** or later. One dependency is not published to Maven Central (`chameleon`); it is vendored in the `repo/` folder at the root of the checkout and resolved from there automatically. A sample invocation (in the root):

```
mvn clean compile package verify
```

The main binary will be in `airsonic-main/target`.

Getting started
---------------

### Default admin account

On first install (including Docker) an `admin` account is created automatically. Unless you set the password explicitly via the `AIRSONIC_ADMIN_PASSWORD` environment variable before the first startup, a strong random password is generated and shown in the console/docker logs. Change it afterwards under `Settings` > `Users & sign-in`.

See the [First start guide](docs/ADVANCED.md#first-start) for recommended setup steps (running as a dedicated user, creating accounts, adding media folders).

### Media folders

Airsonic organizes your music according to how it is organized on disk (not by embedded tags, although tags are read for presentation and search). It is recommended that music folders are organized in an **"artist/album/song"** manner. Add folders under `Settings` > `Library`. See [how media is categorized](docs/ADVANCED.md#categorization-rules).

### Third-party apps and token authentication

Most Subsonic-compatible apps (DSub, Substreamer, play:Sub, Ultrasonic, ...) log in with **token authentication**, which requires the server to store your password in a reversible format. Airsonic-Neo hashes new passwords by default, so a freshly created account cannot use token auth until you give it a decodable credential — the app reports *"Wrong username or password"* even though the same credentials work in the web UI.

The fix is either to switch the app to password authentication (over HTTPS) or to add a decodable credential under `Settings` > `Passwords & app logins`. See [Token authentication](docs/ADVANCED.md#token-authentication) for the full explanation and both procedures.

Documentation
-------------

Everything beyond this page is collected in **[Advanced Topics](docs/ADVANCED.md)** — a single manual covering:

- [First start](docs/ADVANCED.md#first-start) — process user, user accounts, media folders
- [How media is organized](docs/ADVANCED.md#how-media-is-organized) — categorization into Artist/Album/Song/Video, cover art and artist images
- [Web UI](docs/ADVANCED.md#web-ui) — artist view and artist name editing, podcast channel management, lyrics from LRC files, embedded tags, an online search or manual input
- [Configuration](docs/ADVANCED.md#configuration) — Java options, environment variables, `airsonic.properties`, web interface, and a reference for every `airsonic.*` option
- [Reverse proxy](docs/ADVANCED.md#reverse-proxy) — TLS, forward headers, websockets, Apache, and pointers for Nginx/HAProxy/Caddy
- [Jukebox](docs/ADVANCED.md#jukebox) — playing audio on the server, incl. systemd, Docker and PulseAudio setups
- [Clients and third-party apps](docs/ADVANCED.md#clients-and-third-party-apps) — Subsonic apps, [Sonos](docs/SONOS.md), [Chromecast](docs/CHROMECAST.md)
- [Troubleshooting](docs/ADVANCED.md#troubleshooting) — cue sheet playback, blank pages / mixed content over HTTPS, app login failures

Planning to send a patch? See **[Contributing](docs/CONTRIBUTING.md)** — ground rules, building a `.war`, and what makes a pull request easy to review and merge.

Reverse proxy notes
-------------------

Airsonic-Neo communicates with its Web UI via websockets. If you're behind a proxy, you need to enable websockets and allow UPGRADE http requests through the proxy. A sample configuration is posted here: [nginx sample](https://github.com/airsonic-advanced/airsonic-advanced/issues/145).

Additionally, the server needs to forward headers, for which the following property is necessary (in `/path/to/airsonic-data/airsonic.properties`, as a JVM argument, or via `JAVA_OPTS` in Docker):

```
server.forward-headers-strategy=native
```

(`framework` is also accepted; see [Reverse proxy](docs/ADVANCED.md#reverse-proxy) for the full setup, including a worked Apache example.)

Compatibility notes
-------------------

The following properties are new in Airsonic-Neo:
- `AIRSONIC_SCAN_PARALLELISM`: (default: number of available processors + 1) The parallelism to use when scanning media (replaces the deprecated `MediaScannerParallelism` from versions <= 11.1.2)
- `ClearFullScanSettingAfterScan`: (default: false) Whether to clear the FullScan setting after the next SUCCESSFUL scan (useful for doing a full scan once and then reverting to the default scan)

The following property names are different between Airsonic and Airsonic-Neo:
- `UPNP_PORT` -> `UPnpPort`
- `server.context-path` -> `server.servlet.context-path`
- `IgnoreFileTimestamps` -> `FullScan`

License
-------

Airsonic-Neo and Airsonic are free software and licensed under the [GNU General Public License version 3](http://www.gnu.org/copyleft/gpl.html). The code in this repository (and associated binaries) are free of any "license key" or other restrictions. If you wish to thank the maintainer of this repository, please consider a donation to the [Electronic Frontier Foundation](https://supporters.eff.org/donate).

The [Subsonic source code](https://github.com/airsonic/subsonic-svn) was released under the GPLv3 through version 6.0-beta1. Beginning with 6.0-beta2, source is no longer provided. Binaries of Subsonic are only available under a commercial license. There is a [Subsonic Premium](http://www.subsonic.org/pages/premium.jsp) service which adds functionality not available in Airsonic. Subsonic also offers RPM, Deb, Exe, and other pre-built packages that Airsonic [currently does not](https://github.com/airsonic/airsonic/issues/65).

The icons are from the amazing [feather](https://feathericons.com/) project, and are licensed under [MIT license](https://github.com/feathericons/feather/blob/master/LICENSE). The icons drawn by the pages themselves come from its successor [Lucide](https://lucide.dev/), licensed under the [ISC license](https://github.com/lucide-icons/lucide/blob/main/LICENSE).

The cover art functionality supporting multiple image file formats is powered by the [TwelveMonkeys](https://github.com/haraldk/TwelveMonkeys) library, which is released under the [BSD3 License](https://github.com/haraldk/TwelveMonkeys/blob/main/LICENSE.md).

Community
---------

Bugs, feature requests and discussions pertaining to thewriteway/airsonic-advanced may be raised as issues on the [project's GitHub page](https://github.com/thewriteway/airsonic-advanced/issues).

Contributions are welcome — please read the [contributing guidelines](docs/CONTRIBUTING.md) before opening a pull request.
