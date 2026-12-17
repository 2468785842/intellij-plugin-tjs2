# Tjs2 · IntelliJ IDEA Plugin

TJS2 script language support for Kirikiri / TVP. The plugin provides TextMate-based syntax highlighting
and integrates Ciallang's `cial-lsp` and `cial-fmt` for diagnostics, completion, navigation, formatting,
and automatic SDK download and updates.

## Features

- TJS2 and `.d.tjs` syntax highlighting via the bundled Ciallang TextMate grammar, including
  comments, brackets, auto-closing pairs, and surrounding pairs from the bundled language configuration.
- **Ciallang Language Server**: starts `cial-lsp` for `.tjs` and `.d.tjs` files and provides
  compiler diagnostics, completion, hover, go to definition, document symbols, and workspace symbols.
- **Formatting**: integrates `cial-fmt` with IntelliJ's Reformat Code action and a configurable
  space indent width.
- **SDK download prompt and automatic updates**: asks before downloading the official Ciallang SDK
  on first use and checks for updates when the first TJS file is opened in each IDE session.
  Every archive is verified with SHA-256 and validated before installation.
- **Settings page**: `Settings | Languages & Frameworks | Ciallang`.
- **Tools actions**: `Tools | Download/Update Ciallang SDK` and
  `Tools | Restart Ciallang Language Server`.
- **Localization**: English (default), Simplified Chinese, Japanese, and Korean UI resources.

## Requirements and Installation

- IntelliJ IDEA 2025.1 or later; built against IntelliJ IDEA Community 2025.2.2.
- **LSP4IJ 0.30.3** (JetBrains Marketplace plugin). Install or enable LSP4IJ first; this plugin
  declares a dependency on `com.redhat.devtools.lsp4ij`.
- **TextMate Bundles** (bundled in IntelliJ IDEA). The plugin declares a dependency on
  `org.jetbrains.plugins.textmate` and registers its Ciallang bundle through
  `com.intellij.textmate.bundleProvider`.
- Build the plugin ZIP with Gradle:

```powershell
.\gradlew.bat buildPlugin
```

The artifact is written to `build/distributions/tjs2-<version>.zip`. Install it in the IDE through
`Settings | Plugins | Install Plugin from Disk...`.

## First Use

1. Make sure LSP4IJ is installed and enabled.
2. Install and enable this plugin, then open a project containing `.tjs` files.
3. Open any TJS file. If no SDK is available, an editor banner offers **Download**, **Cancel**, and
   **Don't Show Again**.
4. Choose **Download** to download, verify, install, and start using the latest release for the
   selected update channel (0.1.1 stable by default). **Cancel** hides the banner for the current
   IDE session; **Don't Show Again** hides it persistently. Both actions show a notification with
   an **Open Ciallang Settings** action where the SDK can be downloaded later.
5. Completion, navigation, hover, diagnostics, and `Code | Reformat Code` are now available.
6. When a newer SDK is installed, the plugin shows a notification with a Restart Language Server
   action. The new version is used after the server restarts.

No manual declaration directory setup is required: `cial-lsp` reads
`share/ciallang/declarations/*.d.tjs` from the SDK layout and also discovers workspace declarations.

## Settings

`Settings | Languages & Frameworks | Ciallang` provides:

| Setting | Behavior |
|---|---|
| SDK path | Leave empty to use the managed SDK. When set, this absolute path takes priority and automatic download/update is disabled. |
| Automatically download the Ciallang SDK when it is missing | Disabled by default. When enabled, downloads the latest SDK for the selected channel without showing the first-use banner. |
| Check for and install SDK updates when the first TJS file is opened in each IDE session | Performs one update check per IDE session when an SDK is already installed. |
| Update channel | `Stable` (default, skips prereleases) or `Preview` (includes prereleases). |
| Enable cial-fmt code formatting (Reformat Code) | Controls whether Reformat Code uses this plugin's formatter. |
| Indent width (spaces) | Passed to `cial-fmt --indent-width`, range 1-16. |

A custom SDK path must be absolute and contain the current platform's `bin/cial-lsp[.exe]`,
`bin/cial-fmt[.exe]`, `share/ciallang/declarations/`, and `build-info.json`. With a custom path,
automatic download and updates never modify that directory; clicking Download/Update SDK reports
that automatic updates are disabled.

The managed SDK is installed under the IDE system directory:

```text
<IDE system path>/tjs2-sdk/
```

It stores one directory per version plus a `current.json` marker. Updates switch the marker
instead of replacing a version directory that a running server may still be using, so an older
running SDK is never deleted or modified.

## Automatic Download and Update Flow

1. Queries `https://api.github.com/repos/2468785842/Ciallang/releases`.
2. Filters by the selected update channel and selects the highest version with a matching
   system/architecture asset.
3. Downloads the matching `.sha256` file and archive; archives are limited to 256 MiB and are
   verified with SHA-256 first.
4. Extracts safely (entry count and total size limits, no links, special files, or path traversal)
   and validates `build-info.json`, the version, platform, architecture, and required files.
5. Extracts into a temporary directory on the same volume, validates the installation, moves it
   into the version directory, and atomically updates `current.json`.
6. Prompts for a language server restart after an update; the next server start uses the new version.

The supported release matrix follows Ciallang Releases (Windows x64, Linux x64, macOS ARM64).
Unauthenticated GitHub API requests are rate-limited. If you receive HTTP 403/429, set the
`GITHUB_TOKEN` or `GH_TOKEN` environment variable and restart the IDE. Archive downloads only
accept GitHub HTTPS URLs.

## Offline Use

Download the SDK archive and `.sha256` for your platform from
[Ciallang Releases](https://github.com/2468785842/Ciallang/releases), verify the archive, and
extract it to any directory. Set that SDK root as the SDK path in the plugin settings.
Completion, diagnostics, and formatting then work without network access.

## Formatting Notes

`cial-fmt` supports whole-file formatting with spaces only; range formatting and tab indentation
are not available. The plugin calls `cial-fmt` over standard input/output and does not create
temporary source files on disk. When `cial-fmt` exits with a non-zero status, its stderr diagnostics
are shown in an IDE notification and the current document is left unchanged.

## Known Limitations

- The Ciallang language server does not currently provide rename, reference search, or semantic
  highlighting, so those IDE features are unavailable.
- The plugin no longer registers its own parser, PSI, or regex injection. Syntax highlighting comes
  from the bundled TextMate bundle and all code intelligence comes from `cial-lsp`; TextMate and
  LSP4IJ are the only syntax/language integration points.
- Formatting is whole-file only; `cial-fmt` accepts a space indent width from 1 to 16.
- Automatic downloads require GitHub Releases and network access. Unsupported platforms or
  architectures require a manually built SDK and a custom SDK path.
- Update checks are not a background poll. One automatic check runs when the first TJS file is
  opened in each IDE session; use the Tools action to check manually at any time.
- LSP4IJ is a required dependency; install it alongside this plugin for offline installations.

## Release and CI

`.github/workflows/release.yml` runs when a `v*` tag is pushed. It:

1. Verifies that the tag matches the plugin version in `build.gradle.kts`.
2. Runs the unit tests and builds the plugin ZIP.
3. Creates or updates the GitHub Release for that tag and uploads the plugin ZIP.
4. Signs and publishes the plugin to JetBrains Marketplace with `publishPlugin`.

### GitHub Actions Secrets

No token, private key, or certificate is stored in the repository. Configure these secrets under
`Settings | Secrets and variables | Actions`:

| Secret | Purpose |
|---|---|
| `PUBLISH_TOKEN` | JetBrains Marketplace permanent personal access token |
| `CERTIFICATE_CHAIN` | Plugin signing certificate chain |
| `PRIVATE_KEY` | Plugin signing private key |
| `PRIVATE_KEY_PASSWORD` | Password for the signing private key |

Signing requires `CERTIFICATE_CHAIN`, `PRIVATE_KEY`, and `PRIVATE_KEY_PASSWORD` because
`publishPlugin` depends on `signPlugin`. Generate a token in
[JetBrains Marketplace My Tokens](https://plugins.jetbrains.com/author/me/tokens).

> **First publication**: JetBrains Marketplace requires the first upload to be done manually.
> Create the plugin entry and manually upload the first `build/distributions/tjs2-<version>.zip`
> in [JetBrains Marketplace](https://plugins.jetbrains.com) before CI can publish later versions
> with `publishPlugin`.

To publish a new version, update `version` in `build.gradle.kts`, commit the change, and push a
matching tag:

```powershell
git tag v1.1.1
git push origin v1.1.1
```

The tag must exactly match the version, for example `v1.1.1` for `version = "1.1.1"`.

## Icon

The plugin icon is based on `branding/kk-small.svg` from
[krkr2](https://github.com/2468785842/krkr2/tree/dev/branding) (the small pink-and-blue
double-k mark) and is embedded as a 40x40 icon in
`src/main/resources/META-INF/pluginIcon.svg`.

## Development and Verification

```powershell
# Compile and run unit tests
.\gradlew.bat test

# Build the plugin ZIP
.\gradlew.bat buildPlugin

# Optional: download the latest stable SDK for this platform and exercise cial-fmt / cial-lsp handshake
$env:CIAL_INTEGRATION = '1'
.\gradlew.bat test --tests 'org.github.tjs2.sdk.CiallangSdkIntegrationTest'
Remove-Item Env:CIAL_INTEGRATION
```

Core code is organized by responsibility:

- `org.github.tjs2.sdk`: release queries, download verification, archive extraction, SDK
  installation/updates, settings, and actions.
- `org.github.tjs2.lsp`: LSP4IJ `LanguageServerFactory`, process connection provider, and server restart.
- `org.github.tjs2.format`: `AsyncDocumentFormattingService` implementation that invokes `cial-fmt`.
- `org.github.tjs2.textmate`: extracts and registers the bundled Ciallang TextMate bundle.

The bundled bundle under `src/main/resources/textmate` is the VS Code format used by
`editors/vscode` in Ciallang: `package.json`, `language-configuration.json`, and
`syntaxes/ciallang.tmLanguage.json`. It is extracted to the IDE system directory at startup and
registered with the IntelliJ TextMate plugin.

### Build Environment Notes

The project uses Gradle wrapper 8.14.3. In some network environments you may need to clear Gradle
proxy system properties or use a reachable HTTPS proxy to download new dependencies:

```powershell
.\gradlew.bat test `
  "-Dhttps.proxyHost=" "-Dhttps.proxyPort=" "-Dhttp.proxyHost=" "-Dhttp.proxyPort="
```

### Screenshots

TextMate syntax highlighting for `.tjs` files and compiler diagnostics from `cial-lsp` in the
Problems tool window:

![TextMate syntax highlighting and Problems diagnostics](pictures/screen-1.jpeg)

TextMate syntax highlighting for a `.d.tjs` declaration file:

![TextMate syntax highlighting for a .d.tjs declaration file](pictures/screen-2.jpeg)
