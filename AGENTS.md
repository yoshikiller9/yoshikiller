# yoshikiller

Spring Boot(Java 21) 백엔드 + React(Vite) 프론트엔드를 하나의 Maven 프로젝트로 통합한 예제입니다. 표준 빌드/실행/테스트 명령은 `README.md`를 참고하세요.

## Cursor Cloud specific instructions

Pre-installed via the VM snapshot (do not reinstall in the update script): JDK 21, Maven 3.9.x (`/usr/local/bin/mvn`), Node 22 + npm. The update script only refreshes project dependencies (`npm install` in `frontend/`, `mvn dependency:go-offline`).

Services / how to run (standard commands are in `README.md`):

- **Backend** — Spring Boot REST API on port `8080` (`/api/**`). Dev: `mvn spring-boot:run`.
- **Frontend** — React + Vite dev server on port `5173`. Dev: `cd frontend && npm run dev`. Vite proxies `/api` requests to the backend at `:8080`, so the backend must be running for the UI to load data.
- **Tests** — `mvn test` (Spring Boot MockMvc tests for the API).

Non-obvious gotchas:

- **No Java hot reload.** `spring-boot-devtools` is not a dependency, so changes to Java code are NOT picked up while `mvn spring-boot:run` is running — stop and restart it. The frontend, by contrast, has full Vite HMR.
- **`mvn test`/`mvn package` builds the frontend too.** The `frontend-maven-plugin` downloads its *own* Node into `frontend/node/` (independent of the system Node) and runs `npm install` + `npm run build`, emitting the React bundle into `src/main/resources/static/`. The packaged jar (`java -jar target/yoshikiller-*.jar`) then serves the SPA from `:8080` — there is no separate frontend server in production mode.
- The committed `main` branch is currently just a placeholder `README.md`; the integrated application code lives on the `cursor/java-react-integration-*` branch.
