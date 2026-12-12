#!/usr/bin/env bash
# Rename the upstream KeePassDX packages to Hecate's. Safe to re-run, e.g. on a
# copy of an upstream release before merging it.
#   com.kunzisoft.keepass -> io.hecate.auth
#   com.kunzisoft.encrypt -> io.hecate.auth.encrypt
# External identifiers (com.kunzisoft.hardware.key, androidclearchroma) are kept.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"

# File contents: dotted, path and JNI symbol forms.
{ git grep -IlE 'com[._/]kunzisoft[._/](keepass|encrypt)' -- \
    ':!README.md' ':!CHANGELOG' ':!fastlane' ':!CLAUDE.md' ':!NOTICE' ':!tools' || true; } |
    xargs -r sed -i -E \
        -e 's/com([._/])kunzisoft([._/])keepass/io\1hecate\2auth/g' \
        -e 's/com([._/])kunzisoft([._/])encrypt/io\1hecate\2auth\2encrypt/g'

# Source directories.
move() { mkdir -p "$(dirname "$2")"; git mv "$1" "$2"; }
for src in */src/*/java */src/*/kotlin */*/src/*/java; do
    [ -d "$src/com/kunzisoft/keepass" ] && move "$src/com/kunzisoft/keepass" "$src/io/hecate/auth"
    [ -d "$src/com/kunzisoft/encrypt" ] && move "$src/com/kunzisoft/encrypt" "$src/io/hecate/auth/encrypt"
    [ -d "$src/com" ] && find "$src/com" -depth -type d -empty -delete
done

# Room schema directory is named after the database class.
old=app/schemas/com.kunzisoft.keepass.app.database.AppDatabase
[ -d "$old" ] && move "$old" app/schemas/io.hecate.auth.app.database.AppDatabase
true
