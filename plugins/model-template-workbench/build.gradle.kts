plugins {
    id("turboism.plugin-conventions")
}

dependencies {
    pluginShared(project(":plugins:shared:swing-utils"))
}

turboismPlugin.verifySubscriberCatalog(
    "dev.turboism.plugin.modeltemplateworkbench.ModelTemplateWorkbenchPlugin__TurboismSubscriberCatalog"
)
