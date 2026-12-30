#!/usr/bin/env bash
# 배포 서버에서 새 버전으로 바꾼다. GitHub Actions의 "배포" 버튼이 실행한다 (.github/workflows/deploy.yml, DEPLOY.md 12).
#   사용: deploy.sh <커밋 번호 40자리>
#
# 이미지 받기 → DB 백업 → 새 버전 켜기 → 접속 확인. 켜지지 않으면 이전 버전으로 되돌린다.
# 여기서 출력한 글은 공개된 GitHub 화면에 남으므로, 앱 기록은 서버 파일($LOG)에만 적는다.
set -euo pipefail

REPO_DIR="${REPO_DIR:-$HOME/inout-repo}"
REGISTRY="${REGISTRY:-ghcr.io/jieunstudy0}"
KEEP_FILES=5
SERVICES="backend frontend"

say()  { echo "[배포] $*"; }
fail() { say "중단: $*"; exit 1; }

# 바깥에서 들어오는 것과 같은 주소로 확인한다. 도메인이 새 IP로 바뀌는 중이어도 되도록 이 서버로 바로 보낸다
site() {
    local domain; domain=$(sed -n 's/^DOMAIN=//p' .env | tail -1 | tr -d '\r"')
    if [ -n "$domain" ]; then
        curl -s -m 10 -o /dev/null -w '%{http_code}' --resolve "$domain:443:127.0.0.1" "https://$domain$1"
    else
        curl -s -m 10 -o /dev/null -w '%{http_code}' "${SITE:-http://localhost}$1"
    fi
}

# 켜고, 지금 도는 것이 방금 지정한 이미지인지와 첫 화면·서버 응답이 200인지 본다
start_and_check() {
    docker compose up -d --no-build --wait --wait-timeout 300 >>"$LOG" 2>&1 || return 1
    # 백엔드가 새로 만들어지면 내부 주소가 바뀐다. Nginx가 새 주소와 바뀐 설정 파일을 읽게 다시 만든다
    docker compose up -d --no-build --no-deps --force-recreate --wait --wait-timeout 90 frontend >>"$LOG" 2>&1 || return 1

    local name
    for name in $SERVICES; do
        [ "$(docker inspect -f '{{.Image}}' "$(docker compose ps -q "$name")")" = "$(docker image inspect -f '{{.Id}}' "inout-$name:latest")" ] || return 1
    done
    for _ in 1 2 3 4 5; do
        [ "$(site /actuator/health/liveness)" = 200 ] && [ "$(site /)" = 200 ] && return 0
        sleep 3
    done
    return 1
}

keep_recent() { # 이름이 $1로 시작하는 파일을 최근 것만 남긴다
    # 이름에 날짜가 있어 이름순이 곧 시간순이다
    find "$HOME/backups" -maxdepth 1 -name "$1*" | sort -r | tail -n +$((KEEP_FILES + 1)) | xargs -r rm -f -- || true
}

main() {
    local sha="${1:-}" old name backup now
    [[ "$sha" =~ ^[0-9a-f]{40}$ ]] || fail "커밋 번호 40자리가 필요합니다."

    exec 9>"$HOME/.inout-deploy.lock"
    flock -n 9 || fail "다른 배포가 진행 중입니다."

    cd "$REPO_DIR/inout"
    [ -f .env ] || fail ".env가 없습니다."
    now=$(date +%Y%m%d-%H%M%S)
    mkdir -p "$HOME/backups"; chmod 700 "$HOME/backups"
    LOG="$HOME/backups/deploy-log-$now.txt"; backup="$HOME/backups/deploy-db-$now.sql"
    umask 077
    : >"$LOG"

    # 1. 바꿔도 되는 상태인지 확인 — 여기서 멈추면 서버는 그대로다
    git fetch -q origin main
    old=$(git rev-parse HEAD)
    git merge-base --is-ancestor "$sha" origin/main || fail "main에 없는 커밋입니다."
    git merge-base --is-ancestor "$old" "$sha" || fail "서버에 있는 버전보다 오래된 커밋입니다."
    git diff --quiet HEAD || fail "서버에서 직접 고친 파일이 있습니다. 서버에서 git status로 확인해 주세요."
    for name in $SERVICES; do
        docker image inspect "inout-$name:latest" >/dev/null 2>&1 || fail "되돌릴 이미지(inout-$name:latest)가 없습니다. 처음 한 번은 직접 배포해 주세요."
    done
    say "지금 버전 ${old:0:7} → 새 버전 ${sha:0:7}"

    for name in $SERVICES; do
        docker pull -q "$REGISTRY/inout-$name:$sha" >>"$LOG" 2>&1 \
            || fail "이미지 inout-$name을 받지 못했습니다. GitHub Packages에서 공개(Public)인지, 서버 디스크가 남았는지 확인해 주세요."
    done
    say "새 이미지를 받았습니다."

    # 끝까지 저장된 것만 백업으로 남긴다 (실패한 빈 파일이 쌓여 진짜 백업을 밀어내지 않게)
    docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysqldump -u root --single-transaction --routines "$MYSQL_DATABASE"' \
        </dev/null >"$backup.tmp" 2>>"$LOG" || { rm -f "$backup.tmp"; fail "DB를 백업하지 못했습니다."; }
    [[ "$(tail -1 "$backup.tmp")" == "-- Dump completed"* ]] || { rm -f "$backup.tmp"; fail "DB 백업이 끝까지 저장되지 않았습니다."; }
    mv "$backup.tmp" "$backup"
    say "DB를 백업했습니다 ($(basename "$backup"))."

    # 2. 새 버전으로 바꾸기
    umask 022   # 화면 컨테이너가 읽는 설정 파일은 다른 사용자도 읽을 수 있어야 한다
    git merge -q --ff-only "$sha" >>"$LOG" 2>&1 || fail "새 코드를 받지 못했습니다."
    for name in $SERVICES; do
        docker tag "inout-$name:latest" "inout-$name:previous"
        docker tag "$REGISTRY/inout-$name:$sha" "inout-$name:latest"
        docker rmi "$REGISTRY/inout-$name:$sha" >/dev/null   # 이름만 지운다. 이미지는 latest로 남는다
    done
    say "새 버전을 켭니다. 1~2분 동안 사이트가 열리지 않을 수 있습니다."

    if start_and_check; then
        docker image prune -f >/dev/null 2>&1 || true
        keep_recent deploy-db-; keep_recent deploy-log-
        say "완료: ${sha:0:7} 버전이 정상으로 열립니다."
        return 0
    fi

    # 3. 이전 버전으로 되돌리기 (DB는 되돌리지 않는다)
    docker compose logs --no-color --tail 300 backend >>"$LOG" 2>&1 || true
    say "새 버전이 정상으로 켜지지 않아 ${old:0:7} 버전으로 되돌립니다."
    git reset -q --keep "$old" >>"$LOG" 2>&1 || say "코드를 되돌리지 못했습니다. 서버에서 git status로 확인해 주세요."
    for name in $SERVICES; do docker tag "inout-$name:previous" "inout-$name:latest"; done
    if start_and_check; then
        say "이전 버전으로 되돌렸고 사이트가 열립니다. 이유는 서버의 ~/backups/$(basename "$LOG")에 있습니다."
    else
        say "이전 버전도 켜지지 않습니다. 서버에 접속해 ~/backups/$(basename "$LOG")를 확인해 주세요."
    fi
    exit 1
}

main "$@"
