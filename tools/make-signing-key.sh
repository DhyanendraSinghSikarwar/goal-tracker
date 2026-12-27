#!/usr/bin/env bash
# Makes the key that signs every release. Run it once, in a GitHub Codespace of this repo or on your
# own computer. It needs only openssl. It leaves two short text files and says what to do with them.
set -euo pipefail
export MSYS_NO_PATHCONV=1 # keeps Git Bash on Windows from changing the name below
DIR=${1:-"$HOME/goal-tracker-key"}
[ -e "$DIR/SIGNING_KEY.txt" ] && { echo "There is already a key in $DIR. Keep using that one."; exit 1; }
umask 077
mkdir -p "$DIR"
PASSWORD=$(openssl rand -hex 24); export PASSWORD
openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:prime256v1 -sha256 -days 18250 -subj "/CN=Goal Tracker" \
  -passout env:PASSWORD -keyout "$DIR/key.pem" -out "$DIR/cert.pem" 2>/dev/null
openssl pkcs12 -export -name goaltracker -inkey "$DIR/key.pem" -in "$DIR/cert.pem" \
  -passin env:PASSWORD -passout env:PASSWORD -out "$DIR/release.p12"
base64 < "$DIR/release.p12" | tr -d '\r\n' > "$DIR/SIGNING_KEY.txt"
printf '%s' "$PASSWORD" > "$DIR/SIGNING_PASSWORD.txt"
rm -f "$DIR/key.pem" "$DIR/cert.pem" "$DIR/release.p12"

REPO=$(git -C "$(dirname "$0")" remote get-url origin 2>/dev/null | sed -E 's#\.git$##; s#^git@github.com:#https://github.com/#; s#https://[^@/]*@#https://#') || true
cat <<TEXT

Your key is made. It is two texts, each in its own file:

  $DIR/SIGNING_KEY.txt
  $DIR/SIGNING_PASSWORD.txt

1. Open ${REPO:-this repo on GitHub}/settings/secrets/actions/new
2. Name: SIGNING_KEY        Secret: all the text of the first file. Then Add secret.
3. Open the same page again.
   Name: SIGNING_PASSWORD   Secret: all the text of the second file. Then Add secret.
4. Save both texts in your password manager too. GitHub never shows them again, and without them
   no update can be installed over the app.

Don't send the texts to anyone, and don't add them to the repo.
TEXT
if [ -n "${CODESPACES:-}" ] && command -v code >/dev/null; then
  code "$DIR/SIGNING_KEY.txt" "$DIR/SIGNING_PASSWORD.txt" || true
  echo "Both files are open above. In each one, press Ctrl+A and Ctrl+C to copy the text."
fi
