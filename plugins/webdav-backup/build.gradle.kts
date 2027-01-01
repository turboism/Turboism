plugins {
    id("turboism.plugin-conventions")
}

dependencies {
    pluginShared(project(":plugins:shared:settings-binding"))
    pluginShared(project(":plugins:shared:swing-utils"))
}

turboismPlugin.verifySubscriberCatalog(
    "dev.turboism.plugin.webdavbackup.BackupPlugin__TurboismSubscriberCatalog"
)
