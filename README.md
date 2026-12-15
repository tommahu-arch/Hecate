# Hecate

A personal Android password manager, forked from
[KeePassDX](https://github.com/Kunzisoft/KeePassDX) 4.6.0. It reads and writes
KDBX 3 and 4 databases and is meant to share one vault with KeePassXC on Linux.

## Status

A personal project in active development. Signed APKs are attached to the
[releases](https://github.com/tommahu-arch/Hecate/releases), without any support or
warranty. Tested on one tablet only (Samsung Galaxy Tab S12 Ultra): keep a copy of
your vault elsewhere.

- pCloud sync: local-first, merges concurrent changes before uploading, keeps
  local backups. pCloud has no conditional upload, so a write made by someone else
  between the last check and the upload is overwritten; pCloud keeps the previous
  version as a revision.
- Stricter biometric quick unlock, and encrypted copies of key files kept in the app
- Built-in InputStick typing, with several keys and keyboard layouts
- Optional breached-password check (Pwned Passwords range API, off by default)
- Database filters: breached, weak, reused, expired, one-time code, passkey
- Icons from icon packs or the website itself
- Import of one-time codes from Ente Auth, Aegis and otpauth lists
- Custom color themes
- Password generator profiles, remembered by each entry
- Moving a one-time code or a passkey from one entry to another
- InputStick keys and keyboard layouts: export and import through a password-protected file or the cloud
- One fully open-source build, without donation or "Pro" features

Google Drive may follow.

Key files are never sent to a storage provider; only the database is.

## Build

    ./gradlew assembleLibreDebug

To use pCloud, register your own app at pCloud (implicit grant allowed, access to
its own folder) and add to `local.properties`, which stays out of git:

    pcloud.clientId=YOUR_CLIENT_ID
    pcloud.redirectUri=https://localhost/hecate-pcloud

Without a client ID the pCloud option is hidden. After changing these values, run
`./gradlew clean` and build with `--no-build-cache`.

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
