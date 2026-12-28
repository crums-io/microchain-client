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
  public void testOrdinaryMarkup_passesBothChecks() {
    assertDoesNotThrow(() -> ScriptContentGuard.validateSource(ORDINARY_HTML));
    assertDoesNotThrow(() -> ScriptContentGuard.validateOutput(ORDINARY_HTML));
  }

  @Test
  public void testScriptTag_rejectedBySourceCheck() {
    assertThrows(IllegalArgumentException.class,
        () -> ScriptContentGuard.validateSource("<script>alert(1)</script>"));
  }

  @Test
  public void testScriptTag_rejectedByOutputCheck() {
    assertThrows(ScriptContentException.class,
        () -> ScriptContentGuard.validateOutput("<script>alert(1)</script>"));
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

  @Test
  public void testScriptContentException_messageNamesTheMatch() {
    ScriptContentException e = assertThrows(ScriptContentException.class,
        () -> ScriptContentGuard.validateOutput("<a href=\"javascript:alert(1)\">x</a>"));
    assertTrue(e.getMessage().contains("javascript:"));
  }
}
