plugins {
    id("turboism.java-conventions")
}

spotless {
    java {
        target("shared/**/src/**/*.java")
    }
}
