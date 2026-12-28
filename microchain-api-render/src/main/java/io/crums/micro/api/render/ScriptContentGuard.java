/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.api.render;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keeps a rendered receipt from ever executing client-side script -- a
 * receipt rendering has no legitimate use for one. Two different
 * mechanisms, for two different targets:
 * <ul>
 * <li>{@link #validateSource} -- rejects a template author's own literal
 *     {@code <script>}/event-handler/{@code javascript:} markup at
 *     publish time, same spirit as {@link TemplateShapeGuard}: this is
 *     the template's own authored text, not data, so there's no
 *     legitimate reason for it to ever match, and no cost to rejecting
 *     it outright.</li>
 * <li>{@link #injectNoScriptPolicy} -- rather than pattern-matching the
 *     *rendered* output the same way (which a submitted receipt's own,
 *     entirely legitimate data could trip -- a customer note that simply
 *     contains the text "&lt;script&gt;" is not an attack), this embeds
 *     a {@code Content-Security-Policy} directive that makes script
 *     execution structurally impossible for whatever renders the result,
 *     regardless of what text appears anywhere in it. Closes the same
 *     gap {@code validateSource} can't (a script spelled out one Qute
 *     expression at a time, driven by the specific receipt being
 *     rendered) without that gap's own false-positive risk, since
 *     nothing needs to look at the text at all to make it inert.</li>
 * </ul>
 */
public final class ScriptContentGuard {

  private final static Pattern SCRIPT_TAG = Pattern.compile("<\\s*script\\b", Pattern.CASE_INSENSITIVE);
  private final static Pattern EVENT_HANDLER_ATTR =
      Pattern.compile("\\bon[a-z]+\\s*=", Pattern.CASE_INSENSITIVE);
  private final static Pattern JAVASCRIPT_URI = Pattern.compile("javascript:", Pattern.CASE_INSENSITIVE);

  private final static Pattern HEAD_OPEN = Pattern.compile("<head\\b[^>]*>", Pattern.CASE_INSENSITIVE);
  private final static Pattern HTML_OPEN = Pattern.compile("<html\\b[^>]*>", Pattern.CASE_INSENSITIVE);

  /** Self-closed: {@code openhtmltopdf}'s PDF pipeline parses this content through a strict XML parser. */
  private final static String NO_SCRIPT_META =
      "<meta http-equiv=\"Content-Security-Policy\" content=\"script-src 'none'\" />";

  private ScriptContentGuard() {
  }

  /** @throws IllegalArgumentException if {@code templateContent} contains any disallowed construct */
  public static void validateSource(String templateContent) {
    String found = firstMatch(templateContent);
    if (found != null)
      throw new IllegalArgumentException(
          "template source must not contain client-side script -- found: '" + found + "'");
  }

  /**
   * Returns {@code html} with a {@code script-src 'none'} CSP directive
   * inserted as the first element of its {@code <head>} -- synthesizing
   * one if it has none, since a receipt template is free-form Qute
   * content with no guarantee of a full document shape (confirmed to
   * actually happen in practice, not just a hypothetical -- see {@code
   * ReceiptHtmlCodec}'s own javadoc on the same point). Three cases,
   * in order:
   * <ol>
   * <li>a {@code <head>} already exists -- insert right after its own
   *     opening tag;</li>
   * <li>no {@code <head>}, but an {@code <html>} does exist (this
   *     project's own typical shape: a real wrapper, no explicit head)
   *     -- insert a synthesized {@code <head>...</head>} right after
   *     {@code <html>}'s own opening tag, so the result still has
   *     exactly one root element;</li>
   * <li>neither exists -- wrap the whole thing in a synthesized {@code
   *     <html>}, for the same reason: two top-level siblings (a bare
   *     {@code <head>...</head><body>...</body>}, say) is not
   *     well-formed XML even though browsers tolerate it, and {@code
   *     openhtmltopdf}'s PDF pipeline parses this content through a
   *     strict XML parser that doesn't (confirmed by hitting it
   *     directly -- see {@code RenderingBuilderTest}).</li>
   * </ol>
   *
   * <p>Meant to be applied before any other embedding step (e.g. {@code
   * ReceiptHtmlCodec#embed}) that itself falls back to a shared anchor
   * when {@code html} has no real {@code <head>} -- calling this first
   * means that fallback no longer has to trigger, since a real one now
   * exists either way.</p>
   */
  public static String injectNoScriptPolicy(String html) {
    Matcher headMatch = HEAD_OPEN.matcher(html);
    if (headMatch.find())
      return html.substring(0, headMatch.end()) + NO_SCRIPT_META + html.substring(headMatch.end());

    Matcher htmlMatch = HTML_OPEN.matcher(html);
    if (htmlMatch.find())
      return html.substring(0, htmlMatch.end()) +
          "<head>" + NO_SCRIPT_META + "</head>" + html.substring(htmlMatch.end());

    return "<html><head>" + NO_SCRIPT_META + "</head>" + html + "</html>";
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
