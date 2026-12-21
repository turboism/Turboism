package dev.turboism.plugin.webdavbackup.application;

/** Outcome of the WebDAV config schema registration. */
public enum ConfigBindingResult {
    APPLIED,
    PERMISSION_DENIED,
    RUNTIME_UNAVAILABLE
}
