plugins {
    id("turboism.plugin-conventions")
}

sourceSets.main {
    java.srcDir("../shared/settings-binding/src/main/java")
}

spotless {
    java {
        target("src/**/*.java", "../shared/settings-binding/src/**/*.java")
    }
}

turboismPlugin.verifySubscriberCatalog(
    "dev.turboism.plugin.webdavbackup.BackupPlugin__TurboismSubscriberCatalog"
)
