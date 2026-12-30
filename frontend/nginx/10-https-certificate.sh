#!/bin/sh
# Runs before nginx starts. Makes sure /etc/nginx/certs holds an HTTPS certificate:
#   - your own certificate (server.crt + server.key, without the .self-signed marker) is kept as is;
#   - otherwise a self-signed one is created for localhost + SITE_HOSTS, and created again
#     whenever SITE_HOSTS changes.
set -eu

CERT_DIR=/etc/nginx/certs
CRT="$CERT_DIR/server.crt"
KEY="$CERT_DIR/server.key"
MARKER="$CERT_DIR/.self-signed"
mkdir -p "$CERT_DIR"

if [ -f "$CRT" ] && [ -f "$KEY" ] && [ ! -f "$MARKER" ]; then
  echo "https-certificate: using the installed certificate"
  exit 0
fi

HOSTS="localhost,127.0.0.1,${SITE_HOSTS:-}"
if [ -f "$CRT" ] && [ -f "$KEY" ] && [ "$(cat "$MARKER")" = "$HOSTS" ]; then
  echo "https-certificate: self-signed certificate is up to date ($HOSTS)"
  exit 0
fi

SAN=""
FIRST=""
for h in $(echo "$HOSTS" | tr ',' ' '); do
  [ -z "$h" ] && continue
  [ -z "$FIRST" ] && [ "$h" != "localhost" ] && [ "$h" != "127.0.0.1" ] && FIRST="$h"
  if echo "$h" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$'; then
    SAN="${SAN:+$SAN,}IP:$h"
  else
    SAN="${SAN:+$SAN,}DNS:$h"
  fi
done

echo "https-certificate: creating a self-signed certificate for $SAN"
openssl req -x509 -newkey rsa:2048 -nodes -days 1825 -sha256 \
  -subj "/O=CIABOC/CN=${FIRST:-localhost}" \
  -addext "subjectAltName=$SAN" \
  -addext "basicConstraints=critical,CA:TRUE,pathlen:0" \
  -addext "keyUsage=critical,digitalSignature,keyEncipherment,keyCertSign" \
  -addext "extendedKeyUsage=serverAuth" \
  -keyout "$KEY" -out "$CRT" 2>/dev/null
chmod 600 "$KEY"
echo "$HOSTS" > "$MARKER"
