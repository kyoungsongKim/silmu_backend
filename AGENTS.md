# silmu_backend 작업 지침

- Java 21, Spring Boot 3.5, MariaDB, Gradle을 사용한다.
- Controller → Service → Repository 경계를 유지하고 DTO를 명시한다.
- teatime은 구조 참고용이다. 요청받지 않은 업무 도메인·데이터·운영 설정을 가져오지 않는다.
- DB 변경은 `src/main/resources/db/flyway`의 새 마이그레이션으로만 한다. 적용된 파일은 수정하지 않는다.
- Hibernate `ddl-auto: validate`, Flyway `baseline-on-migrate: false`를 유지한다.
- 비밀번호·키·실제 DB 접속 정보를 커밋하지 않는다. 계정 자동 seed를 추가하지 않는다.
- 인증된 사용자 식별은 JWT와 DB의 활성 계정을 기준으로 한다.
- 테스트는 폐기 가능한 별도 MariaDB `silmu_test`에서 실행한다. 공유 DB를 변경하지 않는다.
- 변경 후 `./gradlew test bootJar`를 실행한다. MariaDB 통합 테스트가 생략됐으면 명시한다.
- 최초 버전 이후 커밋에서는 기능 변경과 함께 `build.gradle` patch 버전을 올린다.
