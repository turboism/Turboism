package dev.turboism.plugin.webdavbackup.webdav;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * Secure parser for WebDAV {@code PROPFIND} multistatus XML responses.
 *
 * <p>Disables XML external entities (XXE), filters out collections, self-references,
 * and unsafe or path-traversing hrefs, and returns direct child entries sorted
 * newest first.</p>
 */
final class WebDavMultistatusParser {

    private static final String DAV_NAMESPACE = "DAV:";

    private WebDavMultistatusParser() {}

    static List<RemoteBackupEntry> parse(final byte[] xmlBytes, final URI collectionUri) {
        final Document document = parseXmlSecurely(xmlBytes);
        final String normalizedCollectionPath = normalizeCollectionRawPath(collectionUri.getRawPath());
        final List<RemoteBackupEntry> entries = new ArrayList<>();
        final NodeList responseNodes = document.getElementsByTagNameNS("*", "response");
        for (int i = 0; i < responseNodes.getLength(); i++) {
            final Node node = responseNodes.item(i);
            if (!(node instanceof Element responseElement)) {
                continue;
            }
            final String href = firstDirectChildText(responseElement, "href");
            if (href == null || href.isBlank()) {
                continue;
            }
            final Element okProp = findOkPropElement(responseElement);
            if (okProp != null && isCollectionResource(okProp)) {
                continue;
            }
            final String fileName = extractSafeDirectChildFileName(href, normalizedCollectionPath);
            if (fileName == null) {
                continue;
            }
            final long sizeBytes = okProp == null ? -1L : parseContentLength(okProp);
            final Optional<Instant> lastModified = okProp == null ? Optional.empty() : parseLastModified(okProp);
            entries.add(new RemoteBackupEntry(fileName, sizeBytes, lastModified));
        }
        entries.sort(RemoteBackupEntry.NEWEST_FIRST);
        return List.copyOf(entries);
    }

    private static Document parseXmlSecurely(final byte[] xmlBytes) {
        try {
            final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            try {
                factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
                factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            } catch (IllegalArgumentException ignored) {
                // Some JAXP implementations reject optional attributes when disallow-doctype-decl is already set.
            }
            final DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(null);
            return builder.parse(new ByteArrayInputStream(xmlBytes));
        } catch (ParserConfigurationException | SAXException | IOException failure) {
            throw new IllegalStateException("webdav propfind invalid xml", failure);
        }
    }

    private static Element findOkPropElement(final Element responseElement) {
        Element fallbackProp = null;
        final NodeList children = responseElement.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            final Node child = children.item(i);
            if (!(child instanceof Element propstat) || !isDavElement(propstat, "propstat")) {
                continue;
            }
            final Element prop = firstDirectChildElement(propstat, "prop");
            if (prop == null) {
                continue;
            }
            final String status = firstDirectChildText(propstat, "status");
            if (status == null || status.isBlank()) {
                if (fallbackProp == null) {
                    fallbackProp = prop;
                }
            } else if (status.contains(" 200 ") || status.endsWith(" 200")) {
                return prop;
            }
        }
        return fallbackProp;
    }

    private static boolean isCollectionResource(final Element propElement) {
        final Element resourceType = firstDirectChildElement(propElement, "resourcetype");
        return resourceType != null && firstDirectChildElement(resourceType, "collection") != null;
    }

    private static long parseContentLength(final Element propElement) {
        final String text = firstDirectChildText(propElement, "getcontentlength");
        if (text == null || text.isBlank()) {
            return -1L;
        }
        try {
            final long parsed = Long.parseLong(text.trim());
            return parsed >= 0L ? parsed : -1L;
        } catch (NumberFormatException ignored) {
            return -1L;
        }
    }

    private static Optional<Instant> parseLastModified(final Element propElement) {
        final String text = firstDirectChildText(propElement, "getlastmodified");
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        final String trimmed = text.trim();
        try {
            return Optional.of(ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant());
        } catch (DateTimeParseException ignored) {
            try {
                return Optional.of(Instant.parse(trimmed));
            } catch (DateTimeParseException ignoredIso) {
                return Optional.empty();
            }
        }
    }

    private static String extractSafeDirectChildFileName(final String href, final String normalizedCollectionPath) {
        final String rawPath = extractRawPath(href);
        if (rawPath == null || rawPath.isEmpty() || rawPath.endsWith("/")) {
            return null;
        }
        final String normalizedItemPath = normalizeCollectionRawPath(rawPath);
        if (normalizedItemPath.equals(normalizedCollectionPath)) {
            return null;
        }
        final int lastSlash = normalizedItemPath.lastIndexOf('/');
        if (lastSlash < 0 || lastSlash == normalizedItemPath.length() - 1) {
            return null;
        }
        final String parentPath = lastSlash == 0 ? "/" : normalizedItemPath.substring(0, lastSlash);
        final String decodedParent = decodePercentUtf8(parentPath);
        final String decodedCollection = decodePercentUtf8(normalizedCollectionPath);
        if (decodedParent == null || !decodedParent.equals(decodedCollection)) {
            return null;
        }
        final String rawSegment = normalizedItemPath.substring(lastSlash + 1);
        final String decoded = decodePercentUtf8(rawSegment);
        if (decoded == null) {
            return null;
        }
        try {
            return WebDavSyncTarget.validateRemoteFileName(decoded);
        } catch (IllegalArgumentException unsafe) {
            return null;
        }
    }

    private static String extractRawPath(final String href) {
        final String trimmed = href.trim();
        try {
            final URI parsed = URI.create(trimmed);
            return parsed.getRawPath();
        } catch (IllegalArgumentException invalidUri) {
            final int query = trimmed.indexOf('?');
            final String noQuery = query >= 0 ? trimmed.substring(0, query) : trimmed;
            final int fragment = noQuery.indexOf('#');
            final String clean = fragment >= 0 ? noQuery.substring(0, fragment) : noQuery;
            return clean.startsWith("/") ? clean : null;
        }
    }

    private static String normalizeCollectionRawPath(final String rawPath) {
        if (rawPath == null || rawPath.isEmpty() || "/".equals(rawPath)) {
            return "/";
        }
        int end = rawPath.length();
        while (end > 1 && rawPath.charAt(end - 1) == '/') {
            end--;
        }
        final String trimmed = rawPath.substring(0, end);
        return trimmed.startsWith("/") ? trimmed : "/" + trimmed;
    }

    /**
     * Decodes RFC 3986 percent-encoded UTF-8 bytes without turning {@code '+'}
     * into space. Returns {@code null} on malformed {@code '%'} escapes.
     */
    private static String decodePercentUtf8(final String encoded) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream(encoded.length());
        for (int i = 0; i < encoded.length(); i++) {
            final char c = encoded.charAt(i);
            if (c == '%') {
                if (i + 2 >= encoded.length()) {
                    return null;
                }
                final int hi = Character.digit(encoded.charAt(i + 1), 16);
                final int lo = Character.digit(encoded.charAt(i + 2), 16);
                if (hi < 0 || lo < 0) {
                    return null;
                }
                out.write((hi << 4) | lo);
                i += 2;
            } else {
                final byte[] bytes = String.valueOf(c).getBytes(StandardCharsets.UTF_8);
                out.write(bytes, 0, bytes.length);
            }
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private static boolean isDavElement(final Element element, final String localName) {
        final String actualLocal = element.getLocalName() != null ? element.getLocalName() : element.getNodeName();
        if (!localName.equals(actualLocal)) {
            return false;
        }
        final String ns = element.getNamespaceURI();
        return ns == null || DAV_NAMESPACE.equals(ns);
    }

    private static Element firstDirectChildElement(final Element parent, final String localName) {
        final NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            final Node child = children.item(i);
            if (child instanceof Element element && isDavElement(element, localName)) {
                return element;
            }
        }
        return null;
    }

    private static String firstDirectChildText(final Element parent, final String localName) {
        final Element child = firstDirectChildElement(parent, localName);
        return child == null ? null : child.getTextContent();
    }
}
