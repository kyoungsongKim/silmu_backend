# silmu_backend

실무 포털의 Spring Boot 백엔드입니다. 기존 JWT 인증에 사용자·카드 관리, 거래 업로드, 정산, 사용금액 집계, 리스크 평가, 전자계약 기능을 연결했습니다. **관리자 연결·암호화 키·파일 보관·SMTP 설정은 [포털 이식 가이드](docs/portal.md)를 먼저 확인하세요.**

## 가져온 기본틀

- 참고: `teatime_backend` 커밋 `f9546a4be59464387bb965ba260bbb9f03e5b0c2`
- Spring Boot **3.5.16**, Java **21**, Gradle Wrapper **8.7**
- Controller → Service → Repository 구조, JPA, Flyway, Spring Security, BCrypt, JJWT
- teatime의 `/login`, `/api/auth/sign-in`, `/api/auth/me` 경로 및 JWT 인증 흐름을 단순화했습니다.
- HR, 근태, 휴가, 채용, 결재, 메신저, AI, 결제, SSO, 외부 연동, 기존 운영 배포 설정과 데이터는 포함하지 않습니다.

**teatime과 계정을 공유하지 않습니다.** silmu 전용 JWT 서명 키·issuer와 `silmu_users` 테이블을 사용합니다. 공개 회원가입은 없으며 운영자가 명령으로 계정을 생성합니다.

## 실행

필수: Java 21, 로컬 MariaDB를 띄울 경우 Docker Compose.

```bash
cp .env.example .env
```

`.env`의 `DB_PASSWORD`, `MARIADB_ROOT_PASSWORD`, `JWT_SECRET`를 각기 다른 값으로 설정합니다. JWT 키는 `openssl rand -base64 48`로 생성할 수 있습니다. 비밀번호와 키를 Git에 커밋하지 마세요.

```bash
docker compose -f compose.local-dev.yml up -d --wait
set -a
source .env
set +a
./gradlew bootRun
```

- BE: <http://localhost:8091>
- DB: `127.0.0.1:3308`, 데이터베이스 `silmu`, 사용자 `silmu`
- 상태 확인: `curl -fsS http://localhost:8091/actuator/health`
- FE 저장소: <https://github.com/kyoungsongKim/silmu_next-ts>
- FE 기본 주소: <http://localhost:8084>

Spring Boot는 `.env`를 자동으로 읽지 않습니다. 다른 터미널에서도 명령을 실행하기 전에 위의 `source` 단계로 환경변수를 불러오세요. 환경변수가 빠지면 시작에 실패하도록 구성했습니다.

### 기존 MariaDB 서버를 사용할 때

같은 MariaDB 서버에 **빈 silmu 전용 데이터베이스와 전용 DB 사용자**를 준비하고 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`를 지정하면 됩니다. DB 기술은 teatime과 동일한 MariaDB 10.11을 사용합니다. 기존 teatime 데이터베이스나 DB 사용자 권한을 그대로 사용하지 마세요.

전용 스키마를 `utf8mb4_unicode_ci`로 준비합니다. 기존 `Flyway V1`은 `silmu_users`를 만들고 새 V2~V14가 포털 테이블을 추가합니다. Hibernate는 `validate`만 실행합니다. 애플리케이션이 데이터베이스 자체를 생성하지는 않습니다. 기존 teatime DB 마이그레이션은 포함하지 않습니다.

### 첫 계정 생성

BE가 한 번 정상 시작되어 Flyway 마이그레이션을 완료한 후, 환경변수를 불러온 별도 터미널에서 실행합니다.

```bash
export SILMU_USER_ID=admin
export SILMU_USER_NAME='관리자'
export SILMU_USER_ROLE=ADMIN
read -rsp '새 비밀번호 (12자 이상, UTF-8 72바이트 이하): ' SILMU_USER_PASSWORD
echo
export SILMU_USER_PASSWORD
./gradlew createUser --console=plain
unset SILMU_USER_PASSWORD
```

- 아이디는 3~64자의 영문 소문자·숫자·`.`·`_`·`-`이며 영문/숫자로 시작합니다. 로그인 시 대소문자와 앞뒤 공백을 정규화합니다.
- `SILMU_USER_ROLE` 기본값은 `USER`이며 `ADMIN`도 가능합니다. 업무 관리자는 [포털 가이드](docs/portal.md)의 명시적 연결 절차로 페이지 권한을 부여합니다.
- 비밀번호는 BCrypt 해시만 저장합니다. 중복 아이디는 오류로 종료하며 기존 계정을 덮어쓰지 않습니다.
- 기본 계정, 기본 비밀번호, 앱 시작 시 자동 계정 생성은 없습니다.

## API

| 메서드 | 경로                              | 요청 / 응답                                                                                                                                          |
| ------ | --------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------- |
| POST   | `/login` 또는 `/api/auth/sign-in` | `{ "userId": "admin", "password": "..." }` → `{ "accessToken": "...", "tokenType": "Bearer", "expiresIn": 43200, "user": { "id", "name", "role" } }` |
| GET    | `/api/auth/me`                    | `Authorization: Bearer <accessToken>` → `{ "user": { "id", "name", "role" } }`                                                                       |
| GET    | `/actuator/health`                | DB 포함 상태 → `{ "status": "UP" }`                                                                                                                  |

토큰 유효기간은 12시간입니다. `/me`의 계정은 JWT에서만 식별하며 임의의 `userId` 파라미터를 신뢰하지 않습니다. 매 인증 요청에서 활성 계정을 확인하므로 비활성화된 계정은 기존 토큰으로도 접근할 수 없습니다. 인증 응답과 오류는 `Cache-Control: no-store`입니다. 잘못된 아이디와 비밀번호는 동일한 `401 INVALID_CREDENTIALS` 응답입니다.

로그아웃은 FE의 토큰 삭제 방식이며 서버의 개별 토큰 폐기·refresh token은 현재 범위에 없습니다. 운영 환경에서는 HTTPS를 사용하고 `CORS_ALLOWED_ORIGINS`를 실제 FE origin으로 지정하세요.

## 검증

기본정보관리의 개인별 **포인트 적립률**에서 1% 또는 2%를 설정합니다. 최초 설정은 지난달 사용분부터 적용하며, 이후 변경은 이번 달 사용분부터 적용합니다. 승인된 카드별 조정 거래금액(수수료 제외)을 기준으로 소수점을 버려 익월 1일 적립합니다. `POINTS_ACCRUAL_ENABLED`는 기본값 `true`이며 메일·정산서 스케줄러와 독립적입니다. 매분 도래한 미처리분을 확인하므로 설정 직후, 서버 재시작 또는 지연 승인도 중복 없이 처리됩니다. 미등록 잔액은 적립 대기합니다. 재발행은 기존 적립과 소진을 각각 취소·복원합니다.

포인트 이력은 최초 등록액, 현재 잔액, 승인 차감·복원, 월별 적립·취소, 수동 잔액 변경을 기록합니다. 기존 카드에는 최초 등록액의 원본 기록이 없으므로 미기록으로 표시하고 이력 시작 잔액을 별도로 보관합니다. 이전 이력에 빠진 잔액 차이가 있으면 과거 가감분 연결로 구분합니다. 기존 카드 잔액 입력란을 비우면 현재 잔액을 유지합니다.

기본정보관리 수정 권한이 있는 관리자는 카드별 포인트 이력에서 **포인트 직접 적립**을 사용할 수 있습니다. 직접 적립은 현재 카드 버전을 확인해 중복 요청을 막습니다. 직접 적립 건은 상세 이력에서, 자동 적립 건은 월별 적립 내역에서 취소합니다. 취소는 원본을 삭제하지 않고 처리자·사유·전후 잔액과 함께 반대 가감 내역을 기록합니다. 이미 사용한 적립분의 취소로 잔액이 음수가 될 수 있습니다. 취소된 자동 적립은 스케줄러 재시도나 정산서 재발행·재승인 후에도 다시 적립하지 않습니다.

```bash
./gradlew test bootJar
```

JWT 단위 테스트는 항상 실행됩니다. MariaDB 통합 테스트는 **별도의 폐기 가능한 로컬 `silmu_test` DB**가 있어야 실행됩니다.

```bash
export TEST_DB_URL=jdbc:mariadb://127.0.0.1:3308/silmu_test
export TEST_DB_USERNAME='<테스트 DB 사용자>'
export TEST_DB_PASSWORD='<테스트 DB 비밀번호>'
./gradlew clean test bootJar
```

테스트 DB와 권한은 사전에 별도로 준비해야 합니다. 통합 테스트는 로컬 호스트와 `/silmu_test` URL만 허용하고 테스트 데이터는 트랜잭션으로 되돌립니다. 운영 또는 공유 DB를 지정하지 마세요. GitHub Actions는 전용 MariaDB 10.11 서비스에서 Flyway·Hibernate 검증과 모든 테스트를 실행합니다. red/blue 자동 배포는 `DEPLOY_ENABLED=true` 설정 이후에 활성화됩니다. [배포 가이드](docs/deployment.md)를 참고하세요.
