plugins {
    id("turboism.plugin-conventions")
}

dependencies {
    pluginShared(project(":core-io"))
    pluginShared(project(":plugins:shared:settings-binding"))
    pluginShared(project(":plugins:shared:swing-utils"))
}
