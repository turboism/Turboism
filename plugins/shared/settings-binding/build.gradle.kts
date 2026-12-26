plugins {
    id("turboism.java-conventions")
}

dependencies {
    compileOnly(project(":sdk"))
    testImplementation(project(":sdk"))
    testImplementation(project(":testing:test-support"))
}
