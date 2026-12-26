plugins {
    id("turboism.plugin-conventions")
}

dependencies {
    pluginShared(project(":plugins:shared:settings-binding"))
}

turboismPlugin.verifySubscriberCatalog(
    "dev.turboism.plugin.webdavbackup.BackupPlugin__TurboismSubscriberCatalog"
)
