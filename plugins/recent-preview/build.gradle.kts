plugins {
    id("turboism.plugin-conventions")
}

dependencies {
    pluginShared(project(":plugins:shared:digest-utils"))
}

turboismPlugin.verifySubscriberCatalog(
    "dev.turboism.plugin.recentpreview.RecentPreviewPlugin__TurboismSubscriberCatalog"
)
