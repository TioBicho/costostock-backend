plugins {
    kotlin("jvm") version "1.9.25"
    kotlin("plugin.spring") version "1.9.25"
    kotlin("plugin.jpa") version "1.9.25"
    id("org.springframework.boot") version "3.3.5"
    id("io.spring.dependency-management") version "1.1.6"
    jacoco
}

group = "cl.costostock"
version = "0.0.1"

java {
    toolchain { languageVersion = JavaLanguageVersion.of(17) }
}

repositories { mavenCentral() }

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    // Solo BCrypt; no traemos todo Spring Security
    implementation("org.springframework.security:spring-security-crypto:6.3.4")
    // Tokens JWE (cifrados)
    implementation("io.jsonwebtoken:jjwt-api:0.12.6")
    runtimeOnly("io.jsonwebtoken:jjwt-impl:0.12.6")
    runtimeOnly("io.jsonwebtoken:jjwt-jackson:0.12.6")
    runtimeOnly("com.h2database:h2")
    runtimeOnly("org.postgresql:postgresql")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    // Mocks para pruebas unitarias (idiomático en Kotlin: soporta clases final, objetos, etc.)
    testImplementation("io.mockk:mockk:1.13.12")
}

kotlin { compilerOptions { freeCompilerArgs.add("-Xjsr305=strict") } }

tasks.withType<Test> {
    useJUnitPlatform()
    finalizedBy(tasks.jacocoTestReport) // genera el reporte de cobertura después de los tests
}

jacoco { toolVersion = "0.8.12" }

tasks.jacocoTestReport {
    dependsOn(tasks.test)
    reports {
        xml.required.set(true)  // para CI / SonarQube
        html.required.set(true) // build/reports/jacoco/test/html/index.html
    }
    // Excluye la clase main(): no aporta valor medirla
    classDirectories.setFrom(
        files(classDirectories.files.map {
            fileTree(it) { exclude("**/ApplicationKt.class", "**/AuthServiceApplication.class") }
        })
    )
}
