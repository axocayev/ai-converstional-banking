plugins {
    java
    id("org.springframework.boot")
    id("io.spring.dependency-management")
}
dependencyManagement {
    imports { mavenBom("org.springframework.cloud:spring-cloud-dependencies:2025.1.4") }
}
dependencies {
    implementation(project(":libs:security-core"))
    testImplementation(testFixtures(project(":libs:security-core")))
    implementation("org.springframework.cloud:spring-cloud-starter-gateway-server-webflux")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webflux-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
