# syntax=docker/dockerfile:1
#
# card-plugin: Maven build -> eclipse-temurin:17-jre, non-root korisnik (uid 10001).
# Sertifikati (/certs) i tajne (env) se daju pri pokretanju, nikad ne ulaze u image.
# Portovi: 8083 HTTP (Core, povratak kupca), 9083 mTLS (callback banke); management port samo na 127.0.0.1 (profil docker).
# Testovi se ne pokreću u build-u (Testcontainers ne radi unutar docker build-a): ./mvnw test lokalno.

FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY pom.xml .
RUN --mount=type=cache,target=/root/.m2 mvn -B -q dependency:go-offline
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -B -q package -DskipTests \
    && cp target/card-plugin-*.jar /app.jar

FROM eclipse-temurin:17-jre
RUN groupadd --system --gid 10001 app \
    && useradd --system --uid 10001 --gid app --home-dir /nonexistent --no-create-home \
       --shell /usr/sbin/nologin app
WORKDIR /app
# jar pripada root-u: aplikacija ne može da ga menja
COPY --from=build /app.jar /app/app.jar
USER 10001:10001
EXPOSE 8083 9083
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
