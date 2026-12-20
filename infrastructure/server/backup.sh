#!/bin/sh
# Once a day: the database, then the snapshot files it refers to. Keeps the newest seven of each.
set -eu
while true; do
  now=$(date -u +%Y%m%d-%H%M%S)
  if pg_dump -h postgres -U ichnion -Fc -f /backups/.partial ichnion && mv /backups/.partial "/backups/ichnion-$now.dump" \
    && tar -czf /backups/.partial -C /snapshots . && mv /backups/.partial "/backups/snapshots-$now.tar.gz"; then
    echo "Backup $now finished"
    for kind in ichnion snapshots; do ls -1 /backups/$kind-* | sort -r | tail -n +8 | xargs -r rm --; done
    sleep 86400
  else
    echo "Backup $now failed; trying again in ten minutes" >&2
    sleep 600
  fi
done
