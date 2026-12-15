FROM gradle:8.13-jdk21 AS build

WORKDIR /src
COPY gradle ./gradle
COPY gradlew settings.gradle.kts build.gradle.kts gradle.properties ./
COPY backend ./backend

RUN chmod +x ./gradlew \
    && ./gradlew -p backend clean installDist --no-daemon

FROM eclipse-temurin:21-jre

WORKDIR /app
COPY --from=build /src/backend/build/install/telefam-backend/ ./

ENV PORT=8080
EXPOSE 8080

ENTRYPOINT ["./bin/telefam-backend"]
