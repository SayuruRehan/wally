#!/usr/bin/env bash
# Run once, on your own computer. Makes the key that signs every release of Wally.
# Works in Git Bash on Windows, and on macOS and Linux.
set -euo pipefail
export MSYS_NO_PATHCONV=1 # Stops Git Bash from turning /CN=Wally into a file path.
DIR="${1:-$HOME/wally-signing}"
REPO="${WALLY_REPO:-SayuruRehan/wally}"

if [ -e "$DIR" ]; then
  echo "$DIR already exists. Keep using that key: a new one would break updates for everyone." >&2; exit 1
fi
umask 077
mkdir -p "$DIR"; cd "$DIR"
trap 'rm -f key.pem cert.pem' EXIT

openssl rand -hex 24 | tr -d '\r\n' > WALLY_KEYSTORE_PASSWORD.txt
openssl req -x509 -newkey rsa:4096 -sha256 -days 20000 -nodes -keyout key.pem -out cert.pem -subj "/CN=Wally" 2>/dev/null
openssl pkcs12 -export -inkey key.pem -in cert.pem -name wally -out wally.p12 -passout file:WALLY_KEYSTORE_PASSWORD.txt
openssl base64 -A -in wally.p12 -out WALLY_KEYSTORE_BASE64.txt

echo "Your signing key is in $DIR"
if command -v gh >/dev/null && gh auth status >/dev/null 2>&1; then
  for N in WALLY_KEYSTORE_BASE64 WALLY_KEYSTORE_PASSWORD; do gh secret set "$N" --repo "$REPO" < "$N.txt"; done
  echo "GitHub can now sign releases of $REPO."
else
  cat <<MSG

Now give it to GitHub. Open this page twice, once for each secret:
  https://github.com/$REPO/settings/secrets/actions/new

  Name: WALLY_KEYSTORE_BASE64      Secret: everything inside WALLY_KEYSTORE_BASE64.txt
  Name: WALLY_KEYSTORE_PASSWORD    Secret: everything inside WALLY_KEYSTORE_PASSWORD.txt
MSG
fi
cat <<MSG

Back up the whole folder somewhere private, and never share it or put it in the repo.
If you lose it, people have to uninstall Wally to get a new version.
MSG
