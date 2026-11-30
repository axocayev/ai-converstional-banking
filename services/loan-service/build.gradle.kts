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
    testImplementation(project(":services:account-service")) // Test-only, independently booted ledger application.
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.named<Test>("test") {
    useJUnitPlatform { excludeTags("postgres") }
    classpath = classpath.filter { !it.path.contains("/services/account-service/build/") }
}
tasks.register<Test>("postgresTest") {
    group = "verification"
    description = "Loan/account PostgreSQL HTTP integration, decision races and disbursement recovery."
    systemProperty("minibank.e2e.account-resources", project(":services:account-service").layout.projectDirectory.dir("src/main/resources").asFile.absolutePath)
    systemProperty("minibank.e2e.loan-resources", layout.projectDirectory.dir("src/main/resources").asFile.absolutePath)
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform { includeTags("postgres") }
    shouldRunAfter(tasks.named("test"))
}
