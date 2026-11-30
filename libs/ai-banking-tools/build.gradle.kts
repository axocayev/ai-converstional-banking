plugins { `java-library` }
dependencies {
 api(project(":libs:ai-common"))
 implementation(project(":libs:service-foundation"))
 implementation("org.springframework.boot:spring-boot-starter-security-oauth2-client")
 testImplementation("org.springframework.boot:spring-boot-starter-test")
 testImplementation(testFixtures(project(":libs:security-core")))
 testRuntimeOnly("org.junit.platform:junit-platform-launcher")
 api("dev.langchain4j:langchain4j:1.13.0")
 api("dev.langchain4j:langchain4j-ollama:1.13.0")
}
