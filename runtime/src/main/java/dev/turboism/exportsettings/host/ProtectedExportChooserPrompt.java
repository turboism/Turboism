package dev.turboism.exportsettings.host;

import java.io.File;

/**
 * Callback port invoked by {@link VerifiedProtectedExportHostOperations} when an export destination
 * {@code .moc3} file must be chosen interactively by the user.
 *
 * <p>Keeps {@code dev.turboism.exportsettings.host} free of {@code javax.swing} dependencies while
 * allowing {@code dev.turboism.exportsettings.dialog} to supply the Swing chooser implementation.</p>
 */
@FunctionalInterface
public interface ProtectedExportChooserPrompt {

    /**
     * Prompts the user to pick a target {@code .moc3} file on the EDT.
     *
     * @param parentWindow optional host main frame window ({@code java.awt.Component} in Swing)
     * @param sourceFile optional active source document file used to seed the initial directory and stem
     * @return chosen destination {@code .moc3} file, or {@code null} when cancelled or unavailable
     */
    File chooseExportDestination(Object parentWindow, File sourceFile);
}
