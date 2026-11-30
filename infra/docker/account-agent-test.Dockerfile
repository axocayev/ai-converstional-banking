FROM gradle:8.14.3-jdk21
WORKDIR /workspace
COPY settings.gradle.kts build.gradle.kts ./
COPY libs libs
COPY apps apps
COPY services services
RUN --mount=type=cache,id=minibank-gradle-build,target=/home/gradle/.gradle,sharing=locked gradle --no-daemon --max-workers=2 :services:ai-orchestrator-service:test --tests '*AccountAgentTest' --tests '*AccountToolModelIntegrationTest' || (cat services/ai-orchestrator-service/build/test-results/test/TEST-*AccountAgentTest.xml; exit 1)
