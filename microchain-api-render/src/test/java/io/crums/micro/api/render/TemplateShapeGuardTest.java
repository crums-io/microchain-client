/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.api.render;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import io.quarkus.qute.Engine;
import io.quarkus.qute.Template;

public class TemplateShapeGuardTest {

  @Test
  public void testOrdinaryTemplate_passes() {
    assertDoesNotThrow(() -> TemplateShapeGuard.validate(
        "{#for row in rows}{#for cell in row.cells}{cell.display}{/for}{/for}"));
  }

  @Test
  public void testLiteralRangeWithinLimit_passes() {
    assertDoesNotThrow(() -> TemplateShapeGuard.validate("{#for i in 1..12}{i}{/for}"));
  }

  @Test
  public void testOversizedLiteralRange_rejected() {
    assertThrows(IllegalArgumentException.class,
        () -> TemplateShapeGuard.validate("{#for i in 1..2000000000}{/for}"));
  }

  @Test
  public void testOversizedLiteralRange_withInternalWhitespace_stillRejected() {
    // Qute's own parser tokenizes this differently from the no-space form
    // (verified against qute-core 3.40.1) -- confirms the textual check
    // isn't fooled by the one spacing variant that defeats a naive,
    // single-parameter AST lookup.
    assertThrows(IllegalArgumentException.class,
        () -> TemplateShapeGuard.validate("{#for i in 1 .. 2000000000}{/for}"));
  }

  @Test
  public void testWhitespaceVariant_isNotActuallyABoundedRange_viaRealQute() {
    // Pins down the real Qute behavior the comment above (and that test)
    // rely on, rather than leaving it as a one-off manual check: "N .. M"
    // with internal whitespace is NOT recognized as a range at all --
    // Qute's parser splits it into separate positional parameters, and
    // LoopSectionHelper falls back to its documented "iterate N times"
    // behavior using only the FIRST token, silently ignoring the rest. So
    // {#for i in 3 .. 999999999} iterates exactly 3 times (i = 1, 2, 3),
    // not a bounded 3..999999999 range and nowhere near 999999999
    // iterations -- still dangerous on a huge first number alone, which is
    // exactly why the guard's regex must catch this spacing variant too,
    // regardless of what the second number is. Verified against qute-core
    // 3.40.1; a future Qute upgrade that changes this tokenization would
    // fail this test, not just silently outdate a comment.
    Engine engine = Engine.builder().addDefaults().build();
    Template t = engine.parse("{#for i in 3 .. 999999999}{i}{/for}");
    assertEquals("123", t.instance().render());
  }

  @Test
  public void testContiguousRangeSyntax_notRecognizedByQuteEither_hardFailsInstead() {
    // The no-space form isn't a working range either, in this qute-core
    // version -- it isn't special-cased by LoopSectionHelper or the
    // generic expression parser, so it errors out at render time rather
    // than looping at all. Confirms the guard's rejection of this form is
    // precautionary (textual, not behavior-driven: see the class javadoc),
    // not papering over an exploit this version can actually execute.
    Engine engine = Engine.builder().addDefaults().build();
    Template t = engine.parse("{#for i in 1..999999999}{i}{/for}");
    assertThrows(RuntimeException.class, () -> t.instance().render());
  }

  @Test
  public void testRangeEndpointTooLargeToParse_rejected() {
    assertThrows(IllegalArgumentException.class,
        () -> TemplateShapeGuard.validate("{#for i in 1..99999999999999999999}{/for}"));
  }

  @Test
  public void testExcessiveLoopNesting_rejected() {
    String templateContent = "{#for a in rows}{#for b in rows}{#for c in rows}" +
        "{#for d in rows}{#for e in rows}{#for f in rows}{#for g in rows}" +
        "{/for}{/for}{/for}{/for}{/for}{/for}{/for}";
    assertThrows(IllegalArgumentException.class, () -> TemplateShapeGuard.validate(templateContent));
  }

  @Test
  public void testTwoLevelNesting_withinDefaultLimit_passes() {
    assertDoesNotThrow(() -> TemplateShapeGuard.validate(
        "{#for row in rows}{#for cell in row.cells}{cell}{/for}{/for}"));
  }
}
