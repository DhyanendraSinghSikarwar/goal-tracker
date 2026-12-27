#!/usr/bin/env bash
# Makes the key that signs every release. Run it once, on your own computer or in a GitHub Codespace.
# It needs only openssl. It leaves two text files and says what to do with them.
set -euo pipefail
export MSYS_NO_PATHCONV=1 # keeps Git Bash on Windows from changing the name below
DIR=${1:-"$HOME/goal-tracker-key"}
[ -e "$DIR/SIGNING_KEY.txt" ] && { echo "There is already a key in $DIR. Keep using that one."; exit 1; }
mkdir -p "$DIR"; chmod 700 "$DIR"
umask 077
PASSWORD=$(openssl rand -hex 24); export PASSWORD
openssl req -x509 -newkey rsa:4096 -sha256 -days 18250 -subj "/CN=Goal Tracker" \
  -passout env:PASSWORD -keyout "$DIR/key.pem" -out "$DIR/cert.pem" 2>/dev/null
openssl pkcs12 -export -name goaltracker -inkey "$DIR/key.pem" -in "$DIR/cert.pem" \
  -passin env:PASSWORD -passout env:PASSWORD -out "$DIR/release.p12"
base64 < "$DIR/release.p12" | tr -d '\r\n' > "$DIR/SIGNING_KEY.txt"
printf '%s' "$PASSWORD" > "$DIR/SIGNING_PASSWORD.txt"
rm -f "$DIR/key.pem" "$DIR/cert.pem" "$DIR/release.p12"
cat <<TEXT

The key is made. It is two pieces of text, in $DIR:

  SIGNING_KEY.txt and SIGNING_PASSWORD.txt

1. On GitHub, open this repo, then Settings, Secrets and variables, Actions, New repository secret.
   Add one secret named SIGNING_KEY and one named SIGNING_PASSWORD, each with the text of its file.
2. Save both texts in a password manager too. GitHub never shows them again, and without them no
   update can be installed over the app: everyone would have to remove it and lose their progress.

Don't send them to anyone, and don't add them to the repo.
TEXT
