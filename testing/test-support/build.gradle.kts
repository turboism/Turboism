plugins {
    id("turboism.java-conventions")
}

dependencies {
    implementation(project(":sdk"))
    compileOnly(platform(libs.junit.bom))
    compileOnly(libs.junit.jupiter)
}
