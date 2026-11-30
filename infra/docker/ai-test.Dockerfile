FROM gradle:8.14.3-jdk21
WORKDIR /workspace
COPY settings.gradle.kts build.gradle.kts ./
COPY libs libs
COPY apps apps
COPY services services
RUN --mount=type=cache,id=minibank-gradle-build,target=/home/gradle/.gradle,sharing=locked gradle --no-daemon --max-workers=2 :libs:service-foundation:test :libs:ai-banking-tools:test :libs:security-core:test :services:account-service:test :services:ai-orchestrator-service:test :services:ai-knowledge-service:test :services:ai-orchestrator-service:dependencyInsight --dependency langchain4j-core --configuration runtimeClasspath || (cat services/ai-orchestrator-service/build/test-results/test/*.xml; exit 1)
