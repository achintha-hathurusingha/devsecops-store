# DevSecOps Store

A full-stack e-commerce platform built for hands-on DevSecOps engineering (CI/CD, SAST, secret detection, and dependency and container scanning). Evolved from the original Java Login App on the `feature/modern-store` branch while preserving `main` and its existing GitLab CI pipeline intact.

## Technology Stack

- **Frontend**: React 19, TypeScript, Vite 6, Tailwind CSS 4, React Router 7
- **Backend**: Java 21, Spring Boot 4.2, Maven, Spring Security (Stateless JWT + BCrypt), Spring Data JPA, Spring Boot Actuator, Springdoc OpenAPI
- **Data & Caching**: MySQL 8.4 (Flyway migrations + seed data), Redis 7.4 (product & category caching)
- **Testing**: JUnit 5, Mockito, JaCoCo, Testcontainers (MySQL), Vitest, React Testing Library, Playwright

## CI/CD pipeline (GitLab, 8 stages)

| Stage | What it does |
|---|---|
| build | Compiles the backend and frontend |
| integration | Runs the backend integration tests |
| analyze | SonarQube analysis, waits for the quality gate |
| security | Dependency scans and secret detection |
| package | Builds OCI images with rootless BuildKit |
| image-security | Scans images and creates CycloneDX SBOMs |
| runtime-test | Starts the stack and checks that the services connect |
| release | Checks image digests, SBOMs and scan reports; does not rebuild or publish |

High or critical findings in the application code or its images stop the pipeline.

> **Next:** deployment to AWS with Terraform is in progress. There is no deployment stage yet.

## Documentation

- [Architecture Guide](docs/ARCHITECTURE.md)
- [REST API Reference](docs/API.md)

## Quick Start (Docker Compose)

1. Copy the sample environment file and fill in local values (never commit `.env`):

```bash
cp .env.example .env
```

2. Build and start the full stack (MySQL, Redis, Spring Boot API, Nginx + React SPA):

```bash
docker compose up --build -d
```

3. Open the application:
   - **Storefront**: `http://localhost:3000`
   - **Swagger UI**: `http://localhost:8080/swagger-ui.html`
   - **Health Check**: `http://localhost:8080/actuator/health`

4. Demo accounts (seeded automatically when `APP_SEED_ADMIN_PASSWORD` and `APP_SEED_CUSTOMER_PASSWORD` are set in `.env`):
   - Admin: `admin@devopsstore.local`
   - Customer: `customer@devopsstore.local`

5. Tear down when finished:

```bash
docker compose down -v
```

## Testing Commands (Separated by Category)

### 1. Backend Unit Tests + JaCoCo Coverage (`*Test.java`)

```bash
cd backend
mvn -B test
# Coverage report: backend/target/site/jacoco/index.html
```

*(Without local Java/Maven, run inside Docker:)*
```bash
docker run --rm -v "$PWD/backend:/workspace" -w /workspace maven:3.9.9-eclipse-temurin-21-alpine mvn -B test
```

### 2. Backend MySQL Integration Tests (`*IT.java` via Testcontainers)

Requires Docker running locally:

```bash
cd backend
mvn -B failsafe:integration-test failsafe:verify
# Or full unit + integration + merged JaCoCo:
mvn -B verify
```

### 3. Frontend Unit & Component Tests (Vitest)

```bash
cd frontend
npm install
npm run test:unit
```

### 4. End-to-End Tests (Playwright)

With the application running on `http://localhost:3000` (via `docker compose up -d`):

```bash
cd frontend
npx playwright install chromium
npm run test:e2e
```

## Attribution & Licensing

- Inspired by the DevOps learning structure of [DevCloudNinjas/DevOps-Projects](https://github.com/DevCloudNinjas/DevOps-Projects) (`project-01-java-aws-3tier`), rebuilt from scratch with modern open-source tooling.
- All third-party libraries (Spring Boot, React, Tailwind CSS, Testcontainers, Playwright, Lucide Icons, etc.) retain their respective upstream open-source licenses.
