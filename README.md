# omnibuf-jetbrains

[![CI](https://github.com/omnibuf/omnibuf-jetbrains/actions/workflows/ci.yml/badge.svg)](https://github.com/omnibuf/omnibuf-jetbrains/actions/workflows/ci.yml)
[![OmniBuf Spec: v1](https://img.shields.io/badge/OmniBuf%20Spec-v1-FF4F18)](https://omnibuf.com/spec/v1)
[![License: Apache-2.0](https://img.shields.io/badge/License-Apache--2.0-blue.svg)](./LICENSE)
[![Website](https://img.shields.io/badge/website-omnibuf.com-111111?style=flat&labelColor=111111&color=D4FF33)](https://omnibuf.com/tooling/editors)

JetBrains IDE plugin for inspecting, querying, and editing `.obuf` binary files. Targets IntelliJ Platform `2024.3+` (`com.intellij.modules.platform`) across IntelliJ IDEA, GoLand, RustRover, Rider, PyCharm, WebStorm, CLion, PhpStorm, and Android Studio. Part of the [OmniBuf](https://omnibuf.com) [tooling suite](https://omnibuf.com/tooling).

## Requirements

- JetBrains IDE `2024.3` or newer.
- The [`omnibuf` CLI](https://github.com/omnibuf/omnibuf-cli) installed locally:

```bash
brew install omnibuf/tap/omnibuf
```

Or via `mise`:

```bash
mise use -g github:omnibuf/omnibuf-cli
```

The plugin searches `PATH`, `/opt/homebrew/bin`, `/usr/local/bin`, `~/.local/bin`, and `~/.local/share/mise/shims` automatically. Custom executable paths can be set in **Settings > Tools > OmniBuf**.

## Features

- Registers the `*.obuf` binary file type with light and dark OmniBuf icons.
- Opens `.obuf` files in a custom split editor: editable syntax-highlighted JSON on the left and a collapsible read-only 16-byte hex/ASCII dump on the right.
- Toolbar controls for `--schema`, `--type`, `Field #0`, `Deterministic`, hex pane visibility, reload, and save (`Cmd+S` / `Ctrl+S`).
- Inline `jq` filter bar backed by `omnibuf decode -q` that renders query output in a separate preview pane and leaves the document untouched.
- Atomic save-back writes encoded bytes to a temporary file in the same directory and renames on exit code `0`. Invalid JSON or CLI errors display an inline banner and leave the existing `.obuf` bytes intact.
- Read-only virtual files (Git diffs, JAR entries, non-writable paths) open cleanly with editing and save disabled.
- Missing CLI banner with copyable install commands and a shortcut to **Settings > Tools > OmniBuf**.

## Settings

Configure defaults under **Settings > Tools > OmniBuf**:

| Setting | Default | Description |
| :--- | :--- | :--- |
| CLI Path | `omnibuf` | Path or executable name for the `omnibuf` CLI |
| Default Schema Path | *(empty)* | `FileDescriptorSet` path passed via `-s` (`.json`, `.pb`, `.pb.gz`) |
| Default Message Type | *(empty)* | Protobuf message type passed via `-t` |
| Include Field #0 by default | `true` | Emit inline Field #0 names on save (`--field0` / `--no-field0`) |
| Deterministic encoding by default | `false` | Sort map keys and schema fields deterministically (`--deterministic`) |
| Show hex pane by default | `false` | Open the read-only hex/ASCII pane beside JSON automatically |
| Max Hex Bytes | `262144` | Maximum byte count rendered in the hex view |

## Development

Requires JDK 21 and Gradle (managed via `mise.toml`):

```bash
just test
just build
just verify
```

Launch a sandboxed IDE with the plugin loaded:

```bash
just run
```

## License

Apache-2.0
