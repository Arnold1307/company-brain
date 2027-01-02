FROM node:26-alpine AS frontend
WORKDIR /build
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

FROM maven:3.10.2-eclipse-temurin-27 AS backend
WORKDIR /build
COPY backend/pom.xml ./
COPY backend/libs ./libs
RUN mvn -B -q dependency:go-offline
COPY backend/ ./
COPY --from=frontend /build/dist ./src/main/resources/static
RUN mvn -B -q -DskipTests package

FROM eclipse-temurin:25-jre
# git is needed to read the configured repositories; curl is used by container healthchecks
# pebble (service manager of the Ubuntu base image) is unused here and ships an outdated Go stdlib (HIGH CVEs)
RUN apt-get update \
    && DEBIAN_FRONTEND=noninteractive apt-get upgrade -y --no-install-recommends \
    && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends git curl \
    && rm -rf /var/lib/apt/lists/* /usr/bin/pebble \
    && useradd --system --create-home openbrain \
    && mkdir -p /app/data && chown openbrain /app/data
USER openbrain
WORKDIR /app
COPY --from=backend /build/target/open-brain-*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
