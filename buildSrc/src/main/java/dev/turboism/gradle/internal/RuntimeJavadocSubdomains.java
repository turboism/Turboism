package dev.turboism.gradle.internal;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.gradle.api.GradleException;

/**
 * Parses per-subdomain {@code :runtime} Javadoc depth ceilings from {@code scripts/test/check_code_quality.py}.
 *
 * <p>Loading is fail-closed so the strict {@code -Xdoclint:all -Xwerror} subdomain gate cannot
 * silently shrink if a map declaration is renamed or omits a subdomain.
 */
public final class RuntimeJavadocSubdomains {

    private static final String OTHER_SUBDOMAIN = "other";

    private static final Pattern NAMED_SUBDOMAINS_BLOCK =
            Pattern.compile("RUNTIME_JAVADOC_NAMED_SUBDOMAINS\\s*=\\s*\\(([^)]*)\\)", Pattern.DOTALL);

    private static final Pattern QUOTED_STRING = Pattern.compile("\"([^\"]+)\"");

    private static final Pattern DICT_ENTRY = Pattern.compile("\"([^\"]+)\"\\s*:\\s*(-?\\d+)");

    private final List<String> zeroBacklogNamedSubdomains;
    private final List<String> nonZeroNamedSubdomains;
    private final boolean otherSubdomainZeroBacklog;

    private RuntimeJavadocSubdomains(
            List<String> zeroBacklogNamedSubdomains,
            List<String> nonZeroNamedSubdomains,
            boolean otherSubdomainZeroBacklog) {
        this.zeroBacklogNamedSubdomains = List.copyOf(zeroBacklogNamedSubdomains);
        this.nonZeroNamedSubdomains = List.copyOf(nonZeroNamedSubdomains);
        this.otherSubdomainZeroBacklog = otherSubdomainZeroBacklog;
    }

    /**
     * Loads and parses the subdomain ceilings from {@code checkCodeQualityScript}.
     *
     * @param checkCodeQualityScript path to {@code scripts/test/check_code_quality.py}
     * @return parsed subdomain backlog classification
     */
    public static RuntimeJavadocSubdomains load(Path checkCodeQualityScript) {
        String text;
        try {
            text = Files.readString(checkCodeQualityScript, StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new GradleException(
                    "Unable to read " + checkCodeQualityScript + " for :runtime Javadoc subdomain ceilings", failure);
        }
        return parse(text);
    }

    /**
     * Parses subdomain ceilings from the text of {@code scripts/test/check_code_quality.py}.
     *
     * @param scriptText Python source text declaring runtime Javadoc subdomain ceilings
     * @return parsed subdomain backlog classification
     */
    public static RuntimeJavadocSubdomains parse(String scriptText) {
        Matcher namedMatcher = NAMED_SUBDOMAINS_BLOCK.matcher(scriptText);
        if (!namedMatcher.find()) {
            throw new GradleException("Missing RUNTIME_JAVADOC_NAMED_SUBDOMAINS in check_code_quality.py");
        }
        List<String> namedSubdomains = new ArrayList<>();
        Matcher itemMatcher = QUOTED_STRING.matcher(namedMatcher.group(1));
        while (itemMatcher.find()) {
            namedSubdomains.add(itemMatcher.group(1));
        }
        if (namedSubdomains.isEmpty()) {
            throw new GradleException("RUNTIME_JAVADOC_NAMED_SUBDOMAINS in check_code_quality.py is empty");
        }

        Map<String, Integer> constructors =
                parseBacklogDict(scriptText, "JAVADOC_RUNTIME_CONSTRUCTOR_BACKLOG_BY_SUBDOMAIN");
        Map<String, Integer> members = parseBacklogDict(scriptText, "JAVADOC_RUNTIME_MEMBER_BACKLOG_BY_SUBDOMAIN");
        Map<String, Integer> tags = parseBacklogDict(scriptText, "JAVADOC_RUNTIME_TAG_BACKLOG_BY_SUBDOMAIN");

        List<String> zeroNamed = new ArrayList<>();
        List<String> nonZeroNamed = new ArrayList<>();
        for (String subdomain : namedSubdomains) {
            int total = requireSubdomainTotal(subdomain, constructors, members, tags);
            if (total == 0) {
                zeroNamed.add(subdomain);
            } else {
                nonZeroNamed.add(subdomain);
            }
        }
        int otherTotal = requireSubdomainTotal(OTHER_SUBDOMAIN, constructors, members, tags);
        return new RuntimeJavadocSubdomains(zeroNamed, nonZeroNamed, otherTotal == 0);
    }

    private static Map<String, Integer> parseBacklogDict(String scriptText, String name) {
        Pattern blockPattern =
                Pattern.compile(Pattern.quote(name) + "\\s*(?::[^=]+)?=\\s*\\{([^}]*)\\}", Pattern.DOTALL);
        Matcher blockMatcher = blockPattern.matcher(scriptText);
        if (!blockMatcher.find()) {
            throw new GradleException("Missing " + name + " in check_code_quality.py");
        }
        Map<String, Integer> values = new LinkedHashMap<>();
        Matcher entryMatcher = DICT_ENTRY.matcher(blockMatcher.group(1));
        while (entryMatcher.find()) {
            String key = entryMatcher.group(1);
            int value = Integer.parseInt(entryMatcher.group(2));
            if (value < 0) {
                throw new GradleException("Negative ceiling " + value + " for subdomain '" + key + "' in " + name);
            }
            values.put(key, value);
        }
        if (values.isEmpty()) {
            throw new GradleException(name + " in check_code_quality.py is empty");
        }
        return values;
    }

    private static int requireSubdomainTotal(
            String subdomain,
            Map<String, Integer> constructors,
            Map<String, Integer> members,
            Map<String, Integer> tags) {
        Integer c = constructors.get(subdomain);
        Integer m = members.get(subdomain);
        Integer t = tags.get(subdomain);
        if (c == null || m == null || t == null) {
            throw new GradleException("Subdomain '" + subdomain
                    + "' is missing from one or more JAVADOC_RUNTIME_*_BACKLOG_BY_SUBDOMAIN maps");
        }
        return c + m + t;
    }

    /**
     * Returns named {@code :runtime} subdomains whose constructor, member, and tag ceilings are all zero.
     *
     * @return immutable list of zero-backlog named subdomains
     */
    public List<String> zeroBacklogNamedSubdomains() {
        return zeroBacklogNamedSubdomains;
    }

    /**
     * Returns named {@code :runtime} subdomains that still have non-zero depth backlog.
     *
     * @return immutable list of non-zero named subdomains
     */
    public List<String> nonZeroNamedSubdomains() {
        return nonZeroNamedSubdomains;
    }

    /**
     * Returns whether the catch-all {@code other} subdomain has zero depth backlog.
     *
     * @return {@code true} when constructors, members, and tags for {@code other} are all zero
     */
    public boolean otherSubdomainZeroBacklog() {
        return otherSubdomainZeroBacklog;
    }

    /**
     * Returns whether at least one subdomain is eligible for strict {@code -Xdoclint:all -Xwerror} checking.
     *
     * @return {@code true} if any named subdomain or {@code other} has zero backlog
     */
    public boolean hasZeroBacklogSubdomains() {
        return !zeroBacklogNamedSubdomains.isEmpty() || otherSubdomainZeroBacklog;
    }
}
