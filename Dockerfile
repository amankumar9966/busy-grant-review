FROM node:24-bookworm-slim AS frontend-build
WORKDIR /frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

FROM maven:3.10.2-eclipse-temurin-21-noble AS backend-build
WORKDIR /backend
COPY backend/pom.xml ./
COPY backend/src/ ./src/
COPY --from=frontend-build /frontend/dist/ ./src/main/resources/static/
RUN mvn -B -DskipTests package

FROM eclipse-temurin:21-jre-noble
WORKDIR /app
COPY --from=backend-build --chown=10001:10001 /backend/target/grant-review-0.0.1-SNAPSHOT.jar /app/grant-review.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=50.0", "-jar", "/app/grant-review.jar"]
