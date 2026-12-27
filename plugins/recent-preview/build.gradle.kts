plugins {
    id("turboism.plugin-conventions")
}

dependencies {
    pluginShared(project(":plugins:shared:io-utils"))
}

turboismPlugin.verifySubscriberCatalog(
    "dev.turboism.plugin.recentpreview.RecentPreviewPlugin__TurboismSubscriberCatalog"
)
