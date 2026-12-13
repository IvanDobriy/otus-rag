plugins {
    java
    checkstyle
    id("org.springframework.boot") version "3.5.16"
}

repositories {
    mavenCentral()
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

dependencies {
    implementation(platform("org.springframework.boot:spring-boot-dependencies:3.5.16"))
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("dev.langchain4j:langchain4j:1.24.1")
    implementation("dev.langchain4j:langchain4j-open-ai:1.24.1")
    implementation("org.apache.commons:commons-csv:1.14.1")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

checkstyle {
    toolVersion = "10.26.1"
}

tasks.test {
    useJUnitPlatform()
}
