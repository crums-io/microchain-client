/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.api.receipt;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import io.crums.micro.api.receipt.RowRelation.BindOp;
import io.crums.micro.api.receipt.RowRelation.CellRef;
import io.crums.micro.api.receipt.RowRelation.RowNoRef;
import io.crums.sldg.src.SourceRow;
import io.crums.sldg.src.SourceRowBuilder;

/**
 * Tests {@link ShapeVerification#verify2(Receipt, ReceiptShape)}: the happy
 * path, relation violations, primary-chain presence/row-count checks,
 * uncovered chains, and the redaction-hardening rule end to end.
 */
public class ShapeVerificationTest {

  private static final URI ORDERS = URI.create("https://micro.crums.io/bikeshop/orders");
  private static final URI ITEMS  = URI.create("https://micro.crums.io/bikeshop/order_items");

  private final SourceRowBuilder builder = new SourceRowBuilder();

  private ChainReceipt chainOf(URI chainUri, SourceRow... rows) {
    return new ChainReceipt(chainUri, List.of(rows), Optional.empty());
  }


  // -- happy path ---------------------------------------------------------------

  @Test
  public void testHappyPath_noViolations() {
    SourceRow order = builder.buildRow(1L, "order-1");
    SourceRow item = builder.buildRow(7L, 1L); // item's cell0 == order's row no.

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ, new RowNoRef(ORDERS))));
    Receipt receipt = new Receipt(List.of(chainOf(ORDERS, order), chainOf(ITEMS, item)));

    ShapeVerification v = ShapeVerification.verify2(receipt, shape);
    assertTrue(v.unmatchedRowNos().isEmpty());
    assertFalse(v.hasViolations());
  }

  @Test
  public void testViolation_wrongReferenceValue() {
    SourceRow order = builder.buildRow(1L, "order-1");
    SourceRow item = builder.buildRow(7L, 5L); // wrong -- should be 1

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ, new RowNoRef(ORDERS))));
    Receipt receipt = new Receipt(List.of(chainOf(ORDERS, order), chainOf(ITEMS, item)));

    ShapeVerification v = ShapeVerification.verify2(receipt, shape);
    assertTrue(v.hasViolations());
    assertEquals(List.of(7L), v.unmatchedRowNos().get(ITEMS));
    assertEquals(List.of(item), v.violatingRows(ITEMS));
  }

  @Test
  public void testMultipleItemRows_onlyBadOneFlagged() {
    SourceRow order = builder.buildRow(1L, "order-1");
    SourceRow goodItem = builder.buildRow(7L, 1L);
    SourceRow badItem = builder.buildRow(8L, 2L);

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ, new RowNoRef(ORDERS))));
    Receipt receipt = new Receipt(List.of(
        chainOf(ORDERS, order), chainOf(ITEMS, goodItem, badItem)));

    ShapeVerification v = ShapeVerification.verify2(receipt, shape);
    assertEquals(List.of(8L), v.unmatchedRowNos().get(ITEMS));
  }


  // -- primary chain presence / row count ----------------------------------------

  @Test
  public void testMissingPrimaryChain_itsDependentsFlagged() {
    SourceRow item = builder.buildRow(7L, 1L);
    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ, new RowNoRef(ORDERS))));
    // ORDERS never shows up in the receipt at all
    Receipt receipt = new Receipt(List.of(chainOf(ITEMS, item)));

    ShapeVerification v = ShapeVerification.verify2(receipt, shape);
    assertTrue(v.hasViolations());
    assertEquals(List.of(7L), v.unmatchedRowNos().get(ITEMS));
  }

  @Test
  public void testPrimaryChain_wrongRowCount_wholeReceiptInvalid() {
    SourceRow order1 = builder.buildRow(1L, "order-1");
    SourceRow order2 = builder.buildRow(2L, "order-2");
    SourceRow item = builder.buildRow(7L, 1L);

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ, new RowNoRef(ORDERS))));
    // shape defaults ORDERS to exactly 1 row; receipt supplies 2
    Receipt receipt = new Receipt(List.of(
        chainOf(ORDERS, order1, order2), chainOf(ITEMS, item)));

    ShapeVerification v = ShapeVerification.verify2(receipt, shape);
    assertTrue(v.hasViolations());
    assertTrue(v.unmatchedRowNos().containsKey(ORDERS));
    assertTrue(v.unmatchedRowNos().containsKey(ITEMS));
  }


  // -- uncovered chains ------------------------------------------------------------

  @Test
  public void testUncoveredChain_allItsRowsFlagged() {
    SourceRow order = builder.buildRow(1L, "order-1");
    SourceRow item = builder.buildRow(7L, 1L);
    URI unrelated = URI.create("https://micro.crums.io/bikeshop/unrelated");
    SourceRow stray = builder.buildRow(3L, "stray");

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ, new RowNoRef(ORDERS))));
    Receipt receipt = new Receipt(List.of(
        chainOf(ORDERS, order), chainOf(ITEMS, item), chainOf(unrelated, stray)));

    ShapeVerification v = ShapeVerification.verify2(receipt, shape);
    assertEquals(List.of(3L), v.unmatchedRowNos().get(unrelated));
    // the correctly-related ITEMS row is untouched
    assertNull(v.unmatchedRowNos().get(ITEMS));
  }


  // -- redaction hardening (CellRef, so both sides can actually be redacted) ------

  @Test
  public void testOneSideRedacted_relationshipCell_stillVerifiesIfValueMatches() {
    SourceRow order = builder.buildRow(1L, "order-1", "warehouse-9");
    SourceRow item = builder.buildRow(7L, "warehouse-9");

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ, new CellRef(ORDERS, 1))));

    // only the ITEMS side is redacted -- Cell#equalValue's hash fallback can
    // still confirm the match without revealing the value, since ORDERS'
    // side remains revealed as the anchor to hash-compare against.
    SourceRow redactedItem = item.redact(0);
    Receipt receipt = new Receipt(List.of(chainOf(ORDERS, order), chainOf(ITEMS, redactedItem)));

    ShapeVerification v = ShapeVerification.verify2(receipt, shape);
    assertFalse(v.hasViolations());
  }

  @Test
  public void testBothSidesRedacted_relationshipCell_countsAsViolation() {
    SourceRow order = builder.buildRow(1L, "order-1", "warehouse-9");
    SourceRow item = builder.buildRow(7L, "warehouse-9");

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ, new CellRef(ORDERS, 1))));

    // redact the relationship cell on BOTH sides -- even though the hidden
    // values genuinely agree, this is hardened to a violation rather than
    // silently verified: see RowRelation.BindOp#eval's javadoc for why
    // (it's the attack this closes -- stitching unrelated receipts together
    // by redacting away the one cell that would disprove the relation).
    SourceRow redactedOrder = order.redact(1);
    SourceRow redactedItem = item.redact(0);
    Receipt receipt = new Receipt(List.of(
        chainOf(ORDERS, redactedOrder), chainOf(ITEMS, redactedItem)));

    ShapeVerification v = ShapeVerification.verify2(receipt, shape);
    assertTrue(v.hasViolations());
    assertEquals(List.of(7L), v.unmatchedRowNos().get(ITEMS));
  }


  // -- CellRef arg ----------------------------------------------------------------

  @Test
  public void testCellRefArg_matchesReferencedColumn() {
    SourceRow order = builder.buildRow(1L, "order-1", "warehouse-9");
    SourceRow item = builder.buildRow(7L, "warehouse-9"); // matches order's cell[1]

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ, new CellRef(ORDERS, 1))));
    Receipt receipt = new Receipt(List.of(chainOf(ORDERS, order), chainOf(ITEMS, item)));

    ShapeVerification v = ShapeVerification.verify2(receipt, shape);
    assertFalse(v.hasViolations());
  }
}
