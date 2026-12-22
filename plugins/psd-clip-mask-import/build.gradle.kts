plugins {
    id("turboism.plugin-conventions")
}

sourceSets.main { java.srcDir("../shared/psd/src/main/java") }

spotless {
    java {
        target("src/**/*.java", "../shared/psd/src/**/*.java")
    }
}
