package dev.turboism.adapter.cubism.lifecycle;

/**
 * Marker interface for runtime services whose export entry points already coordinate
 * {@link ExportLifecycleCoordinator} internally (for example, by routing through the verified
 * editor command pipeline), so facade wrappers avoid double-wrapping them.
 */
public interface ExportLifecycleManaged {}
