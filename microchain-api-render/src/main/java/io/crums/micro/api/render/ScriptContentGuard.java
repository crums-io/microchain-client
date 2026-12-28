/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.api.render;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rejects template source, or rendered output, that could execute
 * client-side script -- a receipt rendering has no legitimate use for
 * one. Checked at two separate points, for two separate reasons:
 * <ul>
 * <li>{@link #validateSource} -- the template's own literal markup, at
 *     publish time, same spirit as {@link TemplateShapeGuard}: catches a
 *     template author's own {@code <script>}/event-handler/{@code
 *     javascript:} markup, independent of whatever {@code Receipt} it's
 *     later rendered against.</li>
 * <li>{@link #validateOutput} -- the actual rendered HTML, checked on
 *     every render rather than only a publish-time test-render: a Qute
 *     expression can construct the text {@code "<script>"} one piece at
 *     a time, driven by submitted receipt data the one-shot publish-time
 *     test receipt never exercised, so the literal source alone can't
 *     close this gap -- only the realized output, checked every time,
 *     does.</li>
 * </ul>
 *
 * <p>Deliberately textual, same tradeoff {@link TemplateShapeGuard}
 * documents for its own checks: a false positive here is merely an
 * annoying rejection of an unusual template or receipt; a false negative
 * is the one outcome this class must never produce.</p>
 */
public final class ScriptContentGuard {

  private final static Pattern SCRIPT_TAG = Pattern.compile("<\\s*script\\b", Pattern.CASE_INSENSITIVE);
  private final static Pattern EVENT_HANDLER_ATTR =
      Pattern.compile("\\bon[a-z]+\\s*=", Pattern.CASE_INSENSITIVE);
  private final static Pattern JAVASCRIPT_URI = Pattern.compile("javascript:", Pattern.CASE_INSENSITIVE);

  private ScriptContentGuard() {
  }

  /** @throws IllegalArgumentException if {@code templateContent} contains any disallowed construct */
  public static void validateSource(String templateContent) {
    String found = firstMatch(templateContent);
    if (found != null)
      throw new IllegalArgumentException(
          "template source must not contain client-side script -- found: '" + found + "'");
  }

  /** @throws ScriptContentException if {@code renderedHtml} contains any disallowed construct */
  public static void validateOutput(String renderedHtml) {
    String found = firstMatch(renderedHtml);
    if (found != null)
      throw new ScriptContentException(found);
  }

  private static String firstMatch(String text) {
    Matcher m = SCRIPT_TAG.matcher(text);
    if (m.find())
      return m.group();
    m = EVENT_HANDLER_ATTR.matcher(text);
    if (m.find())
      return m.group();
    m = JAVASCRIPT_URI.matcher(text);
    if (m.find())
      return m.group();
    return null;
  }
}
