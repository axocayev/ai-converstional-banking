plugins { `java-library` }
dependencies {
    implementation("org.springframework:spring-tx")
    api(project(":libs:security-core"))
    implementation("org.springframework.boot:spring-boot-starter-security-oauth2-client")
    api("org.springframework.boot:spring-boot-starter-webmvc")
    api("org.springframework.boot:spring-boot-starter-validation")
    api("org.springframework.boot:spring-boot-starter-security")
    api("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")
    api("org.springframework.boot:spring-boot-starter-actuator")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation(testFixtures(project(":libs:security-core")))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
