#!/usr/bin/env bash
# Saves the HRMS database, uploaded documents included, into backups/ and keeps the newest 30 files.
#
#   sudo bash deploy/backup.sh
#
# Every night at 01:00 (sudo crontab -e), with the path of this folder:
#   0 1 * * * bash /opt/ciaboc-hrms/deploy/backup.sh
#
# Keep copies on another computer, together with .env. How to restore one is described in README.md.
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
mkdir -p backups

file="backups/ciaboc-hrms-$(date +%Y-%m-%d-%H%M%S).dump"
docker compose exec -T database pg_dump -U hrms -d hrms -Fc > "$file.part"
mv "$file.part" "$file"
echo "Saved $(pwd)/$file ($(du -h "$file" | cut -f1))"

ls -1t backups/ciaboc-hrms-*.dump | tail -n +31 | xargs -r rm --
