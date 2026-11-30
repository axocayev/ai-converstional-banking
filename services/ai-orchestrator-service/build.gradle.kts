plugins { java; id("org.springframework.boot"); id("io.spring.dependency-management") }
dependencies {
 implementation(project(":libs:service-foundation"))
 implementation(project(":libs:ai-common"))
 implementation(project(":libs:ai-banking-tools"))
 implementation("org.springframework.boot:spring-boot-starter-jdbc")
 implementation("org.springframework.boot:spring-boot-starter-liquibase")
 runtimeOnly("org.postgresql:postgresql")
 testImplementation("org.springframework.boot:spring-boot-starter-test")
 testRuntimeOnly("org.junit.platform:junit-platform-launcher")
 testRuntimeOnly("com.h2database:h2")
 testImplementation("org.testcontainers:testcontainers-postgresql")
 testImplementation("org.testcontainers:testcontainers-junit-jupiter")
 testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
 testImplementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server-test")
 testImplementation(testFixtures(project(":libs:security-core")))
 implementation("org.bsc.langgraph4j:langgraph4j-core:1.8.12")
}

tasks.named<Test>("test") { useJUnitPlatform { excludeTags("postgres") } }
tasks.register<Test>("postgresTest") {
 group = "verification"
 description = "AI transfer approval claims, retries and immutable payloads with PostgreSQL."
 testClassesDirs = sourceSets.test.get().output.classesDirs
 classpath = sourceSets.test.get().runtimeClasspath
 useJUnitPlatform { includeTags("postgres") }
 shouldRunAfter(tasks.named("test"))
}
