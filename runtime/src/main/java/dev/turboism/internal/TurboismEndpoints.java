package dev.turboism.internal;

/** Canonical first-party origins, repository paths, and documentation URLs. */
public final class TurboismEndpoints {

    /** Site origin. */
    public static final String SITE_ORIGIN = "https://turboism.dev";
    /** Www origin. */
    public static final String WWW_ORIGIN = "https://www.turboism.dev";
    /** Api host. */
    public static final String API_HOST = "api.turboism.dev";
    /** Api origin. */
    public static final String API_ORIGIN = "https://" + API_HOST;
    /** Download origin. */
    public static final String DOWNLOAD_ORIGIN = "https://dl.turboism.dev";
    /** Plugin origin. */
    public static final String PLUGIN_ORIGIN = "https://plugin.turboism.dev";
    /** Docs origin. */
    public static final String DOCS_ORIGIN = "https://docs.turboism.dev";
    /** Thanks origin. */
    public static final String THANKS_ORIGIN = "https://thanks.turboism.dev";

    /** Github repository. */
    public static final String GITHUB_REPOSITORY = "turboism/Turboism";
    /** Github repo url. */
    public static final String GITHUB_REPO_URL = "https://github.com/" + GITHUB_REPOSITORY;
    /** Github releases url. */
    public static final String GITHUB_RELEASES_URL = GITHUB_REPO_URL + "/releases";
    /** Github blob main prefix. */
    public static final String GITHUB_BLOB_MAIN_PREFIX = GITHUB_REPO_URL + "/blob/main/";
    /** Github issues url. */
    public static final String GITHUB_ISSUES_URL = GITHUB_REPO_URL + "/issues";
    /** Github license url. */
    public static final String GITHUB_LICENSE_URL = GITHUB_BLOB_MAIN_PREFIX + "LICENSE";
    /** Github eula url. */
    public static final String GITHUB_EULA_URL = GITHUB_BLOB_MAIN_PREFIX + "EULA.md";
    /** Github raw content prefix. */
    public static final String GITHUB_RAW_CONTENT_PREFIX =
            "https://raw.githubusercontent.com/" + GITHUB_REPOSITORY + "/";
    /** Github api contents prefix. */
    public static final String GITHUB_API_CONTENTS_PREFIX =
            "https://api.github.com/repos/" + GITHUB_REPOSITORY + "/contents/";

    /** Releases prefix. */
    public static final String RELEASES_PREFIX = API_ORIGIN + "/v1/releases/";
    /** Changelog url. */
    public static final String CHANGELOG_URL = API_ORIGIN + "/v1/changelog";
    /** Plugin catalog url. */
    public static final String PLUGIN_CATALOG_URL = PLUGIN_ORIGIN + "/api/v2/catalog.json";
    /** Plugin catalog signature url. */
    public static final String PLUGIN_CATALOG_SIGNATURE_URL = PLUGIN_ORIGIN + "/api/v2/catalog.json.sig";
    /** Plugin metrics url. */
    public static final String PLUGIN_METRICS_URL = PLUGIN_ORIGIN + "/api/v2/metrics";
    /** Plugin metrics download url. */
    public static final String PLUGIN_METRICS_DOWNLOAD_URL = PLUGIN_ORIGIN + "/api/v2/metrics/download";
    /** Plugin metrics like url. */
    public static final String PLUGIN_METRICS_LIKE_URL = PLUGIN_ORIGIN + "/api/v2/metrics/like";
    /** Plugin artifacts api prefix. */
    public static final String PLUGIN_ARTIFACTS_API_PREFIX = API_ORIGIN + "/v1/plugins/artifacts/";
    /** Plugin artifacts cdn prefix. */
    public static final String PLUGIN_ARTIFACTS_CDN_PREFIX = DOWNLOAD_ORIGIN + "/plugins/";

    /** Download page url. */
    public static final String DOWNLOAD_PAGE_URL = SITE_ORIGIN + "/download";
    /** Sponsor page url. */
    public static final String SPONSOR_PAGE_URL = SITE_ORIGIN + "/sponsor";
    /** Plugin market url. */
    public static final String PLUGIN_MARKET_URL = SITE_ORIGIN + "/plugins";
    /** Plugin market item prefix. */
    public static final String PLUGIN_MARKET_ITEM_PREFIX = PLUGIN_MARKET_URL + "/";
    /** Links to the plugin development guide. */
    public static final String PLUGIN_DEV_DOCS_URL = DOCS_ORIGIN + "/build-a-plugin/overview";
    /** Points to the official Discord community invite. */
    public static final String DISCORD_INVITE_URL = "https://discord.gg/bect4anknH";
    /** Provides the official QQ support group number. */
    public static final String QQ_GROUP_NUMBER = "726739398";

    private TurboismEndpoints() {}
}
