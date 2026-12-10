package org.example.aispingboot.service;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.safety.Safelist;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class HtmlSanitizerService {
    private static final Set<String> ALLOWED_STYLE_PROPERTIES = Set.of(
            "color", "background-color", "font-size", "font-family",
            "text-decoration", "text-align", "line-height"
    );

    private static final Pattern COLOR_VALUE = Pattern.compile(
            "(?i)^(#[0-9a-f]{3,8}|rgba?\\([0-9.,%\\s]+\\)|[a-z]+)$"
    );
    private static final Pattern SIZE_VALUE = Pattern.compile("^[0-9.]+(px|em|rem|%)$");
    private static final Pattern FONT_VALUE = Pattern.compile("^[\\p{L}0-9 ,'\"_-]+$");
    private static final Pattern LINE_HEIGHT_VALUE = Pattern.compile("^[0-9.]+(px|em|rem|%)?$");

    private final Safelist safelist = Safelist.none()
            .addTags(
                    "p", "br", "strong", "b", "em", "i", "u", "s", "strike",
                    "sub", "sup", "ul", "ol", "li", "blockquote",
                    "h1", "h2", "h3", "h4", "h5", "h6", "a", "span"
            )
            .addAttributes("a", "href", "title", "target")
            .addAttributes("span", "style")
            .addAttributes("p", "style")
            .addAttributes("h1", "style")
            .addAttributes("h2", "style")
            .addAttributes("h3", "style")
            .addAttributes("h4", "style")
            .addAttributes("h5", "style")
            .addAttributes("h6", "style")
            .addProtocols("a", "href", "http", "https", "mailto")
            .addEnforcedAttribute("a", "rel", "noopener noreferrer");

    public String sanitize(String html) {
        if (!StringUtils.hasText(html)) {
            return "";
        }

        Document.OutputSettings outputSettings = new Document.OutputSettings().prettyPrint(false);
        String cleaned = Jsoup.clean(html, "", safelist, outputSettings);
        Document document = Jsoup.parseBodyFragment(cleaned);
        document.outputSettings().prettyPrint(false);

        for (Element element : document.select("[style]")) {
            String safeStyle = sanitizeStyle(element.attr("style"));
            if (safeStyle.isEmpty()) {
                element.removeAttr("style");
            } else {
                element.attr("style", safeStyle);
            }
        }

        for (Element link : document.select("a[target]")) {
            if (!"_blank".equals(link.attr("target"))) {
                link.removeAttr("target");
            }
        }
        return document.body().html();
    }

    public boolean hasTextContent(String html) {
        return StringUtils.hasText(Jsoup.parseBodyFragment(html).text());
    }

    private String sanitizeStyle(String style) {
        List<String> declarations = new ArrayList<>();
        for (String declaration : style.split(";")) {
            int separator = declaration.indexOf(':');
            if (separator <= 0) {
                continue;
            }
            String property = declaration.substring(0, separator).trim().toLowerCase(Locale.ROOT);
            String value = declaration.substring(separator + 1).trim();
            if (!ALLOWED_STYLE_PROPERTIES.contains(property) || !isSafeStyleValue(property, value)) {
                continue;
            }
            declarations.add(property + ": " + value);
        }
        return String.join("; ", declarations);
    }

    private boolean isSafeStyleValue(String property, String value) {
        String lowerValue = value.toLowerCase(Locale.ROOT);
        if (lowerValue.contains("url(") || lowerValue.contains("expression")
                || lowerValue.contains("javascript:") || lowerValue.contains("@import")
                || lowerValue.contains("<") || lowerValue.contains(">")) {
            return false;
        }
        return switch (property) {
            case "color", "background-color" -> COLOR_VALUE.matcher(value).matches();
            case "font-size" -> SIZE_VALUE.matcher(value).matches();
            case "font-family" -> FONT_VALUE.matcher(value).matches();
            case "text-decoration" -> Set.of("none", "underline", "line-through").contains(lowerValue);
            case "text-align" -> Set.of("left", "center", "right", "justify").contains(lowerValue);
            case "line-height" -> LINE_HEIGHT_VALUE.matcher(value).matches();
            default -> false;
        };
    }
}
