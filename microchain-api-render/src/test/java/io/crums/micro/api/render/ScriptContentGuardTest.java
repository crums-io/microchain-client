/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.api.render;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

public class ScriptContentGuardTest {

  private static final String ORDINARY_HTML =
      "<html><body><h1>Order #1</h1><table border=\"1\"><tr><td>1</td></tr></table></body></html>";

  @Test
  public void testOrdinaryMarkup_passesSourceCheck() {
    assertDoesNotThrow(() -> ScriptContentGuard.validateSource(ORDINARY_HTML));
  }

  @Test
  public void testScriptTag_rejectedBySourceCheck() {
    assertThrows(IllegalArgumentException.class,
        () -> ScriptContentGuard.validateSource("<script>alert(1)</script>"));
  }

  @Test
  public void testMixedCaseScriptTag_stillRejected() {
    assertThrows(IllegalArgumentException.class,
        () -> ScriptContentGuard.validateSource("<ScRiPt>alert(1)</ScRiPt>"));
  }

  @Test
  public void testEventHandlerAttribute_rejected() {
    assertThrows(IllegalArgumentException.class,
        () -> ScriptContentGuard.validateSource("<img src=\"x\" onerror=\"alert(1)\">"));
  }

  @Test
  public void testJavascriptUri_rejected() {
    assertThrows(IllegalArgumentException.class,
        () -> ScriptContentGuard.validateSource("<a href=\"javascript:alert(1)\">x</a>"));
  }

  // -- injectNoScriptPolicy -------------------------------------------------

  @Test
  public void testInjectNoScriptPolicy_realHead_insertedAsFirstHeadChild() {
    String html = "<html><head><title>Order</title></head><body>hi</body></html>";
    String result = ScriptContentGuard.injectNoScriptPolicy(html);
    int headOpenEnd = result.indexOf("<head>") + "<head>".length();
    assertTrue(result.startsWith(
        "<meta http-equiv=\"Content-Security-Policy\" content=\"script-src 'none'\" />",
        headOpenEnd));
    assertTrue(result.contains("<title>Order</title>"));
  }

  @Test
  public void testInjectNoScriptPolicy_headWithAttributes_stillMatched() {
    String html = "<html><head lang=\"en\"><title>Order</title></head><body>hi</body></html>";
    String result = ScriptContentGuard.injectNoScriptPolicy(html);
    int headOpenEnd = result.indexOf("<head lang=\"en\">") + "<head lang=\"en\">".length();
    assertTrue(result.startsWith(
        "<meta http-equiv=\"Content-Security-Policy\" content=\"script-src 'none'\" />",
        headOpenEnd));
  }

  @Test
  public void testInjectNoScriptPolicy_noHead_htmlExists_headInsertedInsideIt() {
    // Confirmed real shape of this project's own receipt templates --
    // see ReceiptHtmlCodec's own javadoc on the same point.
    String html = "<html><body><h1>Order #1</h1></body></html>";
    String result = ScriptContentGuard.injectNoScriptPolicy(html);
    assertEquals(
        "<html><head><meta http-equiv=\"Content-Security-Policy\" content=\"script-src 'none'\" /></head>" +
        "<body><h1>Order #1</h1></body></html>",
        result);
  }

  @Test
  public void testInjectNoScriptPolicy_noHeadNoHtmlEither_wrapsInSynthesizedHtml() {
    // A template need not even declare <html> -- but the result must
    // still have exactly one root element (not two top-level siblings,
    // a bare <head>...</head><body>...</body>), or openhtmltopdf's
    // strict XML pipeline rejects it -- see RenderingBuilderTest.
    String html = "<body><h1>Order #1</h1></body>";
    String result = ScriptContentGuard.injectNoScriptPolicy(html);
    assertEquals(
        "<html><head><meta http-equiv=\"Content-Security-Policy\" content=\"script-src 'none'\" /></head>" +
        html + "</html>",
        result);
  }

  @Test
  public void testInjectNoScriptPolicy_selfClosedMetaTag_wellFormedXml() {
    // openhtmltopdf's PDF pipeline parses this content through a strict
    // XML parser -- an unclosed void element breaks it (see
    // ReceiptHtmlCodec's own javadoc on the same constraint).
    String result = ScriptContentGuard.injectNoScriptPolicy("<p>hi</p>");
    assertTrue(result.contains("'none'\" />"));
  }
}
