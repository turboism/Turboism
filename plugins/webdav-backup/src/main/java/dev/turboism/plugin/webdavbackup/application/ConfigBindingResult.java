package dev.turboism.plugin.webdavbackup.application;

/** Outcome of the WebDAV config schema registration. */
public enum ConfigBindingResult {
    /** Applied. */
    APPLIED,
    /** Permission denied. */
    PERMISSION_DENIED,
    /** Runtime unavailable. */
    RUNTIME_UNAVAILABLE
}
