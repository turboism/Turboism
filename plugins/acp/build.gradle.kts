plugins {
    id("turboism.plugin-conventions")
}

dependencies {
    pluginShared(project(":plugins:shared:io-utils"))
    pluginShared(project(":plugins:shared:digest-utils"))
    pluginShared(project(":plugins:shared:settings-binding"))
    pluginShared(project(":plugins:shared:swing-utils"))
}
