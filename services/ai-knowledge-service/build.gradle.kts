plugins { java; id("org.springframework.boot"); id("io.spring.dependency-management") }
dependencies {
 implementation(project(":libs:service-foundation"))
 implementation(project(":libs:ai-common"))
 implementation(project(":libs:ai-banking-tools"))
 implementation("org.springframework.boot:spring-boot-starter-jdbc")
 implementation("org.springframework.boot:spring-boot-starter-liquibase")
 implementation("org.apache.pdfbox:pdfbox:3.0.7")
 runtimeOnly("org.postgresql:postgresql")
 testImplementation("org.springframework.boot:spring-boot-starter-test")
 testRuntimeOnly("org.junit.platform:junit-platform-launcher")
 testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
 testImplementation(testFixtures(project(":libs:security-core")))
 testImplementation("org.testcontainers:testcontainers-postgresql")
 testRuntimeOnly("com.h2database:h2")
}

tasks.named<Test>("test") { useJUnitPlatform { excludeTags("postgres") } }
tasks.register<Test>("postgresTest") {
 group = "verification"
 description = "Real pgvector migrations, access filtering, lifecycle and concurrency; isolated PostgreSQL required."
 testClassesDirs = sourceSets.test.get().output.classesDirs
 classpath = sourceSets.test.get().runtimeClasspath
 useJUnitPlatform { includeTags("postgres") }
 shouldRunAfter(tasks.named("test"))
}
