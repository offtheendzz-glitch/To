
plugins {
    java
}

group = "site.hynel"
version = "1.1.0"

repositories {
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.extendedclip.com/content/repositories/placeholderapi/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.3.build.+")
    compileOnly("me.clip:placeholderapi:2.11.6")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

sourceSets {
    main {
        java {
            setSrcDirs(listOf("."))
            include(
                "HynelToken.java",
                "HynelTokenExpansion.java"
            )
        }

        resources {
            setSrcDirs(listOf("."))
            include(
                "plugin.yml",
                "config.yml",
                "shop.yml",
                "exchange.yml",
                "messages.yml"
            )
        }
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
}

tasks.jar {
    archiveBaseName.set("HynelToken")
}
