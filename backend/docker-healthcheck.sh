#!/bin/bash
# Readiness over bash's own TCP support, so the image needs no curl.
set -e
exec 3<>"/dev/tcp/127.0.0.1/${MANAGEMENT_PORT:-9090}"
printf 'GET /actuator/health/readiness HTTP/1.0\r\nHost: localhost\r\n\r\n' >&3
head -n 1 <&3 | grep -q ' 200 '
