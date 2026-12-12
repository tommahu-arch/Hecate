# Hecate

A personal Android password manager, forked from
[KeePassDX](https://github.com/Kunzisoft/KeePassDX) 4.6.0. It reads and writes
KDBX 3 and 4 databases and is meant to share one vault with KeePassXC on Linux.

## Status

Early development. No releases, and the app is not distributed.

Done:

- Own name and application id (`io.hecate.auth`)
- Single fully open-source build, without donation or "Pro" features

Planned:

- Sync with pCloud: the app reads and writes the user's KDBX file through the
  pCloud API, merges concurrent changes, and keeps a local working copy in
  app-private storage. Google Drive may follow.
- Stricter biometric quick unlock
- Built-in InputStick support
- Optional breached-password check (Pwned Passwords range API)

The vault key stays on the device. It is never sent to a storage provider.

## Build

    ./gradlew assembleLibreDebug

## Test

    ./gradlew testLibreDebugUnitTest :database:testDebugUnitTest :sync:testDebugUnitTest

The database tests build the native crypto for the host (needs a C compiler) and
exchange generated vaults with `keepassxc-cli`. Without `keepassxc-cli` those
interoperability tests are reported as skipped.

## Following upstream

`tools/rename-packages.sh` translates upstream package names. Run it on an
upstream release before merging it.

## License

GPL-3.0-or-later, like KeePassDX. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
