#!/bin/sh
# 인증서가 새로 바뀌면 nginx가 다시 읽게 한다. 다시 읽지 않으면 갱신해도 예전 인증서를 계속 보낸다.
# nginx 이미지가 켜질 때 /docker-entrypoint.d/ 의 스크립트를 실행한다.
CERT="/etc/letsencrypt/live/${DOMAIN}/fullchain.pem"
(
  last=$(md5sum "$CERT")
  while sleep "${CERT_CHECK_SECONDS:-60}"; do
    now=$(md5sum "$CERT")
    if [ "$now" != "$last" ] && nginx -t -q; then
      nginx -s reload && last=$now && echo "[HTTPS] 새 인증서를 읽었습니다"
    fi
  done
) &
