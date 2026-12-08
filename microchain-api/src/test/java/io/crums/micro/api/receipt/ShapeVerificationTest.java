/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.api.receipt;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import io.crums.micro.api.receipt.RowRelation.BindOp;
import io.crums.micro.api.receipt.RowRelation.CellRef;
import io.crums.micro.api.receipt.RowRelation.RowNoRef;
import io.crums.sldg.Path;
import io.crums.sldg.PathPack;
import io.crums.sldg.SkipLedger;
import io.crums.sldg.SkipLedgers;
import io.crums.sldg.src.SourceRow;
import io.crums.sldg.src.SourceRowBuilder;

/**
 * Tests {@link ShapeVerification#verify(Receipt, ReceiptShape)}: the happy
 * path, relation violations, primary-chain presence/row-count checks,
 * uncovered chains, and the redaction-hardening rule end to end.
 */
public class ShapeVerificationTest {

  private final static URI ORDERS = URI.create("https://micro.crums.io/bikeshop/orders");
  private final static URI ITEMS  = URI.create("https://micro.crums.io/bikeshop/order_items");

  private final SourceRowBuilder builder = new SourceRowBuilder();

  private ChainReceipt chainOf(URI chainUri, SourceRow... rows) {
    return new ChainReceipt(chainUri, List.of(rows), Optional.empty());
  }

  /** Commits {@code row} alone, as a fresh in-memory ledger's first row, and packs its path. */
  private PathPack anchorPack(SourceRow row) {
    SkipLedger ledger = SkipLedgers.inMemoryInstance();
    ledger.commitRows(row.no(), row.hash());
    Path path = ledger.getPath(List.of(row.no()));
    return PathPack.forPath(path);
  }

  private byte[] toBytes(ByteBuffer buf) {
    byte[] bytes = new byte[buf.remaining()];
    buf.duplicate().get(bytes);
    return bytes;
  }


  // -- happy path ---------------------------------------------------------------

  @Test
  public void testHappyPath_noViolations() {
    SourceRow order = builder.buildRow(1L, "order-1");
    SourceRow item = builder.buildRow(7L, 1L); // item's cell0 == order's row no.

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ, new RowNoRef(ORDERS))));
    Receipt receipt = new Receipt(List.of(chainOf(ORDERS, order), chainOf(ITEMS, item)));

    ShapeVerification v = ShapeVerification.verify(receipt, shape);
    assertTrue(v.unmatchedRowNos().isEmpty());
    assertTrue(v.isValid());
  }

  @Test
  public void testViolation_wrongReferenceValue() {
    SourceRow order = builder.buildRow(1L, "order-1");
    SourceRow item = builder.buildRow(7L, 5L); // wrong -- should be 1

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ, new RowNoRef(ORDERS))));
    Receipt receipt = new Receipt(List.of(chainOf(ORDERS, order), chainOf(ITEMS, item)));

    ShapeVerification v = ShapeVerification.verify(receipt, shape);
    assertFalse(v.isValid());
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

    ShapeVerification v = ShapeVerification.verify(receipt, shape);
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

    ShapeVerification v = ShapeVerification.verify(receipt, shape);
    assertFalse(v.isValid());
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

    ShapeVerification v = ShapeVerification.verify(receipt, shape);
    assertFalse(v.isValid());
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

    ShapeVerification v = ShapeVerification.verify(receipt, shape);
    assertEquals(List.of(3L), v.unmatchedRowNos().get(unrelated));
    // the correctly-related ITEMS row is untouched
    assertNull(v.unmatchedRowNos().get(ITEMS));
  }

  @Test
  public void testUncoveredChains_strayChainReported() {
    SourceRow order = builder.buildRow(1L, "order-1");
    SourceRow item = builder.buildRow(7L, 1L);
    URI unrelated = URI.create("https://micro.crums.io/bikeshop/unrelated");
    SourceRow stray = builder.buildRow(3L, "stray");

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ, new RowNoRef(ORDERS))));
    Receipt receipt = new Receipt(List.of(
        chainOf(ORDERS, order), chainOf(ITEMS, item), chainOf(unrelated, stray)));

    ShapeVerification v = ShapeVerification.verify(receipt, shape);
    assertEquals(List.of(unrelated), v.uncoveredChains());
  }

  @Test
  public void testUncoveredChains_multipleStrays_preserveReceiptOrder() {
    SourceRow order = builder.buildRow(1L, "order-1");
    SourceRow item = builder.buildRow(7L, 1L);
    URI strayA = URI.create("https://micro.crums.io/bikeshop/stray-a");
    URI strayB = URI.create("https://micro.crums.io/bikeshop/stray-b");

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ, new RowNoRef(ORDERS))));
    // strayB listed before strayA in the receipt -- confirms uncoveredChains()
    // follows receipt.chains()'s own order, not any chain-URI ordering.
    Receipt receipt = new Receipt(List.of(
        chainOf(ORDERS, order), chainOf(strayB, builder.buildRow(2L, "b")),
        chainOf(ITEMS, item), chainOf(strayA, builder.buildRow(3L, "a"))));

    ShapeVerification v = ShapeVerification.verify(receipt, shape);
    assertEquals(List.of(strayB, strayA), v.uncoveredChains());
  }

  @Test
  public void testUncoveredChains_emptyOnHappyPath() {
    SourceRow order = builder.buildRow(1L, "order-1");
    SourceRow item = builder.buildRow(7L, 1L);

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ, new RowNoRef(ORDERS))));
    Receipt receipt = new Receipt(List.of(chainOf(ORDERS, order), chainOf(ITEMS, item)));

    ShapeVerification v = ShapeVerification.verify(receipt, shape);
    assertTrue(v.isValid());
    assertEquals(List.of(), v.uncoveredChains());
  }

  @Test
  public void testUncoveredChains_emptyDespiteOrdinaryRelationViolation() {
    // unmatchedRowNos() is non-empty here (a value mismatch, not an
    // uncovered chain), which skips uncoveredChains()'s early-return --
    // confirms the loop itself, not just the empty-shortcut, gets this
    // case right: every chain here is covered, so still nothing to report.
    SourceRow order = builder.buildRow(1L, "order-1");
    SourceRow item = builder.buildRow(7L, 5L); // wrong -- should be 1

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ, new RowNoRef(ORDERS))));
    Receipt receipt = new Receipt(List.of(chainOf(ORDERS, order), chainOf(ITEMS, item)));

    ShapeVerification v = ShapeVerification.verify(receipt, shape);
    assertFalse(v.isValid());
    assertEquals(List.of(), v.uncoveredChains());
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

    ShapeVerification v = ShapeVerification.verify(receipt, shape);
    assertTrue(v.isValid());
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

    ShapeVerification v = ShapeVerification.verify(receipt, shape);
    assertFalse(v.isValid());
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

    ShapeVerification v = ShapeVerification.verify(receipt, shape);
    assertTrue(v.isValid());
  }


  // -- arg chain with more than one row (EXISTS match, not "exactly one") ----

  @Test
  public void testMultiRowArgChain_rowNoRef_matchesWhicheverRowAgrees() {
    // A "colors" catalog revealing more than one color (because more than
    // one is actually used across the order) -- BindOp doesn't distinguish
    // a one-to-one join from a many-to-one one, so each item just needs to
    // match SOME row of colors, not "the" single row.
    URI colors = URI.create("https://micro.crums.io/bikeshop/colors");
    SourceRow red = builder.buildRow(5L, "red");
    SourceRow blue = builder.buildRow(9L, "blue");
    SourceRow itemRed = builder.buildRow(7L, 5L);   // color_id -> red's row no.
    SourceRow itemBlue = builder.buildRow(8L, 9L);  // color_id -> blue's row no.

    // colors is a primary chain (referenced via arg, no relation of its
    // own) -- rows=0 (unbounded) lets it reveal more than one row.
    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ, new RowNoRef(colors))),
        Map.of(colors, 0));
    Receipt receipt = new Receipt(List.of(
        chainOf(colors, red, blue), chainOf(ITEMS, itemRed, itemBlue)));

    ShapeVerification v = ShapeVerification.verify(receipt, shape);
    assertTrue(v.isValid());
  }

  @Test
  public void testMultiRowArgChain_rowNoRef_unmatchedRowIsViolation() {
    URI colors = URI.create("https://micro.crums.io/bikeshop/colors");
    SourceRow red = builder.buildRow(5L, "red");
    SourceRow blue = builder.buildRow(9L, "blue");
    SourceRow itemBad = builder.buildRow(7L, 999L); // matches neither

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ, new RowNoRef(colors))),
        Map.of(colors, 0));
    Receipt receipt = new Receipt(List.of(
        chainOf(colors, red, blue), chainOf(ITEMS, itemBad)));

    ShapeVerification v = ShapeVerification.verify(receipt, shape);
    assertFalse(v.isValid());
    assertEquals(List.of(7L), v.unmatchedRowNos().get(ITEMS));
  }

  @Test
  public void testMultiRowArgChain_cellRef_matchesWhicheverRowAgrees() {
    URI colors = URI.create("https://micro.crums.io/bikeshop/colors");
    SourceRow red = builder.buildRow(5L, "red", "#FF0000");
    SourceRow blue = builder.buildRow(9L, "blue", "#0000FF");
    SourceRow itemRed = builder.buildRow(7L, "#FF0000");
    SourceRow itemBlue = builder.buildRow(8L, "#0000FF");

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ, new CellRef(colors, 1))),
        Map.of(colors, 0));
    Receipt receipt = new Receipt(List.of(
        chainOf(colors, red, blue), chainOf(ITEMS, itemRed, itemBlue)));

    ShapeVerification v = ShapeVerification.verify(receipt, shape);
    assertTrue(v.isValid());
  }


  // -- EQ_C: commitment-hash cross-reference ---------------------------------

  @Test
  public void testEqC_matchingCommitmentHash_verifies() {
    SourceRow order = builder.buildRow(1L, "order-1");
    PathPack pack = anchorPack(order);
    ChainReceipt orders = new ChainReceipt(ORDERS, List.of(order), Optional.of(pack));

    byte[] commitHash = toBytes(pack.path().getRowHash(1L));
    SourceRow item = builder.buildRow(7L, commitHash); // guessed as a HASH-type cell

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ_C, new RowNoRef(ORDERS))));
    Receipt receipt = new Receipt(List.of(orders, chainOf(ITEMS, item)));

    ShapeVerification v = ShapeVerification.verify(receipt, shape);
    assertTrue(v.isValid());
  }

  @Test
  public void testEqC_wrongCommitmentHash_violation() {
    SourceRow order = builder.buildRow(1L, "order-1");
    PathPack pack = anchorPack(order);
    ChainReceipt orders = new ChainReceipt(ORDERS, List.of(order), Optional.of(pack));

    byte[] wrongHash = toBytes(pack.path().getRowHash(1L));
    wrongHash[0] ^= 0x1; // no longer the real commitment hash
    SourceRow item = builder.buildRow(7L, wrongHash);

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ_C, new RowNoRef(ORDERS))));
    Receipt receipt = new Receipt(List.of(orders, chainOf(ITEMS, item)));

    ShapeVerification v = ShapeVerification.verify(receipt, shape);
    assertFalse(v.isValid());
    assertEquals(List.of(7L), v.unmatchedRowNos().get(ITEMS));
  }

  @Test
  public void testEqC_unanchoredReferencedChain_violation() {
    // ORDERS carries no commitment path at all -- EQ_C has nothing to
    // compare against, so this counts as a violation, same as any other
    // unresolvable arg (see ShapeVerification's class javadoc).
    SourceRow order = builder.buildRow(1L, "order-1");
    ChainReceipt orders = chainOf(ORDERS, order); // Optional.empty() state

    SourceRow item = builder.buildRow(7L, new byte[32]);

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ_C, new RowNoRef(ORDERS))));
    Receipt receipt = new Receipt(List.of(orders, chainOf(ITEMS, item)));

    ShapeVerification v = ShapeVerification.verify(receipt, shape);
    assertFalse(v.isValid());
  }

  @Test
  public void testEqC_cellRefArg_unresolvable_violation() {
    // EQ_C has no defined meaning for a CellRef (a cell value isn't a row
    // number) -- confirms it's rejected as unresolvable rather than
    // misread as something else.
    SourceRow order = builder.buildRow(1L, "order-1", 42L);
    PathPack pack = anchorPack(order);
    ChainReceipt orders = new ChainReceipt(ORDERS, List.of(order), Optional.of(pack));

    SourceRow item = builder.buildRow(7L, new byte[32]);

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ_C, new CellRef(ORDERS, 1))));
    Receipt receipt = new Receipt(List.of(orders, chainOf(ITEMS, item)));

    ShapeVerification v = ShapeVerification.verify(receipt, shape);
    assertFalse(v.isValid());
  }


  // -- validateWellFormed ------------------------------------------------------

  @Test
  public void testWellFormed_syntheticButConsistentData_passes() {
    // Row numbers need not correspond to any real skipledger -- only that
    // the test receipt is internally consistent, same as verify() itself
    // would require for an ordinary (non-EQ_C) relation.
    SourceRow order = builder.buildRow(999999L, "order-1"); // synthetic row no.
    SourceRow item = builder.buildRow(7L, 999999L); // matches order's row no.

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ, new RowNoRef(ORDERS))));
    Receipt receipt = new Receipt(List.of(chainOf(ORDERS, order), chainOf(ITEMS, item)));

    assertDoesNotThrow(() -> ShapeVerification.validateWellFormed(receipt, shape));
  }

  @Test
  public void testWellFormed_mismatchedOrdinaryValue_throws() {
    // Unlike EQ_C, an ordinary relation's value match is NOT given a pass
    // -- well-formed is verify() in every respect except EQ_C's anchoring.
    SourceRow order = builder.buildRow(1L, "order-1");
    SourceRow item = builder.buildRow(7L, 999L); // does not match order's row no.

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ, new RowNoRef(ORDERS))));
    Receipt receipt = new Receipt(List.of(chainOf(ORDERS, order), chainOf(ITEMS, item)));

    assertThrows(IllegalArgumentException.class,
        () -> ShapeVerification.validateWellFormed(receipt, shape));
  }

  @Test
  public void testWellFormed_eqC_unanchoredAndSyntheticRowNo_passes() {
    // The motivating case: an entirely synthetic, unanchored test receipt
    // (no Path at all, a made-up row number, an arbitrary subject hash
    // value that doesn't need to match anything real) -- verify() would
    // reject this outright, since EQ_C can never resolve without a real
    // commitment path. Well-formed only requires the EQ_C arg to be a
    // RowNoRef naming a chain with at least one row.
    SourceRow order = builder.buildRow(999999L, "order-1"); // synthetic row no.
    ChainReceipt orders = chainOf(ORDERS, order); // unanchored
    SourceRow item = builder.buildRow(7L, new byte[32]); // arbitrary HASH-shaped bytes

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ_C, new RowNoRef(ORDERS))));
    Receipt receipt = new Receipt(List.of(orders, chainOf(ITEMS, item)));

    assertDoesNotThrow(() -> ShapeVerification.validateWellFormed(receipt, shape));
    // confirm verify() itself WOULD reject this, for contrast
    assertFalse(ShapeVerification.verify(receipt, shape).isValid());
  }

  @Test
  public void testWellFormed_missingPrimaryChain_throws() {
    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ, new RowNoRef(ORDERS))));
    Receipt receipt = new Receipt(List.of(chainOf(ITEMS, builder.buildRow(7L, 1L))));

    assertThrows(IllegalArgumentException.class,
        () -> ShapeVerification.validateWellFormed(receipt, shape));
  }

  @Test
  public void testWellFormed_wrongPrimaryRowCount_throws() {
    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ, new RowNoRef(ORDERS))));
    // shape defaults ORDERS to exactly 1 row; receipt supplies 2
    Receipt receipt = new Receipt(List.of(
        chainOf(ORDERS, builder.buildRow(1L, "order-1"), builder.buildRow(2L, "order-2")),
        chainOf(ITEMS, builder.buildRow(7L, 1L))));

    assertThrows(IllegalArgumentException.class,
        () -> ShapeVerification.validateWellFormed(receipt, shape));
  }

  @Test
  public void testWellFormed_eqCWithCellRefArg_throws() {
    // EQ_C's contract requires a RowNoRef, even under the EQ_C tolerance
    // -- a CellRef has no defined meaning for it.
    SourceRow order = builder.buildRow(1L, "order-1", 42L);
    SourceRow item = builder.buildRow(7L, new byte[32]);

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ_C, new CellRef(ORDERS, 1))));
    Receipt receipt = new Receipt(List.of(chainOf(ORDERS, order), chainOf(ITEMS, item)));

    assertThrows(IllegalArgumentException.class,
        () -> ShapeVerification.validateWellFormed(receipt, shape));
  }

  @Test
  public void testWellFormed_multiRowArgChain_consistentData_passes() {
    // The EXISTS-match fix applies here too -- well-formed is verify()
    // with one exception (EQ_C), not a separate algorithm.
    URI colors = URI.create("https://micro.crums.io/bikeshop/colors");
    SourceRow red = builder.buildRow(5L, "red");
    SourceRow blue = builder.buildRow(9L, "blue");
    SourceRow itemRed = builder.buildRow(7L, 5L);
    SourceRow itemBlue = builder.buildRow(8L, 9L);

    ReceiptShape shape = new ReceiptShape(
        List.of(new RowRelation(ITEMS, 0, BindOp.EQ, new RowNoRef(colors))),
        Map.of(colors, 0));
    Receipt receipt = new Receipt(List.of(
        chainOf(colors, red, blue), chainOf(ITEMS, itemRed, itemBlue)));

    assertDoesNotThrow(() -> ShapeVerification.validateWellFormed(receipt, shape));
  }
}
