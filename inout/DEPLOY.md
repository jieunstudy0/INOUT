# INOUT 배포 가이드 (AWS EC2 + Docker Compose)

이 문서는 INOUT 프로젝트를 AWS EC2(Amazon Linux 2023 기준) 위에 Docker Compose로 배포하기 위한
**[준비물] → [EC2 초기 세팅] → [Docker 배포] → [로그 확인]** 순서의 실행 가이드다.
이 문서만 따라 하면 별도 시행착오 없이 배포가 완료되도록 작성했다.

- 백엔드: Spring Boot 3.5.7 (Java 17) — `Dockerfile`
- 프론트엔드: React 19 + Vite → Nginx 정적 서빙 + 리버스 프록시 — `frontend/Dockerfile`, `nginx/`
- 오케스트레이션: `docker-compose.yml` (mysql, redis, backend, frontend 4개 컨테이너)
- 로컬 개발(`dev`)과 운영(`prod`)은 완전히 분리된 프로파일이며, 서로 설정이 섞이지 않는다 (§6 참고).

---

## 1. 준비물

### 1.1 AWS 리소스

| 항목 | 내용 |
|---|---|
| EC2 인스턴스 | `t3.small`(최소) 또는 `t3.medium`(권장), Amazon Linux 2023, 스토리지 20GB(gp3) 이상 |
| 보안 그룹(인바운드) | `22`(SSH, 관리자 IP만), `80`(HTTP), `443`(HTTPS, TLS 적용 시) — `3306/6379/8080`은 외부 미개방 |
| 탄력적 IP (선택) | 재부팅 시 IP 고정이 필요하면 할당 |
| 도메인 (선택) | OAuth2 소셜 로그인 콜백 등록 및 HTTPS 적용 시 필요 |

### 1.2 사전에 발급/준비해 둘 값 (`.env`에 채울 값)

이 값들이 없으면 배포 중간에 막히므로 미리 준비한다.

- MySQL 계정/비밀번호 (직접 정하면 됨 — 강력한 비밀번호로)
- JWT 서명 키 — 로컬에서 미리 생성: `openssl rand -base64 32`
- Redis 비밀번호 (직접 정하면 됨)
- 카카오 SMTP 앱 비밀번호 (카카오메일 앱 비밀번호 발급)
- Google / Kakao / Naver OAuth2 Client ID·Secret (각 개발자 콘솔에서 발급, 콜백 URI는 §6 참고)
- (선택) Gemini API 키 — 미설정 시 AI 인사이트 리포트/AI CS 자동화/AI 자동 발주 3개 기능만 비활성화되고 나머지는 정상 동작 (§9 참고)

### 1.3 로컬 PC 준비물

- SSH 클라이언트 (PowerShell 기본 `ssh` 또는 PuTTY)
- Git
- EC2 키페어(`.pem`) 파일

### 1.4 인스턴스를 만들 때 확인할 것

- 인스턴스는 콘솔 오른쪽 위에 **선택된 리전**에 만들어진다. 만들기 전에 리전부터 고른다. 지금 서버는 시드니(`ap-southeast-2`)에 있다.
- 콘솔에 인스턴스가 보이지 않으면 다른 리전을 보고 있는 것이다.

---

## 2. EC2 초기 세팅

### 2.1 SSH 접속

```bash
ssh -i "your-key.pem" ec2-user@<EC2 퍼블릭 IP>
```

### 2.2 Docker / Docker Compose 설치

```bash
sudo dnf update -y
sudo dnf install -y docker git
sudo systemctl enable --now docker
sudo usermod -aG docker $USER
newgrp docker   # 그룹 적용 (또는 재접속)

# Docker Compose v2 플러그인 설치
DOCKER_CONFIG=${DOCKER_CONFIG:-$HOME/.docker}
mkdir -p $DOCKER_CONFIG/cli-plugins
curl -SL https://github.com/docker/compose/releases/latest/download/docker-compose-linux-x86_64 \
  -o $DOCKER_CONFIG/cli-plugins/docker-compose
chmod +x $DOCKER_CONFIG/cli-plugins/docker-compose

# buildx 플러그인 설치 — Amazon Linux 2023의 docker에는 없어서, 빠지면 "compose build requires buildx"로 빌드되지 않는다
V=$(curl -s https://api.github.com/repos/docker/buildx/releases/latest | grep -o '"tag_name": *"[^"]*"' | cut -d'"' -f4)
curl -fSL "https://github.com/docker/buildx/releases/download/$V/buildx-$V.linux-amd64" \
  -o $DOCKER_CONFIG/cli-plugins/docker-buildx
chmod +x $DOCKER_CONFIG/cli-plugins/docker-buildx

docker --version
docker compose version
docker buildx version
```

### 2.3 스왑 설정 (필수 권장)

`t3.small`(2GiB)에서 이미지를 직접 빌드하면 Gradle/npm 빌드 중 메모리 부족(OOM)이 발생할 수 있다.
2GB 스왑을 미리 만들어 둔다.

```bash
sudo fallocate -l 2G /swapfile
sudo chmod 600 /swapfile
sudo mkswap /swapfile
sudo swapon /swapfile
echo '/swapfile swap swap defaults 0 0' | sudo tee -a /etc/fstab
free -h   # Swap 항목에 2.0Gi가 보이면 정상
```

### 2.4 프로젝트 코드 가져오기

```bash
git clone <repository-url> inout
cd inout/inout   # docker-compose.yml, Dockerfile이 위치한 디렉터리
```

---

## 3. Docker 배포

### 3.1 환경 변수 파일 생성

```bash
cp .env.example .env
vi .env   # §5 표를 참고해 change-me 항목을 모두 실제 값으로 교체
```

> ⚠️ `.env`는 `.gitignore`에 의해 git에 절대 커밋되지 않는다. 서버에서만 생성/보관한다.

### 3.2 최초 기동 (이미지 빌드 포함)

```bash
docker compose up -d --build
```

빌드 + 4개 컨테이너(mysql, redis, backend, frontend) 기동까지 수 분 소요될 수 있다.

### 3.3 컨테이너 상태 확인

```bash
docker compose ps
```

`STATUS` 컬럼이 모두 `Up (healthy)`로 표시되어야 한다. `backend`가 계속 재시작 중이라면 DB 접속 정보가 틀렸거나 테이블이 코드와 맞지 않을 수 있다 — §4 로그 확인으로 원인을 먼저 특정한다.

### 3.4 DB 테이블은 Flyway가 만든다

따로 할 일은 없다. 앱이 켜질 때 Flyway가 `src/main/resources/db/migration`의 SQL 파일 중 **아직 실행하지 않은 것만 번호 순서대로** 실행하고, 그다음 하이버네이트가 코드와 테이블이 맞는지 확인한다(`validate`). 다르면 앱이 켜지지 않는다.

| DB 상태 | 하는 일 |
|---|---|
| 빈 DB | V1부터 모두 실행 |
| Flyway를 쓰기 전에 만든 DB (테이블은 있고 기록은 없음) | V1까지 끝난 것으로 표시하고(`BASELINE`) V2부터 실행. 데이터는 그대로 |
| 기록이 있는 DB | 새 파일만 실행 |

어디까지 실행했는지 보기:

```bash
docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -u root "$MYSQL_DATABASE" -e "SELECT version, description, type, success, installed_on FROM flyway_schema_history ORDER BY installed_rank;"'
```

### 3.5 배포 확인

```bash
curl -i http://<EC2 퍼블릭 IP>/actuator/health/liveness
# HTTP 200 + {"status":"UP"} 이 보이면 정상
```

`docker-compose.yml`의 backend 헬스체크 설정은 아래와 동일한 기준을 사용한다.
`test: ["CMD", "wget", "-qO-", "http://localhost:8080/actuator/health/liveness"]`
(`/actuator/health`는 readiness 그룹 상태에 따라 503(DOWN)를 반환할 수 있으므로 컨테이너 생존 확인용으로는 부적합)

브라우저로 `http://<EC2 퍼블릭 IP>/` 접속 후 로그인/상품목록/이미지 로딩까지 확인한다.

### 3.6 재배포 (코드 업데이트 시)

> 자동 배포를 준비했다면 GitHub의 [배포] 버튼을 누른다 (§12). 아래는 서버에서 직접 할 때의 순서다.

```bash
git pull
docker compose up -d --build       # 변경된 서비스만 재빌드 후 교체
docker image prune -f              # 이전 dangling 이미지 정리 (디스크 절약)
```

### 3.7 DB를 바꾸는 버전을 만들고 배포할 때

1. `db/migration`에 다음 번호로 파일을 만든다. 예: `V2__add_delivery_memo.sql`에 `ALTER TABLE delivery ADD COLUMN memo VARCHAR(100) NULL;`
2. 엔티티도 함께 고친다. 테이블이나 칸이 빠지면 테스트에서 앱이 켜지지 않아 합치기 전에 알 수 있다.
   - `V1__init.sql`에서 `enum(...)`인 칸(10개)에 값을 더할 때는 칸을 바꾸는 파일도 만든다. 값 목록이 다른 것은 켜질 때 확인하지 않으므로, 새 값을 저장하는 테스트를 함께 쓴다.
3. 배포 전에 DB를 백업하고 평소처럼 배포한다(§3.6). 서버에서 `ALTER TABLE`을 직접 실행하지 않는다.

- **한 번 배포한 파일은 고치지 않는다.** 내용이 달라지면 Flyway가 알아채고 앱을 켜지 않는다. 바꿀 것이 있으면 새 번호로 만든다.
- 칸을 지우거나 이름을 바꿀 때는 두 번에 나눈다. 먼저 그 칸을 쓰지 않는 코드를 배포하고, 다음 배포에서 지운다. 그래야 이전 코드로 되돌릴 수 있다.
- MySQL은 `ALTER TABLE`을 되돌리지 못한다. 파일 하나에는 변경을 하나씩 넣는다. 도중에 실패하면 반영된 것을 손으로 정리하고 `flyway_schema_history`의 실패한 줄을 지운 뒤 다시 켠다.

> 아래는 **Flyway를 넣기 전**에 더한 칸의 기록이다. Flyway를 처음 배포하기 전에 모두 있어야 한다(V1을 건너뛰므로 빠진 칸을 채워 주지 않는다).
> 2026-12-30에 배포한 서버에는 모두 들어 있다. 더 오래된 DB라면 데이터를 백업하고 빠진 칸을 아래 SQL로 먼저 맞춘다.

**예치금 거래의 원래 건 칸** (`deposit_history.source_type`, `source_id`)

```bash
docker compose exec mysql mysql -u root -p "$MYSQL_DATABASE" -e "
ALTER TABLE deposit_history
  ADD COLUMN source_type VARCHAR(20) NULL,
  ADD COLUMN source_id BIGINT NULL;"
```

1. 위 ALTER 실행 → 2. `docker compose up -d --build`로 새 코드 배포
3. 앱이 뜰 때 `DepositHistorySourceRunner`가 예전 거래의 원래 건을 한 번 채운다. 로그에서 결과를 확인한다.

```bash
docker compose logs backend | grep "원래 건"
# [예치금] 예전 거래에 원래 건을 채웠습니다: {CHARGE_REQUEST=…, ORDER_PAYMENT=…, UNKNOWN=…}
```

- `UNKNOWN`은 설명 글로도 원래 건을 찾지 못한 거래다. 상세 화면에서 "원래 건 정보 없음"으로 보이고, 금액·잔액·설명은 그대로 보인다.
- 다시 시작해도 비어 있는 거래만 채우므로 두 번째부터는 할 일이 없다.
- `mysql`·`backend`는 `docker-compose.yml`의 서비스 이름, `$MYSQL_DATABASE`는 `.env`의 DB 이름이다 (기본 `inout`). `.env`를 불러온 셸에서 실행하거나 DB 이름을 직접 적는다.

**하루 결제 한도의 날짜** (`user.deposit_used_date`)

```bash
docker compose exec mysql mysql -u root -p "$MYSQL_DATABASE" -e "ALTER TABLE user ADD COLUMN deposit_used_date DATE NULL;"
```

- 비어 있어도 된다. 예전에 쌓인 `today_used_deposit`은 날짜가 없어 오늘 쓴 금액으로 보지 않는다.

**도착 예정일과 휴대폰 알림** (`delivery.expected_date`, `push_subscription`)

```bash
docker compose exec mysql mysql -u root -p "$MYSQL_DATABASE" -e "
ALTER TABLE delivery ADD COLUMN expected_date DATE NULL;
CREATE TABLE push_subscription (
  push_subscription_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  endpoint VARCHAR(700) NOT NULL UNIQUE,
  p256dh VARCHAR(120) NOT NULL,
  auth VARCHAR(40) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  INDEX idx_push_subscription_user (user_id)
);"
```

- 표는 휴대폰 알림을 쓰지 않아도 만들어야 한다 (`validate`가 확인한다).
- 새 알림 종류(`DELIVERY_ARRIVED`, `STOCK_LOW`)는 예전 DB의 값 제한(`notification_chk_1`)에 막힌다. 서버가 켜질 때 `EnumCheckDropRunner`가 없애므로 따로 할 일은 없다.
- 휴대폰 알림은 `.env`에 `VAPID_PRIVATE_KEY`를 넣고 **HTTPS 주소로 접속할 때만** 동작한다. IP 주소(http)로 접속하면 켜는 스위치가 보이지 않는다.

### 3.8 배포 서버에 시연용 데모 데이터 넣기

면접관이 바로 눌러 볼 수 있게 로컬과 같은 데모 데이터(매장 5곳·상품 64종·최근 3주 발주·배송·실사·예치금)를 넣는다.
**DB를 비우고 새로 만들므로 있던 데이터는 지워진다.** 먼저 백업한다.

```bash
mkdir -p ~/backups
docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysqldump -u root --single-transaction --routines "$MYSQL_DATABASE"' > ~/backups/inout-$(date +%Y%m%d).sql
tail -1 ~/backups/inout-$(date +%Y%m%d).sql   # -- Dump completed on ... 이면 정상
```

**1) `.env` 바꾸기**

| 이름 | 값 | 이유 |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | `prod,demo` | 운영 설정은 그대로 두고 데모 데이터 생성기만 켠다 |
| `DEMO_PASSWORD` | 공개 저장소에 없는 비밀번호 | README의 로컬 비밀번호(`inout1234!`) 그대로거나 비어 있으면 앱이 켜지지 않는다 (`DemoPassword`) |
| `GEMINI_API_KEY` | 켜려면 **무료 등급** 키, 끄려면 줄을 지운다 | 비밀번호를 아는 사람은 AI 기능을 부를 수 있다. 결제가 연결된 키면 요금이 나갈 수 있고, 무료 등급이면 한도를 넘을 때 AI만 멈춘다 |
| `SPRING_MAIL_PASSWORD` | 켜려면 메일 앱 비밀번호, 끄려면 아무 값(예: `disabled`) | 데모 계정 주소(`@test.com`)는 실제로 있는 남의 도메인이라, 켜도 그 주소로는 보내지 않는다(`MailComponent`). 운영 설정에서 필수라 줄을 지우면 앱이 켜지지 않는다 |

**2) DB를 비우고 다시 켜기**

```bash
docker compose stop backend
docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -u root -e "DROP DATABASE \`$MYSQL_DATABASE\`; CREATE DATABASE \`$MYSQL_DATABASE\`;"'
docker compose up -d
docker compose logs -f backend   # "데모 데이터를 새로 만듭니다" → "Started InoutApplication" 이 보이면 Ctrl+C
```

- 비어 있는 DB라 Flyway가 테이블을 만든 뒤 `DummyDataInitializer`가 데모 데이터를 만든다. 몇 분 걸릴 수 있다.
- DB를 다시 만들어도 앱 계정(`MYSQL_USER`)의 권한은 DB 이름에 걸려 있어 그대로 남는다.

**3) 확인하기**

```bash
docker compose logs backend 2>&1 | grep -E "Started Inout|APPLICATION FAILED|Schema-validation" | tail -3
```

- 데모 계정은 로컬과 같고(`admin1@test.com`, `owner1@test.com`, `emp1@test.com` …) 비밀번호만 `DEMO_PASSWORD`다. README에 공개하는 값이므로 다른 곳에서 쓰지 않는 비밀번호로 정한다.
- 여러 사람이 함께 쓰므로 `demo` 프로필에서는 데모 계정(`@test.com`)이 비밀번호를 틀려도 잠기지 않고, 비밀번호 변경·재설정도 막힌다 (`DemoAccounts`). 일반 가입 계정은 5번 틀리면 잠긴다.
- `demo`를 켜면 서버가 켜져 있는 날 **매일 밤 12시(한국 시각)에 데모 데이터를 그날 날짜로 새로 만든다** (`DummyDataScheduler`). 누가 데이터를 바꿔도 다음 날 원래대로 돌아온다. 바로 되돌리려면 본사 관리자로 `POST /api/dummy/reset`.
- 비밀번호를 아는 사람은 본사 관리자로 들어올 수 있다. 시연할 때만 서버를 켜고, 끝나면 중지한다.

### 3.9 중지했던 서버를 다시 켤 때

서버는 시연할 때만 켜고 끝나면 **[인스턴스 중지]**한다. **[인스턴스 종료](Terminate)는 서버와 데이터를 모두 지우니 누르지 않는다.**

**그대로 남는 것** — 따로 할 일 없음

| 항목 | 이유 |
|---|---|
| DB 데이터 (데모 데이터, 결제 기록) | Docker 볼륨(`mysql-data`)에 저장된다 |
| `.env` (데모 비밀번호, 토스 키 등) | 서버 디스크의 파일이다 |
| 컨테이너 4개 | Docker가 부팅 때 켜지고(`systemctl enable docker`), 컨테이너는 `restart: unless-stopped`라 저절로 다시 뜬다 |
| 스왑 2GB | `/etc/fstab`에 적혀 있다 |

**바뀌는 것: 퍼블릭 IP** — 탄력적 IP를 붙이지 않아 켤 때마다 바뀐다.

> **HTTPS를 적용했다면(§10) 1·2·4번만 한다.** 새 IP는 `inout-duckdns`가 도메인에 알리므로 `.env`를 고치지 않는다. 켜고 몇 분 뒤 `https://<이름>.duckdns.org`로 들어간다. SSH는 `ec2-user@<이름>.duckdns.org`로도 된다.

1. AWS 콘솔 → EC2 → 인스턴스 → [인스턴스 시작]. 상태 검사가 통과하면 **새 퍼블릭 IPv4 주소**를 확인한다.
2. 내 PC에서 새 IP로 접속한다. 접속이 안 되면(`Connection timed out`) 보안 그룹의 22번 소스를 [내 IP]로 다시 고른다.
   ```powershell
   ssh -i "키파일.pem 경로" ec2-user@<새 퍼블릭 IP>
   ```
3. `.env`의 주소 세 줄(`APP_SERVER_URL`, `APP_FRONTEND_URL`, `CORS_ALLOWED_ORIGINS`)을 새 IP로 바꾸고 백엔드를 다시 만든다. 옛 IP는 `.env`에서 찾으므로 직접 적지 않는다.
   ```bash
   cd ~/inout-repo/inout
   OLD_IP=$(grep '^APP_SERVER_URL=' .env | sed -E 's#.*//([0-9.]+).*#\1#')
   NEW_IP=$(curl -s https://checkip.amazonaws.com)
   echo "옛 IP: $OLD_IP → 새 IP: $NEW_IP"
   if [[ "$NEW_IP" =~ ^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$ ]] && [ "$OLD_IP" != "$NEW_IP" ]; then sed -i "s#http://$OLD_IP#http://$NEW_IP#g" .env; docker compose up -d --force-recreate backend; echo "바꾸고 백엔드를 다시 켰습니다"; else echo "바꿀 것이 없습니다"; fi
   ```
   주소를 그대로 두면 카드 결제 뒤 돌아오는 주소와 CORS가 옛 IP로 가서 결제·로그인 이동이 실패한다.
4. 1분쯤 뒤 확인한다. 앱이 켜지는 데 50초쯤 걸린다.
   ```bash
   docker compose ps                                                        # 4개 모두 Up (healthy)
   curl -s -o /dev/null -w "상태 확인: %{http_code}\n" http://localhost/actuator/health/liveness   # 200
   docker compose logs backend 2>&1 | grep -E "Started Inout|APPLICATION FAILED|카드 결제" | tail -3
   ```
   `토스페이먼츠로 결제합니다 (테스트 키)`가 보여야 카드 충전이 된다.
5. 브라우저에서 `http://<새 퍼블릭 IP>/`로 들어간다. 예전 화면이 보이면 `Ctrl+F5`.

**알아 둘 점**
- 데모 데이터는 만든 날 기준 "최근 3주"다. 오래 꺼 뒀다 켜면 날짜가 지난 날짜로 보인다. 날짜를 새로 맞추려면 본사 관리자로 `POST /api/dummy/reset`을 부르거나, 켜 둔 채 밤 12시를 넘긴다. 꺼져 있던 날의 12시는 건너뛰고, 다시 켰다고 새로 만들지는 않는다.
- 같은 주소의 탭끼리는 로그인을 함께 쓴다. 본사·점주·직원을 동시에 보려면 일반 창·시크릿 창·다른 브라우저로 나눈다.
- 구글·카카오·네이버 로그인을 쓰려면 각 콘솔의 콜백 주소도 새 IP로 바꿔야 한다. 주소를 고정하려면 탄력적 IP를 붙인다(꺼 둔 동안에도 요금이 나온다).
- 코드를 새로 올릴 때는 이 순서 뒤에 §3.6(재배포)을 한다. DB에 칸이 더해지는 버전이면 §3.7을 먼저 본다.

---

## 4. 로그 확인

### 4.1 기본 명령어

```bash
docker compose ps                     # 전체 컨테이너 상태 요약
docker compose logs -f backend        # 백엔드 실시간 로그 (Ctrl+C로 종료)
docker compose logs -f frontend       # Nginx 로그
docker compose logs --tail=200 mysql  # 최근 200줄만
docker stats                          # 컨테이너별 실시간 CPU/메모리 사용량
```

### 4.2 자주 발생하는 문제와 확인 방법

| 증상 | 확인 방법 | 원인/조치 |
|---|---|---|
| `backend`가 `unhealthy`인데 앱 로그는 정상처럼 보임 | `docker compose ps` + `docker compose logs backend` + `docker compose exec backend wget -qO- http://localhost:8080/actuator/health/liveness` | 헬스체크 기준은 `/actuator/health/liveness`가 맞다. (`docker-compose.yml`과 동일: `test: ["CMD", "wget", "-qO-", "http://localhost:8080/actuator/health/liveness"]`) `/actuator/health`는 readiness 의존성(DB/Redis 등) 상태에 따라 503을 반환할 수 있으므로 생존 확인 기준으로 사용하지 않는다. |
| `backend`가 계속 재시작(`Restarting`) | `docker compose logs backend` 에서 `PlaceholderResolutionException` 또는 `Unsatisfied dependency` 검색 | `.env`에 필수 값(JWT_SECRET, SPRING_DATASOURCE_* 등) 누락 — §5 표 재확인 |
| `backend`가 `Schema-validation` 에러로 재시작 | 로그에 `Missing table` 문구 | §3.4(최초 스키마 생성)를 아직 안 함 |
| 이미지가 안 뜸(404) | 브라우저 개발자도구 Network 탭에서 `/uploads/...` 응답 코드 확인 | `nginx/app.conf`의 `/uploads/` 프록시 설정과 `WebConfig`의 `permitAll()` 매핑이 맞는지 확인 |
| 소셜 로그인 콜백 실패 | `docker compose logs backend`에서 `redirect_uri_mismatch` 검색 | OAuth2 콘솔에 등록한 콜백 URI와 `APP_FRONTEND_URL`이 일치하는지 확인 (§6) |
| `mysql`/`redis`가 `unhealthy` | `docker compose logs mysql` / `docker compose logs redis` | 비밀번호에 특수문자로 인한 파싱 오류 여부, 볼륨 권한 문제 확인 |
| 메모리 부족으로 컨테이너가 죽음(OOMKilled) | `docker compose ps` 후 `docker inspect <container> --format='{{.State.OOMKilled}}'` | §2.3 스왑 설정 여부 확인, 필요 시 `t3.medium`으로 업그레이드 |

### 4.3 컨테이너 재기동 / 초기화

```bash
docker compose restart backend        # 백엔드만 재시작
docker compose down                   # 전체 중지 (볼륨은 유지되어 데이터 보존됨)
docker compose down -v                # ⚠️ 전체 중지 + 볼륨 삭제 (DB 데이터까지 완전 초기화 — 신중히 사용)
```

---

## 5. 환경 변수 전체 목록 (`.env`)

`.env.example`을 복사해 사용하며, **change-me로 표시된 항목은 반드시 실제 값으로 교체**해야 한다.

| 변수명 | 필수 여부 | 설명 | 예시 / 기본값 |
|---|---|---|---|
| `SPRING_PROFILES_ACTIVE` | 필수 | 활성 프로파일 | `prod` |
| `MYSQL_DATABASE` | 필수 | 운영 DB 스키마명 | `inout` |
| `MYSQL_USER` / `MYSQL_PASSWORD` | 필수 | 앱 접속용 DB 계정 | 강력한 비밀번호로 교체 |
| `MYSQL_ROOT_PASSWORD` | 필수 | MySQL root 비밀번호 | 강력한 비밀번호로 교체 |
| `SPRING_DATASOURCE_URL` | 필수 (기본값 없음) | JDBC 접속 URL (compose 내부망: `jdbc:mysql://mysql:3306/inout?...`) | `.env.example` 기본값 그대로 사용 가능 |
| `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD` | 필수 (기본값 없음) | 위 `MYSQL_USER`/`MYSQL_PASSWORD`와 동일 값 | - |
| `JWT_SECRET` | 필수 (기본값 없음) | JWT 서명 키 (Base64 32바이트 이상 또는 hex 64자 이상) | `openssl rand -base64 32` |
| `PERSONAL_DATA_KEY` | 필수 (기본값 없음) | 계좌번호 암호화 키 (Base64 32바이트). 한 번 정하면 바꾸지 않고 DB와 다른 곳에 백업한다. 잃어버리면 저장된 계좌번호를 읽을 수 없다 | `openssl rand -base64 32` |
| `REDIS_HOST` | 필수 (기본값 없음) | Redis 접속 호스트 — compose 내부망에서는 반드시 서비스명 `redis` | `redis` |
| `REDIS_PORT` | 선택 | Redis 포트 | 기본값 `6379` |
| `REDIS_PASSWORD` | 필수 | Redis 비밀번호 (`docker-compose.yml`의 `--requirepass`와 연동) | 강력한 비밀번호로 교체 |
| `APP_SERVER_URL` | 필수 | 백엔드 공개 URL (메일 링크 등에 사용) | `https://your-domain.com` |
| `APP_FRONTEND_URL` | 필수 | 프론트 공개 URL (OAuth2 리다이렉트 베이스) | `https://your-domain.com` |
| `CORS_ALLOWED_ORIGINS` | 필수 | 허용 오리진 (쉼표 구분 복수 가능) | `https://your-domain.com` |
| `SPRING_MAIL_PASSWORD` | 필수 (기본값 없음) | 카카오 SMTP 앱 비밀번호 | change-me |
| `GEMINI_API_KEY` | 선택 | Gemini AI API 키 — AI 인사이트 리포트 / AI CS 자동 분류·답변 초안 / AI 지능형 재고 분석·자동 발주 3개 기능이 공유 (미설정 시 3개 기능만 비활성화, 나머지 서비스는 정상 동작) | 미설정 가능 |
| `GOOGLE_CLIENT_ID` / `GOOGLE_CLIENT_SECRET` | 필수 (기본값 없음) | Google OAuth2 앱 키 | 콘솔에서 발급 |
| `KAKAO_CLIENT_ID` / `KAKAO_CLIENT_SECRET` | 선택 (`:not-configured` 기본값 있음) | Kakao OAuth2 앱 키 — 프론트에서 "준비중" 배지로 막아둔 동안은 비워둬도 기동됨. 사업자등록(이메일 동의항목) 후 채우고 `LoginPage.jsx`의 enabled를 true로 전환 | 콘솔에서 발급 |
| `NAVER_CLIENT_ID` / `NAVER_CLIENT_SECRET` | 선택 (`:not-configured` 기본값 있음) | Naver OAuth2 앱 키 — 검수 통과 전까지는 비워둬도 기동됨. 검수 통과 후 채우고 `LoginPage.jsx`의 enabled를 true로 전환 | 콘솔에서 발급 |
| `VAPID_PRIVATE_KEY` | 선택 | 휴대폰 알림(Web Push) 서명용 개인 키. 만드는 명령은 `.env.example`. 바꾸면 알림을 켠 기기가 모두 다시 켜야 한다 | 미설정 시 휴대폰 알림만 꺼짐 |
| `PUSH_CONTACT` | 선택 | 브라우저 회사가 문제를 알릴 곳 (`https://` 또는 `mailto:`) | 서비스의 https 주소 |
| `SLACK_WEBHOOK_URL` | 선택 | 서버 오류를 알릴 슬랙 채널의 주소 (§13) | 미설정 시 알리지 않음 |
| `UPLOAD_PATH` | 선택 | 컨테이너 내부 업로드 경로 (볼륨 마운트 대상, 변경 불필요) | `/app/uploads` |

> "필수 (기본값 없음)"으로 표시된 변수는 `.env`에서 누락되면 컨테이너가 기동 즉시 에러를 내며 재시작을 반복한다 (§4.2 참고). 이는 의도된 동작이다 — 값이 없는 채로 조용히 잘못된 기본값(예: `localhost`)으로 기동되는 것을 막기 위함이다.

---

## 6. Nginx / OAuth2 설정 참고 사항

- 별도 환경 변수는 없으며, `frontend/Dockerfile` 빌드 시 `nginx/default.conf`(HTTP)와 `nginx/app.conf`(화면·백엔드 연결, HTTPS와 같이 씀)가 이미지에 포함된다. HTTPS 설정은 §10.
- `backend` 서비스명이 `docker-compose.yml`과 일치해야 한다 (`upstream inout_backend { server backend:8080; }`).
- 프론트(`apiClient.js`)는 `baseURL='/api'` 상대경로를 사용하므로, 프론트 정적 파일과 백엔드 API가 **반드시 동일 오리진**으로 노출되어야 한다 — 이 Nginx 설정이 그 역할(리버스 프록시)을 담당한다.
- 도메인을 붙이고 HTTPS(TLS)를 적용하려면 `server_name`을 실제 도메인으로 바꾸고, 443 리스너 + 인증서(예: `certbot --nginx` 또는 ACM+ALB)를 추가해야 한다. 현재 설정은 HTTP(80)만 처리한다.
- OAuth2 각 플랫폼 개발자 콘솔에는 콜백 URI `https://<도메인>/login/oauth2/code/{google|kakao|naver}`를 등록해야 한다 (`APP_FRONTEND_URL`과 실제 배포 도메인이 일치해야 함).

---

## 7. 로컬 개발(dev) vs 운영(prod) 설정 분리 검증 결과

배포 준비와 별개로, 로컬 개발 환경이 운영 설정과 충돌 없이 독립적으로 동작하는지 검증하고 다음을 보완했다.

- **기본 프로파일**: `application.properties`에 `spring.profiles.active=dev`를 기본값으로 추가했다. 시스템 환경 변수/실행 옵션이 이 값보다 항상 우선하므로, Docker 배포 시 주입되는 `SPRING_PROFILES_ACTIVE=prod`가 안전하게 이 기본값을 덮어쓴다. 결과적으로 로컬은 `./gradlew bootRun`만으로 별도 설정 없이 `dev`로 기동되고, 운영은 항상 명시적으로 `prod`로 기동된다.
- **`spring.profiles.include` 위치 수정**: 기존에 `application-dev.properties` 내부에 있던 `spring.profiles.include=secret` 선언은 Spring Boot 3.x에서 `InvalidConfigDataPropertyException`을 유발하는 잘못된 위치였다 (프로필 전용 파일 안에서는 `include` 선언이 금지됨). 이를 `application.properties`(비-프로필 전용 파일)에 `spring.profiles.group.dev=secret`으로 이전해 정상 동작하도록 수정했다.
- **로컬 JWT 기본값 추가**: `application-secret.properties`(로컬 전용, git 미포함) 없이도 `./gradlew bootRun`이 바로 기동되도록 `application.properties`에 dev 전용 JWT 시크릿 기본값을 추가했다. 우선순위상 `application-secret.properties`가 존재하면 그 값이 항상 이 기본값을 덮어쓰며, `prod`는 별도로 `JWT_SECRET` 환경 변수가 없으면 여전히 기동이 차단되므로 운영 안전성에는 영향이 없다.
- **`application-prod.properties`의 로컬 전용 잔재 제거**: `spring.data.redis.host`에 남아있던 `localhost` 기본값을 제거했다. 컨테이너 환경에서 `REDIS_HOST`가 누락되면 "localhost"로 조용히 오작동하는 대신 기동 시점에 즉시 실패하도록 변경했다 (§5의 "필수(기본값 없음)" 표기와 일치).
- **검증 결과**: `SPRING_PROFILES_ACTIVE` 등 시스템 환경 변수를 전혀 설정하지 않은 상태에서 `./gradlew bootRun`을 실행해 `dev` 프로파일로 정상 기동(`Started InoutApplication ...`)됨을 직접 확인했다. (참고: 로컬에 Redis가 떠 있지 않으면 기동 후 더미데이터 초기화 단계에서 Redis 연결 오류가 발생하는데, 이는 기존과 동일한 로컬 인프라 의존성이며 이번 설정 분리 작업과는 무관하다 — 로컬 Redis를 띄우면 정상 동작한다.)

---

## 8. AWS EC2 `t3.small` 적합성 최종 점검

### 8.1 런타임(기동 후) 메모리 관점 — 사용 가능

`docker-compose.yml`에 설정된 컨테이너별 메모리 상한(`mem_limit`) 합계는 다음과 같다.

| 서비스 | mem_limit | 비고 |
|---|---|---|
| mysql | 512m | |
| redis | 160m | `maxmemory 128mb` + 오버헤드 |
| backend (Spring Boot) | 768m | `-XX:MaxRAMPercentage=75.0`로 컨테이너 한도 내 자동 조절 |
| frontend (Nginx) | 64m | |
| **합계** | **~1.5GB** | t3.small 총 2GiB 중 |

OS + Docker 데몬 오버헤드(약 300~400MB)를 감안하면 **런타임 상시 운영은 t3.small(2GiB)에서 가능**하지만
여유 메모리가 500MB 이하로 빠듯하다. 트래픽이 늘거나 배치(AI 자동발주 스케줄러 등)가 겹치는 시점에는 스와핑이 발생할 수 있다.

### 8.2 빌드(이미지 생성) 시점 — 주의 필요

`docker compose up -d --build`를 **EC2 위에서 직접 실행**하면, `Dockerfile`의 Gradle 빌드 스테이지와
`frontend/Dockerfile`의 `npm run build`가 EC2 메모리를 사용한다. Gradle 데몬 + 컴파일러가 2GiB 한도에서
간헐적으로 OOM killed될 수 있다.

**대응 방안 (택 1):**

1. **(권장) §2.3의 2GB 스왑을 미리 설정**한다. 빌드 시간이 다소 늘어나지만 EC2 사양 변경 없이 안전하게 해결된다.
2. **이미지를 로컬/CI에서 빌드해 레지스트리(ECR 등)에 push하고, EC2에서는 pull만** 한다. 가장 안전하고 배포 속도도 빠르지만 ECR 설정이 추가로 필요하다.
3. 최초 배포 시에만 `t3.medium`으로 기동해 이미지를 빌드한 뒤, 이후 `t3.small`로 다운사이징한다.

### 8.3 추가 권장 설정

- **스왑 필수**: §2.3의 2GB 스왑은 t3.small 환경에서 선택이 아닌 사실상 필수로 권장한다.
- **불필요 서비스 비활성화**: `DummyDataScheduler`/`DummyDataInitializer`는 `dev` 프로파일 전용으로 이미 제한되어 있어 `prod`에서는 실행되지 않음 — 별도 조치 불필요.
- **모니터링**: `docker stats`로 컨테이너별 실사용 메모리를 배포 직후 1~2일 관찰해 `mem_limit` 값을 재조정할 것을 권장한다.
- **로그 로테이션**: `logs-data` 볼륨이 무한정 커질 수 있으니, 운영 안정화 후 로그 보관 기간 정책을 점검한다.
- **HTTPS**: 소셜 로그인(OAuth2) 콜백 및 실제 서비스 운영을 고려하면 도메인 연결 + TLS(Let's Encrypt 등) 적용을 다음 단계로 권장한다.
- **백업**: `mysql-data` 볼륨에 대한 정기 스냅샷(EBS 스냅샷 또는 `mysqldump` cron) 설정을 권장한다.

### 8.4 결론

- **런타임**: t3.small(2GiB)에서 4개 컨테이너(mysql/redis/backend/frontend) 동시 운영이 가능하나 여유가 크지 않다. 트래픽이 적은 포트폴리오/데모 용도로는 충분하다.
- **빌드**: EC2에서 직접 이미지를 빌드할 계획이라면 스왑 설정이 사실상 필수다. 이후 운영 트래픽이 늘어난다면 `t3.medium`으로의 업그레이드를 권장한다.

---

## 9. AI 기능(Gemini) 배포 후 운영 참고

이번에 추가된 **AI 고객 문의(CS) 자동 분류·답변 초안 생성**과 **AI 지능형 재고 분석·자동 발주 제안** 기능을 배포 전 최종 점검한 결과와 운영 시 참고할 내용을 정리한다.

### 9.1 구성 요소 요약

| 기능 | 자동 실행 | 수동 트리거 API | 처리/승인 API | 대시보드 위젯 |
|---|---|---|---|---|
| AI 운영 인사이트 리포트 | 없음(수동 전용) | `GET /api/admin/ai/insight` | - | - |
| AI CS 자동 분류·답변 초안 | `AiCsScheduler` — 10분마다(KST) | `POST /api/admin/ai/cs-classify` | 문의 상세에서 `[답변란에 적용하기]` | "AI CS 처리 현황" (대기 N건 / AI 초안 완료 M건) |
| AI 지능형 재고 분석·자동 발주 | `AiAutoOrderScheduler` — 매일 자정(KST) | `POST /api/admin/ai/auto-order-analyze` | `PATCH /api/admin/orders/{orderId}/ai-approve` | "✨ AI 스마트 발주 제안" (대기 N건) |

### 9.2 권한(SecurityConfig) 검증 결과 — 수정 불필요

이번에 추가된 두 엔드포인트 모두 기존 규칙만으로 이미 안전하게 보호되고 있음을 확인했다.

- `POST /api/admin/ai/auto-order-analyze`, `PATCH /api/admin/orders/{orderId}/ai-approve` 는 둘 다 `/api/admin/**` 하위 경로이므로 `SecurityConfig`의 `.requestMatchers("/api/admin/**").hasRole("ADMIN")` 규칙에 그대로 포함된다.
- `OrderAdmController`는 클래스 레벨에 `@PreAuthorize("hasRole('ADMIN')")`가 추가로 걸려 있어, 필터 체인(SecurityConfig) + 메서드 보안(`@PreAuthorize`) 이중으로 보호된다.
- 별도 코드 수정 없이 기존 컨벤션(신규 관리자 API는 `/api/admin/**` 하위에만 두면 자동으로 보호됨)을 그대로 따르고 있어 안전하다.

### 9.3 환경 변수 — 추가로 필요한 값 없음

- 이번 AI 자동 발주 고도화로 인해 **새로 추가해야 하는 필수 환경 변수는 없다.** 기존 `GEMINI_API_KEY` 하나를 AI 인사이트 리포트/AI CS 자동화/AI 자동 발주 3개 기능이 공유한다 (§5, §1.2 참고).
- `GEMINI_API_KEY` 미설정 시: 수동 트리거 API는 예외(`InoutException`, GEMINI 미설정 코드)를 반환하고, 스케줄러는 동일 예외를 로그로만 남기고 조용히 스킵한다 — 키가 없어도 컨테이너가 재시작되거나 다른 기능이 멈추지 않는다.
- `gemini.model`(`gemini-2.5-flash`)은 `application.properties`(공통)에 고정되어 있으며 프로파일별로 override하지 않는다. 모델을 바꾸고 싶다면 환경 변수화하지 말고 이 값을 직접 수정 후 재배포하는 것을 권장한다(운영 중 실수로 바뀌는 것을 방지).

### 9.4 스케줄러 타임존 — 이번 점검에서 발견해 수정한 배포 이슈

`AiCsScheduler`, `AiAutoOrderScheduler`를 포함한 기존 4개의 `@Scheduled` cron 작업에 **타임존이 명시되어 있지 않았다.** EC2/Docker 컨테이너의 기본 OS 타임존은 대개 UTC이므로, 이 상태로 배포하면 다음과 같이 의도한 한국 시간과 9시간이 어긋나는 문제가 있었다.

| 스케줄러 | 의도한 실행 시각(KST) | 수정 전 실제 실행 시각(컨테이너가 UTC일 때) |
|---|---|---|
| `AiAutoOrderScheduler` | 매일 자정 | 매일 오전 9시 (KST) |
| `DeliveryScheduler` | 매일 오전 9시 | 매일 오후 6시 (KST) |
| `DummyDataScheduler`(dev 전용) | 매일 새벽 4시 | 매일 오후 1시 (KST) |
| `AiCsScheduler` | 10분마다 | (주기 자체는 영향 없음, 정책 일관성을 위해 동일 처리) |

**수정 내용:**

1. 4개 스케줄러의 `@Scheduled(cron = ...)`에 모두 `zone = "Asia/Seoul"`을 명시했다 — 배포 환경(컨테이너/서버 OS)의 타임존 설정과 무관하게 항상 한국 시간 기준으로 정확히 동작한다 (가장 근본적인 수정).
2. `docker-compose.yml`의 `backend` 서비스에 `TZ: Asia/Seoul` 환경 변수를 추가했다 — 스케줄러 동작 자체는 1번으로 이미 보장되지만, 로그 타임스탬프 등 컨테이너 내부의 다른 시간 표기도 한국 시간으로 통일하기 위함이다.
3. `application.properties`에 `spring.task.scheduling.pool.size=3`을 추가했다 — 기본값(1)으로는 스케줄러 1개만 동시 실행 가능해, 한 작업(예: Gemini API 응답 대기)이 길어지면 다른 스케줄러 실행이 밀릴 수 있다. 현재 최소 3개(AiCsScheduler/AiAutoOrderScheduler/DeliveryScheduler)가 상시 등록되므로 풀 크기를 늘려 서로 영향을 주지 않도록 했다.

### 9.5 배포 후 정상 동작 확인 방법

```bash
docker compose logs -f backend | grep -E "AI (CS 자동화|자동 발주)"
```

- 10분 이내에 `[AI CS 자동화 스케줄러] 실행 시작` 로그가 보이면 정상.
- 자정 무렵(로그 타임스탬프가 한국 시간 기준 00:0x인지 확인) `[AI 자동 발주 스케줄러]` 관련 로그가 보이면 정상.
- 스케줄러를 기다리지 않고 즉시 확인하려면, 관리자 로그인 후 대시보드에서 "지금 분석 실행"(AI CS) / "재고 분석 즉시 실행"(AI 자동 발주) 버튼을 눌러 수동 트리거로 바로 테스트할 수 있다.

---

## 10. HTTPS 적용 (PWA 설치·알림에 필요)

PWA(홈 화면 설치, 서비스 워커)와 휴대폰 알림은 **HTTPS 주소에서만** 동작한다. IP 주소(`http://1.2.3.4`)로는 설치 안내가 뜨지 않는다.
무료 도메인(DuckDNS)과 무료 인증서(Let's Encrypt)를 쓴다. `.env`에 `COMPOSE_FILE`을 적으면 `docker-compose.https.yml`이 덧붙어 아래가 함께 켜진다.

| 컨테이너 | 하는 일 |
|---|---|
| `inout-frontend` | 443으로 열고, 80으로 온 접속은 HTTPS로 보낸다 (`nginx/https.conf.template`) |
| `inout-duckdns` | 켜질 때와 5분마다 지금 IP를 도메인에 알린다. 서버를 껐다 켜도 주소가 그대로다 |
| `inout-certbot` | 하루 두 번 인증서(90일)를 확인해, 30일보다 적게 남으면 새로 받는다. nginx는 1분 안에 새 인증서를 읽는다 |

1. **도메인**: [DuckDNS](https://www.duckdns.org)에서 이름을 만들고 `current ip`를 서버의 퍼블릭 IP로 바꾼다. 화면의 `token`은 비밀번호처럼 다룬다.
2. **보안 그룹**: 인바운드 443(HTTPS)을 `0.0.0.0/0`으로 연다. 80도 열어 둔다(인증서 발급·갱신에 쓴다).
3. **새 코드로 빌드**: §3.6처럼 `git pull` 하고 빌드한다. **화면 이미지를 꼭 새로 만들어야 한다** (HTTPS 설정이 쓰는 `app.conf`가 이미지에 들어 있다).
4. **인증서 발급**: 80 포트를 잠시 비우고 받는다. **인증서가 없으면 nginx가 켜지지 않으니 5번보다 먼저 한다.**
   ```bash
   docker compose stop frontend
   docker run --rm -p 80:80 -v /etc/letsencrypt:/etc/letsencrypt certbot/certbot:v3.1.0 \
     certonly --standalone -d <이름>.duckdns.org --agree-tos -m <관리자 메일> --no-eff-email
   ```
   실패하면 `docker compose start frontend`로 되돌리고 443·80 포트와 도메인의 IP를 확인한다. 여러 번 실패하면 한동안 발급이 막히니 원인을 먼저 찾는다.
5. **`.env` 고치기**: 주소 세 줄(`APP_SERVER_URL`, `APP_FRONTEND_URL`, `CORS_ALLOWED_ORIGINS`)을 `https://<이름>.duckdns.org`로 바꾸고 아래를 더한다.
   ```bash
   COMPOSE_FILE=docker-compose.yml:docker-compose.https.yml
   DOMAIN=<이름>.duckdns.org
   DUCKDNS_TOKEN=<DuckDNS 화면의 token>
   ```
6. **켜고 확인하기**
   ```bash
   docker compose up -d
   docker compose ps                                                 # 6개, 앞의 4개는 healthy
   docker compose logs duckdns | tail -3                             # IP 알리기: OK  (KO면 token이나 이름이 틀림)
   curl -s -o /dev/null -w "HTTPS: %{http_code}\n" https://<이름>.duckdns.org/   # 200
   ```
7. **OAuth2 콜백 주소**를 각 개발자 콘솔에서 `https://<이름>.duckdns.org/login/oauth2/code/{google|kakao|naver}`로 바꾼다.

**HTTP로 되돌리기**: `.env`의 `COMPOSE_FILE` 줄을 지우고 주소 세 줄을 `http://<퍼블릭 IP>`로 바꾼 뒤 `docker compose up -d --remove-orphans`.
한 번 HTTPS로 들어온 브라우저는 하루 동안 그 도메인을 HTTPS로만 연다(`Strict-Transport-Security`). 그동안은 IP 주소로 확인한다.

확인: 휴대폰 크롬으로 `https://<이름>.duckdns.org`에 접속하면 "INOUT을 앱처럼 설치해 두세요" 안내와 [설치] 버튼이 보인다.
아이폰은 사파리 공유 → "홈 화면에 추가"로 설치한다.

---

## 11. 매장 재고·알림·수정 요청 배포 시 (DB 스키마 추가)

이번 변경으로 테이블과 칼럼이 추가된다. (Flyway를 넣기 전의 기록이다. 지금은 `V1__init.sql`에 모두 들어 있다.)

- 새 테이블: `store_stock`, `store_stock_history`, `stock_count_sheet`, `stock_count_line`, `notification`, `change_request`
- 새 칼럼: `delivery.received_at`, `delivery.received_by`, `order_detail.received_quantity`, `change_request.issue_type` (배송 이상 세부 종류), `item.image_url` (상품 사진), `user.profile_image_url` (직원 사진), `change_request.amount` (예치금 충전 요청 금액), `charge_request.reason` (충전 사유), `charge_request.change_request_id` (직원 요청 연결)
- 본사 구매 발주(협력사·입고 검수) 변경으로 추가: 새 테이블 `vendor` (협력사 이름·연락처·입고까지 걸리는 날), 새 칼럼 `item.vendor_id`, `order_request.vendor_id`, `order_request.order_type` (발주 종류, VARCHAR(20))
- `order_request.order_type`이 비어 있는 예전 발주는 서버가 시작할 때 `OrderTypeColumnRunner`가 채운다 (모든 품목이 AI 제안이면 `HQ_PURCHASE`, 나머지는 `STORE_ORDER`). 협력사는 처음에 비어 있으니 본사 [상품 상세]에서 상품마다 협력사를 골라 준다 (고르지 않으면 기본 협력사·입고 7일)
- `change_request.category`는 VARCHAR(30)이어야 한다. 예전에 ENUM으로 만들어진 DB는 서버가 시작할 때 `ChangeRequestColumnRunner`가 넓힌다 (새 요청 종류가 "Data truncated"로 실패하지 않게)
- `notification.type`도 VARCHAR(40)이어야 한다. 서버가 시작할 때 `NotificationTypeColumnRunner`가 넓힌다 (새 알림 종류 `RECEIPT_SHORTAGE`·`SHORTAGE_RESENT`)
- 부족분 보충 발송 칼럼 (비어 있으면 보충 없음): `order_detail.resend_pending_quantity`, `order_detail.resent_quantity`, `delivery.resend_shipped_at`
- 수량 부족·파손 신고 처리: 새 테이블 `change_request_item`(신고한 품목·수량과 본사 확인), `change_request_log`(처리 기록), 새 칼럼 `order_detail.refunded_quantity`, `order_detail.damaged_quantity`, `order_detail.returned_quantity` (INT, 비어 있으면 0)
- 오배송 처리: 새 테이블 `change_request_wrong_item`(잘못 온 상품과 돌려받은 수량), 새 칼럼 `change_request.return_sent_at`, `change_request.return_note` (VARCHAR(100))
- 연차 보류 사유: `annual_leave.hold_reason` VARCHAR(500)
- 연차를 쓴 매장: `annual_leave.store_id` (예전 신청은 서버 시작 때 `LeaveStoreBackfillRunner`가 직원의 지금 매장으로 채운다)
- 충전 조건부 승인: `charge_request.approved_amount`, `charge_request.adjust_reason` VARCHAR(500) (예전 승인은 비어 있으면 신청 금액 그대로 지급된 것)
- 가입 승인: `user.status`에 `PENDING`(가입 승인 대기)이 새로 생긴다. 칼럼은 이미 VARCHAR(20)(`UserStatusLeaveRenameRunner`)라 바꿀 것 없음. 이메일 가입은 본사 [인사 → 가입 승인]에서 승인해야 로그인된다
- 본사 관리자 소속: 칼럼 추가 없음. 소속이 빈 관리자는 서버가 시작할 때 `AdminStoreBackfillRunner`가 이름이 "본사"로 끝나는 매장 행(인아웃 본사)으로 채운다. 그 행이 없으면 건너뛴다
- 가입 신청 내용: `user.requested_store_id` BIGINT (store 참조), `user.requested_role` VARCHAR(20) (`EMPLOYEE`·`OWNER`), `user.privacy_agreed_at` DATETIME(6) (모두 비어 있어도 됨). 새 테이블 `email_verification` (가입 이메일 인증번호, 하루 지나면 자동 삭제). 인증번호를 메일로 보내므로 **메일 설정이 안 되면 이메일 가입을 할 수 없다**
- 실사 영수증 첨부: `stock_count_sheet.receipt_source` VARCHAR(20) (`AI_SCAN` 영수증 인식 / `ATTACHED` 제출 후 첨부, 사진 없으면 비어 있음)
- 점주 영수증 정정: `stock_count_line.corrected_from_qty` (정정 전 직원 제출값), `stock_count_line.corrected_by`, `stock_count_line.corrected_at` (정정하지 않은 줄은 비어 있음)
- 대체 협력사: 새 테이블 `item_backup_vendor` (item_id, vendor_id) — 주 협력사(`item.vendor_id`) 말고도 그 상품을 파는 협력사. 비어 있으면 주 협력사에서만 산다
- 본사 입고 나눠 받기: 칼럼 추가 없음 (`order_detail.received_quantity`에 받은 수량을 누적한다)
- 입고 요청 작성 페이지: `order_request.inbound_purpose` VARCHAR(20) (`REGULAR`·`NEW_ITEM`·`PROMOTION`·`URGENT`), `order_request.desired_inbound_date` DATE, `order_request.allow_partial_inbound` BIT(1), `order_detail.line_note` VARCHAR(100). 모두 비어 있어도 됨 (예전 요청·AI 초안·매장 발주는 비어 있고, 나눠 받기는 비어 있으면 허용)
- 자체 공장 생산 요청: `vendor.vendor_type` VARCHAR(20) (`SUPPLIER` 협력사 / `FACTORY` 자체 공장, 비어 있으면 협력사), `item.factory_id` BIGINT (생산 공장, vendor_id 참조, 비어 있어도 됨), `stock_receiving_history.lot_no` VARCHAR(40), `stock_receiving_history.expiry_date` DATE (공장 생산 입고에서만 채움). 공장은 본사 [재고 관리 › 상품 상세 › 생산 공장 › + 공장 등록]에서 등록한다
- 생산 단계: `order_request.production_stage` VARCHAR(20) (`WAITING`·`IN_PROGRESS`·`SHIPPED`, 비어 있는 생산 요청은 출고한 것으로 봄), `order_request.production_started_at` DATETIME(6), `order_request.production_shipped_at` DATETIME(6), `order_detail.lot_no` VARCHAR(40), `order_detail.expiry_date` DATE (모두 비어 있어도 됨)
- 공장 생산 중단: `vendor.paused_at` DATETIME(6), `vendor.pause_reason` VARCHAR(200), `vendor.resume_date` DATE (비어 있으면 정상 가동). 공장에 연결된 상품은 입고 요청과 AI 입고 제안의 기본 공급처가 공장으로 바뀐다
- 수정 요청 취소: `change_request.status`에 `CANCELLED`가 새로 생긴다. 예전에 ENUM으로 만들어진 DB는 서버가 시작할 때 `ChangeRequestColumnRunner`가 VARCHAR(20)으로 넓힌다
- 연차 취소: `annual_leave.status`에 `CANCELLED`가 새로 생긴다. 예전에 ENUM으로 만들어진 DB는 서버가 시작할 때 `LeaveStatusColumnRunner`가 VARCHAR(20)으로 넓힌다. 권한이 없어 실패하면 직접 실행한다: ``ALTER TABLE `annual_leave` MODIFY COLUMN `status` VARCHAR(20) NOT NULL;``
- 새 알림 종류 `DEPOSIT_CHARGE_REQUESTED`(점주 충전 신청 → 본사): `notification.type`이 이미 VARCHAR(40)이라 바꿀 것 없음
- 협력사 수락: `order_request.supplier_reply` VARCHAR(20) (`WAITING`·`ACCEPTED`), `order_request.supplier_replied_at` DATETIME(6) (모두 비어 있어도 됨. 비어 있는 예전 협력사 요청은 수락한 것으로 봄)
- 발주 품목 반려·대기 사유: `order_detail.process_reason` VARCHAR(200) (비어 있어도 됨. 예전에 반려한 품목은 사유가 없음)
- 배송 요청 기한: `order_request.delivery_due_date` DATE (비어 있어도 됨. 비어 있으면 기한 없음)
- 근로계약서: 새 테이블 `work_contract`, `work_contract_shift` (요일별 근로시간), `work_contract_log` (서명·수정 기록). 서명 그림 칼럼(`worker_signature`, `owner_signature`)은 MEDIUMTEXT. 임금 계좌 칼럼은 `bank_name` VARCHAR(30), `account_holder` VARCHAR(50), `account_number` VARCHAR(255, 암호문). 생년월일·주소·임금이 들어 있으니 DB 백업도 개인정보로 다룬다
- 전체 실사: `stock_count_sheet.full_count` BIT(1) NOT NULL (예전 실사표는 0 = 필요한 상품만). `stock_count_line.reason`에 `FULL_COUNT`가 새로 생긴다. 예전에 ENUM으로 만들어진 DB는 서버가 시작할 때 `StockCountColumnRunner`가 VARCHAR(20)으로 넓힌다. `stock_count_sheet.status`도 같은 방식으로 넓힌다(새 상태 `SUPERSEDED`)
- 실사 중복 반영 방지: `stock_count_line.last_count_history_id` BIGINT (비어 있어도 됨. 비어 있는 예전 실사표는 만든 시각으로 비교한다). 운영은 `ddl-auto=validate`라 칼럼이 없으면 서버가 뜨지 않으니 배포 전에 실행한다: `ALTER TABLE stock_count_line ADD COLUMN last_count_history_id BIGINT NULL;`
- 예치금 거래의 요청자: `deposit_history.requested_by` BIGINT (비어 있어도 됨. 본사가 한 환불·지급은 비어 있는 것이 맞다). 배포 전에 실행한다: `ALTER TABLE deposit_history ADD COLUMN requested_by BIGINT NULL;` 예전 거래는 서버가 시작할 때 `DepositRequesterBackfillRunner`가 채운다
- 문의 답변 표시: `inquiry_comments.is_answer` BIT(1) (비어 있어도 됨). 배포 전에 실행한다: `ALTER TABLE inquiry_comments ADD COLUMN is_answer BIT(1) NULL;` 예전 댓글은 서버가 시작할 때 `InquiryAnswerBackfillRunner`가 채운다
- 입사일: `user.hire_date` DATE (비어 있어도 됨). 배포 전에 실행한다: ``ALTER TABLE `user` ADD COLUMN hire_date DATE NULL;`` 예전 직원은 비어 있으니 점주나 본사가 직원 상세에서 적는다
- 연차 신청서 임시저장: 새 테이블 `leave_draft`. 배포 전에 실행한다:
  ```sql
  CREATE TABLE leave_draft (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    type VARCHAR(20) NOT NULL,
    reason VARCHAR(500) NULL,
    created_at DATETIME(6) NULL,
    updated_at DATETIME(6) NULL,
    CONSTRAINT fk_leave_draft_user FOREIGN KEY (user_id) REFERENCES `user` (user_id)
  );
  ```
- 점주 예치금 카드 충전(토스페이먼츠): 새 테이블 `card_charge`. 배포 전에 실행한다:
  ```sql
  CREATE TABLE card_charge (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    order_id VARCHAR(64) NOT NULL,
    store_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    amount BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL,
    change_request_id BIGINT NULL,
    payment_key VARCHAR(200) NULL,
    method VARCHAR(30) NULL,
    card_number VARCHAR(30) NULL,
    approved_at DATETIME(6) NULL,
    receipt_url VARCHAR(500) NULL,
    fail_code VARCHAR(60) NULL,
    fail_message VARCHAR(255) NULL,
    cancelled_amount BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NULL,
    updated_at DATETIME(6) NULL,
    CONSTRAINT uk_card_charge_order_id UNIQUE (order_id),
    CONSTRAINT fk_card_charge_store FOREIGN KEY (store_id) REFERENCES store (store_id),
    CONSTRAINT fk_card_charge_user FOREIGN KEY (user_id) REFERENCES `user` (user_id)
  );
  ```
  키는 환경 변수 `TOSS_CLIENT_KEY`·`TOSS_SECRET_KEY`(결제위젯 연동 키)로 넣는다. 비어 있으면 운영에서는 카드 충전만 막히고 계좌 입금 충전 신청은 그대로다. 토스 개발자센터에 결제 성공·실패 주소(`https://도메인/owner/deposit/card-pay/success`, `/fail`)를 따로 등록할 필요는 없다(결제 요청 때 보낸다)
- 카드 충전 취소(원래 카드로 부분 취소): 위 `card_charge`에 `cancelled_amount`가 있고(이미 만들었으면 `ALTER TABLE card_charge ADD COLUMN cancelled_amount BIGINT NOT NULL DEFAULT 0;`), 새 테이블 `card_charge_cancel`이 생긴다. 배포 전에 실행한다:
  ```sql
  CREATE TABLE card_charge_cancel (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    card_charge_id BIGINT NOT NULL,
    store_id BIGINT NOT NULL,
    requester_id BIGINT NOT NULL,
    amount BIGINT NOT NULL,
    reason VARCHAR(300) NOT NULL,
    status VARCHAR(20) NOT NULL,
    processor_id BIGINT NULL,
    reject_reason VARCHAR(300) NULL,
    fail_code VARCHAR(60) NULL,
    fail_message VARCHAR(255) NULL,
    processed_at DATETIME(6) NULL,
    approved_at DATETIME(6) NULL,
    deduct_history_id BIGINT NULL,
    revert_history_id BIGINT NULL,
    gateway_attempts INT NOT NULL DEFAULT 0,
    last_attempt_at DATETIME(6) NULL,
    last_attempt_error VARCHAR(255) NULL,
    canceled_at DATETIME(6) NULL,
    transaction_key VARCHAR(64) NULL,
    created_at DATETIME(6) NULL,
    updated_at DATETIME(6) NULL,
    KEY idx_card_charge_cancel_charge (card_charge_id),
    KEY idx_card_charge_cancel_status (status),
    CONSTRAINT fk_card_cancel_charge FOREIGN KEY (card_charge_id) REFERENCES card_charge (id),
    CONSTRAINT fk_card_cancel_store FOREIGN KEY (store_id) REFERENCES store (store_id),
    CONSTRAINT fk_card_cancel_requester FOREIGN KEY (requester_id) REFERENCES `user` (user_id),
    CONSTRAINT fk_card_cancel_processor FOREIGN KEY (processor_id) REFERENCES `user` (user_id)
  );
  ```
  `deposit_history.type`에 새 종류 `CARD_CANCEL`이 생긴다. 예전에 ENUM으로 만들어진 DB는 서버가 시작할 때 `DepositHistoryTypeColumnRunner`가 VARCHAR(20)으로 넓힌다. 운영은 `ddl-auto=validate`라 서버가 뜨기 전에 칼럼 모양을 검사하므로 배포 전에 직접 실행해 두는 편이 안전하다: ``ALTER TABLE `deposit_history` MODIFY COLUMN `type` VARCHAR(20) NOT NULL;``
- 예치금 정리(CHANGE_NOTES 131):
  - 새 거래 종류 `CARD_CANCEL_REVERT`(카드 취소 실패로 되돌림, 18자). 예전에 `CHARGE`로 남은 되돌림 내역은 서버가 시작할 때 `DepositHistoryTypeColumnRunner`가 바꾼다. 직접 하려면: ``UPDATE `deposit_history` SET `type`='CARD_CANCEL_REVERT' WHERE `type`='CHARGE' AND `description` LIKE '카드 충전 취소 실패로 되돌림%';``
  - 새 칼럼 `charge_request.store_id` BIGINT NULL (신청한 때의 매장, `store(store_id)` 참조). 예전 신청은 비어 있고, 승인하면 신청한 점주의 지금 매장에 넣는다: ``ALTER TABLE `charge_request` ADD COLUMN `store_id` BIGINT NULL, ADD CONSTRAINT fk_charge_request_store FOREIGN KEY (store_id) REFERENCES store (store_id);``
  - 옛 API `POST /api/deposit/charge`(관리자 본인 충전, 늘 실패)를 지웠다.
- 원가·이익(CHANGE_NOTES 143). 운영은 `ddl-auto=validate`라 배포 전에 실행한다. 새 칼럼은 모두 비어 있어도 되고, 비어 있으면 화면에 "원가 없음"으로 나온다:
  ```sql
  CREATE TABLE item_supply_cost (
    item_supply_cost_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    item_id BIGINT NOT NULL,
    vendor_id BIGINT NOT NULL,
    unit_cost BIGINT NOT NULL,
    created_at DATETIME(6) NULL,
    updated_at DATETIME(6) NULL,
    UNIQUE KEY uk_item_supply_cost (item_id, vendor_id),
    CONSTRAINT fk_item_supply_cost_item FOREIGN KEY (item_id) REFERENCES item (item_id),
    CONSTRAINT fk_item_supply_cost_vendor FOREIGN KEY (vendor_id) REFERENCES vendor (vendor_id)
  );
  ALTER TABLE item ADD COLUMN average_cost DECIMAL(19,4) NULL;
  ALTER TABLE order_detail ADD COLUMN unit_cost BIGINT NULL, ADD COLUMN shipped_at DATETIME(6) NULL;
  ALTER TABLE stock_receiving_history ADD COLUMN unit_cost BIGINT NULL;
  ```
  배포한 뒤 본사 [매출 › 원가 관리]에서 상품마다 매입가와 생산 원가를 적는다. 적기 전에 내보낸 상품은 이익이 나오지 않는다.
- 최저임금은 해마다 바뀐다: `contract/service/ContractRules`의 `MINIMUM_WAGE`에 새 고시액을 한 줄 더해 배포한다 (지금 2027년까지)

새 환경 변수(선택):

| 변수 | 기본값 | 설명 |
|---|---|---|
| `STOCK_COUNT_SCHEDULER_ENABLED` | `true` | 매일 9시(서울) 매장별 재고 실사표 자동 생성 |

처음 배포하면 모든 매장의 매장 재고가 비어 있다. 점주가 [매장 재고 관리 → 새 상품 등록]으로 처음 수량을 넣거나,
이후 배송을 [수령 확인]하면 매장 재고가 생긴다. 수령 확인은 배송 중이거나 완료 후 14일 이내인 배송만 받는다.

---

## 12. 자동 배포 (GitHub Actions 버튼)

GitHub 저장소의 [Actions → 배포 → Run workflow]를 누르면 main의 최신 버전이 서버에 올라간다. 합칠 때마다 저절로 올라가지는 않는다(서버를 평소에 꺼 두기 때문).

| 순서 | 어디서 | 하는 일 |
|---|---|---|
| 1 | GitHub | 자동 검사(서버·화면)를 통과한 커밋인지 확인 |
| 2 | GitHub | 이미지를 만들어 GHCR에 올림. 작은 서버에서 빌드하지 않는다 |
| 3 | AWS | 저장된 키 없이, main에서 실행됐다는 증명(OIDC)으로 잠깐 쓸 권한을 받음 |
| 4 | 서버 | `scripts/deploy.sh` 실행: 이미지 받기 → DB 백업 → 새 버전 켜기 → 접속 확인 |
| 5 | 서버 | 열리지 않으면 이전 이미지와 코드로 되돌리고 실패로 표시 |

- 명령은 SSH가 아니라 AWS SSM으로 보낸다. 22번 포트를 GitHub에 열지 않아도 된다.
- DB 백업과 배포 기록은 서버의 `~/backups/deploy-db-*.sql`, `deploy-log-*.txt`에 최근 5개씩 남는다.
- **되돌릴 때 DB는 되돌리지 않는다.** 칸을 더한 것은 이전 앱도 그대로 돌지만, 지우거나 이름을 바꾼 것은 아니다. 그래서 두 번에 나눠 배포한다(§3.7).
- 배포하는 1~2분 동안은 사이트가 열리지 않는다. 앱을 한 개만 띄우기 때문이다.

### 12.1 처음 한 번 준비하기

`<리전>`, `<계정 번호>`, `<인스턴스 ID>`는 AWS 콘솔에서 확인한 값으로 바꾼다. 이 값들을 저장소에 적지 않는다.

**1) 서버가 SSM 명령을 받게 하기**

1. IAM → 역할 → 역할 생성 → AWS 서비스 → **EC2** → 정책 `AmazonSSMManagedInstanceCore` → 이름 `inout-ec2-ssm`
2. EC2 → 인스턴스 선택 → 작업 → 보안 → **IAM 역할 수정** → `inout-ec2-ssm`
3. 서버에서 `sudo systemctl restart amazon-ssm-agent` (Amazon Linux 2023에는 이미 설치돼 있다)

**2) GitHub를 믿을 수 있는 곳으로 등록하기**

IAM → 자격 증명 공급자 → 공급자 추가 → OpenID Connect
- 공급자 URL: `https://token.actions.githubusercontent.com`
- 대상: `sts.amazonaws.com`

**3) 배포 버튼이 쓸 역할 만들기**

IAM → 역할 → 역할 생성 → **웹 자격 증명** → 위 공급자, 대상 `sts.amazonaws.com`, 조직 `jieunstudy0`, 리포지토리 `INOUT`, 브랜치 `main` → 정책은 고르지 않고 이름 `inout-github-deploy`

만든 뒤 [신뢰 관계]의 조건이 아래와 같은지 확인한다. 브랜치 자리가 `*`이면 다른 브랜치에서도 배포할 수 있으니 고친다.

```json
"token.actions.githubusercontent.com:sub": "repo:jieunstudy0/INOUT:ref:refs/heads/main"
```

역할의 [권한 추가 → 인라인 정책 생성 → JSON]에 아래를 넣는다. 이 서버 한 대에 명령을 보내는 것만 허용한다.

```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Effect": "Allow",
      "Action": "ssm:SendCommand",
      "Resource": [
        "arn:aws:ec2:<리전>:<계정 번호>:instance/<인스턴스 ID>",
        "arn:aws:ssm:<리전>::document/AWS-RunShellScript"
      ]
    },
    { "Effect": "Allow", "Action": "ssm:GetCommandInvocation", "Resource": "*" }
  ]
}
```

**4) GitHub에 값 넣기** — 저장소 Settings → Secrets and variables → Actions

| 종류 | 이름 | 값 |
|---|---|---|
| Secret | `AWS_DEPLOY_ROLE_ARN` | `inout-github-deploy` 역할의 ARN |
| Secret | `EC2_INSTANCE_ID` | `i-`로 시작하는 인스턴스 ID |
| Variable | `AWS_REGION` | 서버가 있는 리전 (예: `ap-northeast-2`) |

**5) 이미지가 공개인지 확인하기**

2026-12-30 첫 배포에서는 이미지가 처음부터 공개여서 할 일이 없었다. "이미지를 받지 못했습니다"로 멈추면(서버는 그대로다) GitHub 프로필 → Packages → `inout-backend`, `inout-frontend` → Package settings → Change visibility → **Public**으로 바꾸고 다시 누른다. 이미지에는 공개된 코드만 들어 있고 `.env` 값은 없다.

### 12.2 배포가 실패했을 때

| Actions 화면의 글 | 할 일 |
|---|---|
| 서버에 연결할 수 없습니다 | 인스턴스를 켜고 몇 분 뒤 다시 누른다 |
| 이미지를 받지 못했습니다 | 이미지가 Public인지, `df -h`로 디스크가 남았는지 본다 |
| 직접 고친 파일이 있습니다 | 서버에서 `git status`로 보고, 필요 없으면 `git checkout -- <파일>` |
| 이전 버전으로 되돌렸고 사이트가 열립니다 | 서버의 `~/backups/deploy-log-*.txt`에서 이유를 찾아 고친 뒤 다시 배포한다 |

---

## 13. 서버 오류를 슬랙으로 받기

ERROR 기록이 생기면 슬랙으로 알린다(`SlackErrorAlert`). 잔액 부족, 비밀번호 틀림 같은 정상 거절은 WARN·INFO라 보내지 않는다.

**준비하기**

1. [api.slack.com/apps](https://api.slack.com/apps) → Create New App → From scratch → 이름과 워크스페이스 선택
2. Incoming Webhooks → On → Add New Webhook → 알림을 받을 채널 선택 → 주소 복사
3. 서버의 `.env`에 `SLACK_WEBHOOK_URL=<복사한 주소>`를 넣고 `docker compose up -d backend`
4. 슬랙에 "✅ INOUT 서버가 켜졌습니다"가 오면 끝난 것이다. 오지 않으면 `docker compose logs backend | grep "슬랙 알림"`

**알림을 받으면**

알림에 있는 요청 번호로 서버 기록을 찾는다. 예외 내용과 입력한 값은 개인정보가 섞일 수 있어 슬랙에 보내지 않는다.

```bash
docker compose logs backend 2>&1 | grep -A 30 "<요청 번호>"
```

- 같은 오류는 처음 한 번만 바로 오고, 10분 동안 더 난 횟수는 "🔁 N번 더"로 한 번에 온다.
- **서버가 꺼지거나 켜지다 실패하면 알림이 오지 않는다.** 보내는 것이 서버 자신이기 때문이다. 배포하다 실패한 것은 GitHub Actions에서 확인한다.
- 주소가 알려졌다면 슬랙 앱 화면에서 그 웹훅을 지우고 새로 만든다.
