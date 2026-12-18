#!/bin/bash
# Crea la chiave che firma le release. Va eseguito una volta sola.
set -euo pipefail
umask 077
dir="${TERM_LAUNCHER_KEYS:-$HOME/.term-launcher}"
if [ -e "$dir/release.jks" ]; then
  echo "Esiste già una chiave in $dir: non la tocco." >&2
  exit 1
fi
java="${JAVA_HOME:-$(/usr/libexec/java_home -v 17)}"
read -rsp "Scegli una password (almeno 8 caratteri, non si vede mentre scrivi): " pass; echo
read -rsp "Ripetila: " again; echo
[ "$pass" = "$again" ] || { echo "Le password non coincidono: riprova." >&2; exit 1; }
[ "${#pass}" -ge 8 ] || { echo "Password troppo corta: riprova." >&2; exit 1; }
mkdir -p "$dir"
KEYPASS="$pass" "$java/bin/keytool" -genkeypair -keystore "$dir/release.jks" -storetype PKCS12 \
  -alias term-launcher -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=term-launcher" -storepass:env KEYPASS
printf '%s\n' "$pass" > "$dir/password"
echo "Fatto: chiave creata in $dir"
echo "Conserva una copia di quella cartella in un posto sicuro: senza, non potrai più pubblicare aggiornamenti."
