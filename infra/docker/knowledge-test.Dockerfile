FROM gradle:8.14.3-jdk21
WORKDIR /workspace
COPY settings.gradle.kts build.gradle.kts ./
COPY libs libs
COPY apps apps
COPY services services
RUN --mount=type=cache,id=minibank-gradle-build,target=/home/gradle/.gradle,sharing=locked gradle --no-daemon --max-workers=2 :libs:security-core:test :services:ai-knowledge-service:test :services:ai-orchestrator-service:test || (cat services/ai-knowledge-service/build/test-results/test/TEST-*DocumentHttpTest.xml; exit 1)
# Preserve resolved dependencies for the isolated runtime PostgreSQL suite.
RUN --mount=type=cache,id=minibank-gradle-build,target=/home/gradle/.gradle,sharing=locked cp -a /home/gradle/.gradle /opt/knowledge-gradle-cache
ENV GRADLE_USER_HOME=/opt/knowledge-gradle-cache
