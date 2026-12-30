plugins {
    java
}

group = "net.zerexa"
version = "2.0.0"

repositories {
    mavenCentral()
    maven("https://repo.bacteriawa.com/repository/maven-public/")
    maven("https://jitpack.io")
}

dependencies {
    compileOnly("fun.bm.lophine:lophine-api:26.3.build.1133-stable")
    compileOnly("com.github.MilkBowl:VaultAPI:1.7.1")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
}

tasks.jar {
    archiveBaseName.set("ZerexaNations")
}
