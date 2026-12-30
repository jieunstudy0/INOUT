# 내 컴퓨터에서 실행하기

**필요한 것**: JDK 17, Node.js 20.19 이상(22 버전은 22.12 이상), MySQL 8 (Redis는 개발 모드에서 함께 켜집니다)

**1. DB 만들기**

```sql
CREATE DATABASE inout CHARACTER SET utf8mb4;
```

**2. 비밀 설정 파일 만들기** — `inout/src/main/resources/application-secret.properties` (git에는 올라가지 않습니다)

```properties
# 세 줄은 꼭 있어야 서버가 켜집니다
spring.datasource.password=MySQL_root_비밀번호
jwt.secret=아래_명령으로_만든_값
app.personal-data-key=아래_명령으로_만든_다른_값

# 없어도 됩니다: 비워 두면 AI 기능은 쓸 수 없고, 카드 결제는 가짜 결제로 동작합니다
gemini.api-key=
toss.payments.client-key=
toss.payments.secret-key=
```

```bash
openssl rand -base64 32      # 두 번 실행해 서로 다른 값을 넣습니다
```

**3. 서버와 화면 켜기**

```bash
# 서버 (http://localhost:8080)
cd inout
./gradlew bootRun

# 화면 (http://localhost:5173) — 다른 터미널에서
cd inout/frontend
npm install
npm run dev
```

DB가 비어 있으면 매장 5곳, 상품 64종과 최근 3주 동안의 발주·배송·실사 데이터가 자동으로 만들어집니다.

| 역할 | 계정 | 비밀번호 |
|------|------|----------|
| 본사 | `admin1@test.com` | `inout1234!` |
| 점주 | `owner1@test.com` | `inout1234!` |
| 직원 | `emp1@test.com` | `inout1234!` |

위 비밀번호는 로컬용입니다. 공개 저장소에 적혀 있으므로, 인터넷에 여는 서버에서는 `.env`의 `DEMO_PASSWORD`로 다른 값을 정해야 하고 정하지 않으면 앱이 켜지지 않습니다.

**Docker로 배포하기**: 환경 변수가 필요합니다. 테이블은 앱이 켜질 때 Flyway가 만듭니다. [`DEPLOY.md`](../DEPLOY.md)의 순서를 따라 주세요. 운영 설정에서는 데모 데이터가 만들어지지 않습니다. 시연용으로 넣으려면 `DEPLOY.md` 3.8을 봅니다.
