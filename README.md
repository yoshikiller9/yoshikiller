# yoshikiller

Spring Boot(Java) 백엔드와 React(Vite) 프론트엔드를 하나의 프로젝트로 통합한 예제입니다.

## 구조

```
.
├── pom.xml                          # Maven + Spring Boot
├── src/main/java/                   # Java 백엔드 (REST API)
├── src/main/resources/static/       # React 빌드 결과물 (자동 생성)
├── frontend/                        # React 소스
└── README.md
```

## 아키텍처

- **백엔드**: Spring Boot 3, Java 21, `/api/**` REST 엔드포인트
- **프론트엔드**: React 19, Vite 6
- **개발**: Vite dev server(5173)가 `/api` 요청을 Spring Boot(8080)로 프록시
- **프로덕션**: `mvn package` 시 React 빌드 → `src/main/resources/static` → Spring Boot가 정적 파일 서빙

## 사전 요구사항

- Java 21+
- Maven 3.9+
- Node.js 22+ (개발 시 프론트엔드 단독 실행용)

## 실행 방법

### 프로덕션 통합 빌드 (권장)

```bash
mvn clean package
java -jar target/yoshikiller-0.0.1-SNAPSHOT.jar
```

브라우저에서 http://localhost:8080 접속

### 개발 모드 (핫 리로드)

터미널 1 — 백엔드:

```bash
mvn spring-boot:run
```

터미널 2 — 프론트엔드:

```bash
cd frontend
npm install
npm run dev
```

브라우저에서 http://localhost:5173 접속

## API

| 메서드 | 경로 | 설명 |
|--------|------|------|
| GET | `/api/health` | 서버 상태 확인 |
| GET | `/api/message` | 샘플 메시지 반환 |

## 테스트

```bash
mvn test
```
