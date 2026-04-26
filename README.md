# SecurePay Core

SecurePay Core is a distributed digital payments platform built with Spring Boot microservices. It demonstrates a UPI-like payment flow with saga-based transaction orchestration, compensating reversals, idempotent retries, and Docker-based internal service isolation.

## Services

- `user-service`: Public-facing user and payment initiation gateway.
- `payment-service`: Internal transaction orchestrator and saga engine.
- `ledger-service`: Internal ledger and balance management service.
- `notification-service`: Internal notification event handler.
- `mysql`: Shared MySQL database backend.

## Architecture

- Spring Boot MVC, Spring Data JPA, Spring Security
- REST APIs with JSON
- Microservices with internal/external Docker networks
- Saga-based transaction orchestration with idempotent state transitions
- Compensating reversal support for partial failures

## Run locally

1. Build each service:
   ```bash
   cd SecurePayCore/user-service && mvn clean package -DskipTests
   cd ../payment-service && mvn clean package -DskipTests
   cd ../ledger-service && mvn clean package -DskipTests
   cd ../notification-service && mvn clean package -DskipTests
   ```

2. Start Docker Compose:
   ```bash
   cd /c/Users/Dell/SecurePayCore
   docker compose up --build
   ```

3. User service will be available at `http://localhost:8080`.

## Notes

- Only `user-service` is exposed to the external `public` network.
- `payment-service`, `ledger-service`, and `notification-service` are attached only to an internal Docker network.
- The system uses a shared secret for internal requests and HTTP Basic auth for the public gateway.
