#!/usr/bin/env bash
# Run once, on your own computer. Makes the key that signs every release and stores it as GitHub secrets.
# Needs Java (for keytool) and the GitHub CLI, signed in with "gh auth login".
set -euo pipefail
KEY="${1:-$HOME/wally-release.jks}"
REPO=$(gh repo view --json nameWithOwner --jq .nameWithOwner)

if [ -e "$KEY" ]; then echo "$KEY already exists. Keep using it: a new key would break updates for everyone." >&2; exit 1; fi
read -rsp "Choose a password for the key (at least 6 characters): " PASS; echo
read -rsp "Type it again: " AGAIN; echo
[ "$PASS" = "$AGAIN" ] || { echo "The passwords don't match." >&2; exit 1; }

export WALLY_PASS="$PASS"
keytool -genkeypair -keystore "$KEY" -storetype PKCS12 -alias wally -keyalg RSA -keysize 4096 -validity 20000 \
  -dname "CN=Wally" -storepass:env WALLY_PASS
base64 < "$KEY" | tr -d '\n' | gh secret set WALLY_KEYSTORE_BASE64 --repo "$REPO"
printf %s "$PASS" | gh secret set WALLY_KEYSTORE_PASSWORD --repo "$REPO"

cat <<MSG

Done. $REPO can now sign releases.

Back up $KEY and its password somewhere safe, and never commit or share them.
If you lose them, people have to uninstall Wally to get a new version.
MSG
