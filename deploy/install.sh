#!/usr/bin/env bash
# Installs or updates the CIABOC HRMS on an Ubuntu server (24.04 or 22.04).
#
#   sudo bash deploy/install.sh
#
# The first run asks a few questions, writes the settings file (.env) with a random database password, fetches the
# certificate of the CIABOC SSO, and starts everything with HTTPS. Running it again keeps the settings and the data, and
# installs the version in this folder.
#
# Without questions (for example from a script), give the answers beforehand:
#   sudo SERVER_ADDRESS=192.168.1.177 HRMS_HTTPS_PORT=8443 SSO_URL=https://192.168.1.50:9443 SSO_CLIENT_SECRET=... \
#        bash deploy/install.sh --yes
set -euo pipefail
# Unchanged files then give an unchanged image, so running this again does not restart the HRMS without need.
export BUILDX_NO_DEFAULT_ATTESTATIONS=1
cd "$(dirname "$0")/.."

ASK=yes
[ "${1:-}" = "--yes" ] && ASK=no

step() { printf '\n\033[1m== %s\033[0m\n' "$1"; }
warn() { printf '\033[33m%s\033[0m\n' "$1" >&2; }
fail() { printf '\n\033[31m%s\033[0m\n' "$1" >&2; exit 1; }

# ask VARIABLE "question" "default": keeps a value that was already given
ask() {
  local name=$1 question=$2 default=$3 answer=""
  if [ -z "${!name:-}" ]; then
    if [ "$ASK" = yes ]; then
      read -r -p "$question${default:+ [$default]}: " answer || true
    fi
    printf -v "$name" '%s' "${answer:-$default}"
  fi
}

# secret LENGTH: random letters and digits
secret() { head -c 400 /dev/urandom | base64 -w0 | tr -dc 'A-HJ-NP-Za-km-z2-9' | cut -c "1-$1"; }

setting() { sed -n "s/^$1=//p" .env | tail -n 1; }

fingerprint() { openssl x509 -in "$1" -noout -fingerprint -sha256 | cut -d= -f2; }

[ "$(id -u)" = 0 ] || fail "Please run this with sudo: sudo bash deploy/install.sh"

# ---------------------------------------------------------------- Docker and tools
if ! command -v docker >/dev/null; then
  step "Installing Docker"
  apt-get update -q
  DEBIAN_FRONTEND=noninteractive apt-get install -y -q docker.io docker-compose-v2 docker-buildx
  systemctl enable --now docker
fi
docker compose version >/dev/null 2>&1 || fail "Docker is installed, but not Docker Compose. Install the package docker-compose-v2 (Docker from Ubuntu) or docker-compose-plugin (Docker from docker.com)."
docker info >/dev/null 2>&1 || fail "Docker is installed but not running. Try: sudo systemctl start docker"
if ! command -v curl >/dev/null || ! command -v openssl >/dev/null; then
  apt-get update -q
  DEBIAN_FRONTEND=noninteractive apt-get install -y -q curl openssl ca-certificates
fi

# ---------------------------------------------------------------- settings
FIRST_INSTALL=no
if [ ! -f .env ]; then
  FIRST_INSTALL=yes
  step "Settings"
  ask SERVER_ADDRESS "Address of this server, as people type it in the browser (IP address or name)" "$(hostname -I | awk '{print $1}')"
  [[ $SERVER_ADDRESS =~ ^[A-Za-z0-9.-]+$ ]] || fail "'$SERVER_ADDRESS' is not an IP address or a name. Leave out https:// and the port."
  ask HRMS_HTTPS_PORT "HTTPS port of the HRMS on this server" "8443"
  [[ $HRMS_HTTPS_PORT =~ ^[0-9]{2,5}$ ]] && [ "$HRMS_HTTPS_PORT" -le 65535 ] || fail "'$HRMS_HTTPS_PORT' is not a port number."
  ask SSO_URL "Address of the CIABOC SSO, as its administrator gives it (such as https://192.168.1.50:9443)" ""
  SSO_URL=${SSO_URL%/}
  [[ $SSO_URL =~ ^https?://[A-Za-z0-9.-]+(:[0-9]+)?$ ]] || fail "'$SSO_URL' must look like https://192.168.1.50:9443"
  ask SSO_CLIENT_ID "Client ID of the HRMS in the SSO" "hrms"
  [[ $SSO_CLIENT_ID =~ ^[A-Za-z0-9._-]+$ ]] || fail "A client ID has letters, digits, dots, hyphens or underscores."
  if [ -z "${SSO_CLIENT_SECRET:-}" ] && [ "$ASK" = yes ]; then
    read -r -s -p "Client secret of the HRMS, from the SSO administrator (press Enter to add it later): " SSO_CLIENT_SECRET || true
    echo
  fi
  SSO_CLIENT_SECRET=${SSO_CLIENT_SECRET:-}
  [[ $SSO_CLIENT_SECRET != *[[:space:]\$\'\"\`\\#]* ]] || fail "The client secret should have no spaces, quotes, backslashes, dollar or # signs. Ask the SSO administrator for a new one."
  ask HRMS_BASELINE_DATE "Date from which the commission's present structure is in force (YYYY-MM-DD; cannot be changed later)" "2026-01-01"
  [[ $HRMS_BASELINE_DATE =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}$ ]] || fail "Write the date as YYYY-MM-DD."

  APP_URL="https://$SERVER_ADDRESS:$HRMS_HTTPS_PORT"
  umask 077
  cat > .env.new <<SETTINGS
# Written by deploy/install.sh. Every setting is explained in .env.example.
HRMS_APP_URL=$APP_URL
HRMS_HTTPS_PORT=$HRMS_HTTPS_PORT
SITE_HOSTS=$SERVER_ADDRESS

HRMS_DB_PASSWORD=$(secret 40)
HRMS_BASELINE_DATE=$HRMS_BASELINE_DATE

SSO_URL=$SSO_URL
SSO_CLIENT_ID=$SSO_CLIENT_ID
SSO_CLIENT_SECRET=$SSO_CLIENT_SECRET
SETTINGS
  mv .env.new .env
  umask 022
  echo "Written to $(pwd)/.env (readable by root only)."
fi

APP_URL=$(setting HRMS_APP_URL)
SSO=$(setting SSO_URL)
[ -n "$APP_URL" ] || fail "HRMS_APP_URL is empty in .env."
[ -n "$SSO" ] || fail "SSO_URL is empty in .env."

# ---------------------------------------------------------------- the SSO's certificate
# The HRMS fetches keys and tokens from the SSO over HTTPS. When the SSO's certificate is self-signed, Java must be told
# to trust it: certificates/ is given to the server, which adds the *.crt files in it to the ones it trusts.
mkdir -p certificates
CA=certificates/ciaboc-sso.crt
if [[ $SSO == https://* ]] && ! curl -fsS --max-time 15 -o /dev/null "$SSO/.well-known/openid-configuration" 2>/dev/null && [ ! -f "$CA" ]; then
  step "Certificate of the SSO"
  if curl -fsSk --max-time 15 "$SSO/certificate.crt" -o "$CA.new" && openssl x509 -in "$CA.new" -noout 2>/dev/null; then
    echo "Downloaded from $SSO/certificate.crt"
    echo "  Fingerprint (SHA-256): $(fingerprint "$CA.new")"
    echo "  On the SSO server it is shown by:  sudo docker compose exec web openssl x509 -in /etc/nginx/certs/server.crt -noout -fingerprint -sha256"
    if [ "$ASK" = yes ]; then
      read -r -p "Is it the same as on the SSO server? [y/N]: " same || true
      [[ ${same:-} =~ ^[Yy] ]] || { rm -f "$CA.new"; fail "Not trusted. Copy the certificate from the SSO server into $(pwd)/$CA yourself, then run this again."; }
    fi
    mv "$CA.new" "$CA"
    chmod 644 "$CA"
  else
    rm -f "$CA.new"
    warn "Could not download the SSO's certificate from $SSO/certificate.crt."
    warn "Copy it from the SSO server into $(pwd)/$CA, then run this again."
  fi
fi

# Does the SSO answer, under exactly the address in SSO_URL? The ID tokens must name it as their issuer.
issuer=$( (curl -fsS --max-time 15 "$SSO/.well-known/openid-configuration" 2>/dev/null \
        || { [ -f "$CA" ] && curl -fsS --max-time 15 --cacert "$CA" "$SSO/.well-known/openid-configuration" 2>/dev/null; }) \
        | grep -o '"issuer" *: *"[^"]*"' | sed 's/.*"\([^"]*\)"$/\1/') || true
if [ -z "$issuer" ]; then
  warn "The SSO does not answer at $SSO. Signing in will work once this server can reach it."
elif [ "$issuer" != "$SSO" ]; then
  warn "The SSO calls itself $issuer, not $SSO. Set SSO_URL in .env to exactly $issuer and run this again."
else
  echo "The SSO answers at $SSO."
fi

# ---------------------------------------------------------------- start
step "Building and starting (the first time takes a few minutes)"
docker compose up -d --build --wait --remove-orphans || {
  docker compose ps
  fail "Not everything started. The reason is usually near the end of: sudo docker compose logs --tail 50 backend"
}

PORT=$(setting HRMS_HTTPS_PORT)
if command -v ufw >/dev/null && ufw status | grep -q "Status: active"; then
  ufw allow "$PORT/tcp" comment "CIABOC HRMS" >/dev/null
fi

# ---------------------------------------------------------------- done
step "Ready: $APP_URL"
HRMS_FINGERPRINT=$(docker compose exec -T web openssl x509 -in /etc/nginx/certs/server.crt -noout -fingerprint -sha256 | cut -d= -f2) || true
if [ "$FIRST_INSTALL" = yes ]; then
  cat <<DONE

  The browser warns about the certificate until it is installed on each computer once. It can be downloaded from
  $APP_URL/certificate.crt   (SHA-256 fingerprint ${HRMS_FINGERPRINT:-unknown})

  1. Give the SSO administrator these values, to register the HRMS as an application in the SSO:

       Client ID                        $(setting SSO_CLIENT_ID)
       Sign-in address                  $APP_URL/api/login/oauth2/code/sso
       Sign-out address                 $APP_URL/
       Start address                    $APP_URL/api/oauth2/authorization/sso
       Sign-out notification address    $APP_URL/api/auth/backchannel-logout

     and the HRMS permissions and roles in README.md, section "Permissions and roles in the SSO".

  2. The SSO tells the HRMS when someone signs out, so it must trust this server's certificate. On the SSO server,
     in the SSO's folder:

       sudo curl -fsSk $APP_URL/certificate.crt -o certificates/ciaboc-hrms.crt
       sudo docker compose restart sso

     and check that the fingerprint of that file is ${HRMS_FINGERPRINT:-the one shown above}.
DONE
else
  echo "Updated. Settings and data are unchanged."
fi
if [ -z "$(setting SSO_CLIENT_SECRET)" ]; then
  cat <<LATER

  The client secret is not set yet: nobody can sign in until it is. When the SSO administrator gives it to you, add it
  to $(pwd)/.env as  SSO_CLIENT_SECRET=...  and run:  sudo bash deploy/install.sh
LATER
fi
