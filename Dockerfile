# syntax=docker/dockerfile:1

FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml ./
COPY src ./src
COPY sql/bestsellers_with_categories.csv ./sql/
# Limen SDK is a pinned submodule; install it before resolving the app dependency.
COPY libs/limen/sdks/java ./libs/limen/sdks/java
RUN mvn -B -ntp -f libs/limen/sdks/java/pom.xml -DskipTests install
RUN mvn -B -ntp -DskipTests package

FROM eclipse-temurin:21-jre-jammy
RUN groupadd --system --gid 10001 app \
    && useradd --system --uid 10001 --gid app --home-dir /app --no-create-home app
WORKDIR /app
RUN install -d -o app -g app /app/data/shares
COPY --from=build /build/target/agent-hub-1.0.0.jar /app/app.jar
USER 10001:10001
EXPOSE 8080
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70.0 -XX:+ExitOnOutOfMemoryError -Duser.home=/tmp -Djava.security.egd=file:/dev/./urandom"
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
