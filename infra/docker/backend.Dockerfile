FROM gradle:8.14.3-jdk21 AS build
WORKDIR /workspace
COPY settings.gradle.kts build.gradle.kts ./
COPY libs libs
COPY apps apps
COPY services services
ARG MODULE
ARG GRADLE_JVM_ARGS="-Xmx256m"
RUN --mount=type=cache,id=minibank-gradle-build,target=/home/gradle/.gradle,sharing=locked gradle --no-daemon -Dorg.gradle.jvmargs="${GRADLE_JVM_ARGS}" --build-cache --max-workers=2 :${MODULE}:bootJar && module_path=$(echo "$MODULE" | tr : /) && cp "$module_path"/build/libs/*-SNAPSHOT.jar /workspace/app.jar

FROM eclipse-temurin:21-jre-alpine
RUN apk add --no-cache curl && addgroup -S minibank && adduser -S minibank -G minibank
WORKDIR /app
COPY --from=build --chown=minibank:minibank /workspace/app.jar app.jar
USER minibank
ENV SERVER_PORT=8080
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=5s --start-period=90s --retries=8     CMD curl -fsS http://localhost:8080/actuator/health || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=70", "-jar", "app.jar"]
