plugins {
    id("turboism.plugin-conventions")
}

dependencies {
    pluginShared(project(":core-io"))
}

turboismPlugin.verifySubscriberCatalog(
    "dev.turboism.plugin.recentpreview.RecentPreviewPlugin__TurboismSubscriberCatalog"
)
