plugins {
    id("turboism.plugin-conventions")
}

dependencies {
    pluginShared(project(":plugins:shared:psd"))
    pluginShared(project(":plugins:shared:settings-binding"))
}
