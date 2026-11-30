plugins {
    java
    id("org.springframework.boot")
    id("io.spring.dependency-management")
}
dependencies {
    testImplementation(testFixtures(project(":libs:security-core")))
    implementation(project(":libs:service-foundation"))
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-liquibase")
    implementation("org.springframework.boot:spring-boot-starter-amqp")
    runtimeOnly("org.postgresql:postgresql")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server-test")
    testImplementation("com.h2database:h2")
    testImplementation(project(":services:account-service")) // End-to-end tests boot an independent account application only.
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.named<Test>("test") {
    useJUnitPlatform { excludeTags("postgres") }
    // PostgreSQL E2E tests need the account jar, but H2 unit tests must see only this service's changelog.
    classpath = classpath.filter { !it.path.contains("/services/account-service/build/") }
}
tasks.register<Test>("postgresTest") {
    systemProperty("minibank.e2e.account-resources", project(":services:account-service").layout.projectDirectory.dir("src/main/resources").asFile.absolutePath)
    systemProperty("minibank.e2e.transfer-resources", layout.projectDirectory.dir("src/main/resources").asFile.absolutePath)
    group = "verification"
    description = "Real HTTP transfer/account flow with separate PostgreSQL databases and timeout recovery."
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform { includeTags("postgres") }
    shouldRunAfter(tasks.named("test"))
}
