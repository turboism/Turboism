plugins {
    id("turboism.plugin-conventions")
}

sourceSets.main {
    java.srcDir("../shared/declarative-mesh/src/main/java")
}

spotless {
    java {
        target("src/**/*.java", "../shared/declarative-mesh/src/**/*.java")
    }
}
