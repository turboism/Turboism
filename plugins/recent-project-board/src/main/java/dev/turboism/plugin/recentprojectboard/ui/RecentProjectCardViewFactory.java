package dev.turboism.plugin.recentprojectboard.ui;

import dev.turboism.sdk.cubism.recentfile.RecentFileSummary;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.ui.PanelView;
import java.io.IOException;
import java.io.InputStream;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Pure {@link PanelView} factory for recent-project cards, rows, and empty-filter states.
 */
public final class RecentProjectCardViewFactory {

    private static final String ANIMATION_PROJECT_EXTENSION = ".can3";
    private static final double ANIMATION_ICON_GRID_RATIO = 0.5;
    private static final int ROW_PREVIEW_WIDTH = 96;
    private static final int ROW_PREVIEW_HEIGHT = 64;
    private static final int ROW_ANIMATION_ICON_SIZE = 44;
    private static final int ROW_TEXT_INSET = 12;
    private static final int CARD_ACTION_BAR_HEIGHT = 28;
    private static final DateTimeFormatter MODIFIED_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private RecentProjectCardViewFactory() {}

    /**
     * Builds the empty-state panel shown when active filters match no recent projects.
     *
     * @param localization plugin localization
     * @param clearFilterActionId action ID for clearing active filters
     * @return centered empty-filter panel view
     */
    public static PanelView emptyFilterContent(
            final PluginLocalization localization, final String clearFilterActionId) {
        return PanelView.centered(
                PanelView.column(
                        PanelView.textCentered(localization.text("board.filter.empty.title", "No matching projects")),
                        PanelView.textCentered(
                                localization.text(
                                        "board.filter.empty.hint", "Try a different keyword or project type."),
                                true),
                        PanelView.centered(PanelView.button(
                                clearFilterActionId,
                                localization.text("board.filter.clear", "Clear Filters"),
                                clearFilterActionId))),
                420,
                220);
    }

    /**
     * Arranges single-column rows separated by horizontal dividers.
     *
     * @param rows row card views
     * @return vertical column view with separators between rows
     */
    public static PanelView rowList(final List<PanelView> rows) {
        final List<PanelView> children = new ArrayList<>();
        for (PanelView row : rows) {
            if (!children.isEmpty()) {
                children.add(PanelView.separator());
            }
            children.add(row);
        }
        return PanelView.column(children.toArray(PanelView[]::new));
    }

    /**
     * Builds a multi-column grid card for a recent project.
     *
     * @param file recent project summary
     * @param imageSize square thumbnail size in pixels
     * @param textScale typography scale factor
     * @param openActionId action ID dispatched when the card is clicked
     * @param localization plugin localization
     * @param previews cached preview PNG bytes keyed by recent file ID
     * @param pinControlFactory factory for the per-card pin button
     * @param deleteControlFactory factory for the per-card preview-delete button
     * @return grid card panel view
     */
    public static PanelView gridCardFor(
            final RecentFileSummary file,
            final int imageSize,
            final float textScale,
            final String openActionId,
            final PluginLocalization localization,
            final Map<String, byte[]> previews,
            final Function<RecentFileSummary, PanelView> pinControlFactory,
            final Function<RecentFileSummary, PanelView> deleteControlFactory) {
        final boolean animation = isAnimationProject(file);
        final PanelView preview;
        if (animation) {
            final int iconSize = Math.max(1, (int) Math.round(imageSize * ANIMATION_ICON_GRID_RATIO));
            preview = PanelView.centered(
                    PanelView.hostImage(
                            PanelView.HostImageKind.ANIMATION_PROJECT_ICON,
                            thumbnailHoverText(file),
                            localization.text("board.noPreview", "No preview"),
                            iconSize,
                            iconSize),
                    imageSize,
                    imageSize);
        } else {
            final byte[] png = previews.get(file.id().value());
            preview = png == null
                    ? PanelView.centered(
                            PanelView.column(PanelView.textCentered(
                                    localization.text("board.noPreview", "No preview"), true, textScale)),
                            imageSize,
                            imageSize)
                    : PanelView.centered(
                            PanelView.scaledImage(png, thumbnailHoverText(file), imageSize, imageSize),
                            imageSize,
                            imageSize);
        }
        final String modified = file.lastModified().map(MODIFIED_FORMAT::format).orElse("");
        final PanelView cardActions = animation
                ? PanelView.row(pinControlFactory.apply(file))
                : PanelView.row(pinControlFactory.apply(file), deleteControlFactory.apply(file));
        final PanelView topBar =
                PanelView.centered(PanelView.spaceBetween(PanelView.text(""), cardActions), 0, CARD_ACTION_BAR_HEIGHT);
        return PanelView.flatCard(
                file.id().value(),
                openActionId,
                PanelView.column(
                        topBar,
                        preview,
                        PanelView.textCentered(file.displayName(), false, textScale),
                        PanelView.textCentered(modified, true, textScale)));
    }

    /**
     * Builds a single-column row card for a recent project.
     *
     * @param file recent project summary
     * @param textScale typography scale factor
     * @param openActionId action ID dispatched when the card is clicked
     * @param localization plugin localization
     * @param previews cached preview PNG bytes keyed by recent file ID
     * @param pinControlFactory factory for the per-card pin button
     * @param deleteControlFactory factory for the per-card preview-delete button
     * @return row card panel view
     */
    public static PanelView rowCardFor(
            final RecentFileSummary file,
            final float textScale,
            final String openActionId,
            final PluginLocalization localization,
            final Map<String, byte[]> previews,
            final Function<RecentFileSummary, PanelView> pinControlFactory,
            final Function<RecentFileSummary, PanelView> deleteControlFactory) {
        final boolean animation = isAnimationProject(file);
        final PanelView preview;
        if (animation) {
            preview = PanelView.centered(
                    PanelView.hostImage(
                            PanelView.HostImageKind.ANIMATION_PROJECT_ICON,
                            thumbnailHoverText(file),
                            localization.text("board.noPreview", "No preview"),
                            ROW_ANIMATION_ICON_SIZE,
                            ROW_ANIMATION_ICON_SIZE),
                    ROW_PREVIEW_WIDTH,
                    ROW_PREVIEW_HEIGHT);
        } else {
            final byte[] png = previews.get(file.id().value());
            preview = png == null
                    ? PanelView.centered(
                            PanelView.column(PanelView.textCentered(
                                    localization.text("board.noPreview", "No preview"), true, textScale)),
                            ROW_PREVIEW_WIDTH,
                            ROW_PREVIEW_HEIGHT)
                    : PanelView.centered(
                            PanelView.scaledImage(png, thumbnailHoverText(file), ROW_PREVIEW_WIDTH, ROW_PREVIEW_HEIGHT),
                            ROW_PREVIEW_WIDTH,
                            ROW_PREVIEW_HEIGHT);
        }
        final String modified = file.lastModified().map(MODIFIED_FORMAT::format).orElse("");
        final PanelView rowActions = animation
                ? PanelView.row(pinControlFactory.apply(file))
                : PanelView.row(pinControlFactory.apply(file), deleteControlFactory.apply(file));
        return PanelView.flatCard(
                file.id().value(),
                openActionId,
                PanelView.spaceBetween(
                        PanelView.leftRow(
                                preview,
                                PanelView.padded(
                                        PanelView.column(
                                                PanelView.text(file.displayName(), false, textScale),
                                                PanelView.text(modified, true, textScale)),
                                        0,
                                        ROW_TEXT_INSET,
                                        0,
                                        0)),
                        rowActions));
    }

    /**
     * Hover text of one thumbnail: the full project path, falling back to its display name.
     *
     * @param file recent project summary
     * @return hover tooltip text
     */
    public static String thumbnailHoverText(final RecentFileSummary file) {
        return file.path().filter(path -> !path.isBlank()).orElseGet(file::displayName);
    }

    /**
     * Identifies Cubism animation projects ({@code .can3}) by display name or path.
     *
     * @param file recent project summary
     * @return {@code true} if the entry is an animation project
     */
    public static boolean isAnimationProject(final RecentFileSummary file) {
        if (file == null) {
            return false;
        }
        if (file.displayName().toLowerCase(Locale.ROOT).endsWith(ANIMATION_PROJECT_EXTENSION)) {
            return true;
        }
        return file.path()
                .map(path -> path.toLowerCase(Locale.ROOT).endsWith(ANIMATION_PROJECT_EXTENSION))
                .orElse(false);
    }

    /**
     * Builds the type-filter dropdown options.
     *
     * @param localization localization bundle
     * @return immutable list of dropdown options
     */
    public static List<PanelView.Option> typeFilterOptions(final PluginLocalization localization) {
        return List.of(
                PanelView.option("all", localization.text("board.filter.type.all", "All Projects")),
                PanelView.option("model", localization.text("board.filter.type.model", "Models (.cmo3)")),
                PanelView.option("animation", localization.text("board.filter.type.animation", "Animations (.can3)")));
    }

    /**
     * Builds an icon-only button or text fallback when the bundled icon mask is missing.
     *
     * @param sourceId control source identifier
     * @param iconName bundled icon resource name
     * @param actionId action identifier dispatched on click
     * @param tooltip localized button tooltip and fallback label
     * @param icons icon cache keyed by icon name
     * @param logger plugin logger
     * @return icon button or fallback text button view
     */
    public static PanelView iconControl(
            final String sourceId,
            final String iconName,
            final String actionId,
            final String tooltip,
            final Map<String, byte[]> icons,
            final PluginLogger logger) {
        final byte[] icon = icons.computeIfAbsent(iconName, name -> loadIcon(name, logger));
        return icon.length == 0
                ? PanelView.button(sourceId, tooltip, actionId)
                : PanelView.iconButton(sourceId, icon, tooltip, actionId);
    }

    /**
     * Loads a bundled Lucide icon PNG mask from plugin resources.
     *
     * @param name icon resource base name
     * @param logger plugin logger
     * @return raw PNG bytes, or an empty array when unavailable
     */
    public static byte[] loadIcon(final String name, final PluginLogger logger) {
        final String path = "/icons/lucide/" + name + ".png";
        try (InputStream stream = RecentProjectCardViewFactory.class.getResourceAsStream(path)) {
            if (stream == null) {
                logger.warn("Recent project board icon is missing: " + path);
                return new byte[0];
            }
            return stream.readAllBytes();
        } catch (IOException failure) {
            logger.warn("Recent project board icon could not be read: " + name);
            return new byte[0];
        }
    }

    /**
     * Builds the board header controls row.
     *
     * @param localization localization bundle
     * @param searchActionId action ID for search input updates
     * @param searchQuery current search query text
     * @param filterSearchWidth preferred width of the search field
     * @param typeFilterActionId action ID for type-filter selection changes
     * @param typeFilterValue currently selected type-filter value
     * @param filterTypeWidth preferred width of the type-filter dropdown
     * @param headerControlHeight preferred height of header controls
     * @param canCreateNewProject whether creating a new model project is enabled
     * @param createIconName icon name for the create-model button
     * @param createActionId action ID for creating a new model project
     * @param canCreateAnimationProject whether creating a new animation project is enabled
     * @param createAnimationIconName icon name for the create-animation button
     * @param createAnimationActionId action ID for creating a new animation project
     * @param layoutControl layout-toggle control view
     * @param icons icon cache keyed by icon name
     * @param logger plugin logger
     * @return header controls row view
     */
    public static PanelView headerControls(
            final PluginLocalization localization,
            final String searchActionId,
            final String searchQuery,
            final int filterSearchWidth,
            final String typeFilterActionId,
            final String typeFilterValue,
            final int filterTypeWidth,
            final int headerControlHeight,
            final boolean canCreateNewProject,
            final String createIconName,
            final String createActionId,
            final boolean canCreateAnimationProject,
            final String createAnimationIconName,
            final String createAnimationActionId,
            final PanelView layoutControl,
            final Map<String, byte[]> icons,
            final PluginLogger logger) {
        final List<PanelView> controls = new ArrayList<>();
        controls.add(PanelView.centered(
                PanelView.searchInput(
                        searchActionId,
                        localization.text("board.filter.search.label", "Search"),
                        searchQuery,
                        searchActionId),
                filterSearchWidth,
                headerControlHeight));
        controls.add(PanelView.centered(
                PanelView.select(
                        typeFilterActionId,
                        localization.text("board.filter.type.label", "Type"),
                        typeFilterOptions(localization),
                        typeFilterValue,
                        typeFilterActionId),
                filterTypeWidth,
                headerControlHeight));
        if (canCreateNewProject) {
            controls.add(iconControl(
                    createActionId,
                    createIconName,
                    createActionId,
                    localization.text("board.create", "Create New Project"),
                    icons,
                    logger));
        }
        if (canCreateAnimationProject) {
            controls.add(iconControl(
                    createAnimationActionId,
                    createAnimationIconName,
                    createAnimationActionId,
                    localization.text("board.createAnimation", "Create New Animation Project"),
                    icons,
                    logger));
        }
        controls.add(layoutControl);
        return PanelView.row(controls.toArray(PanelView[]::new));
    }
}
