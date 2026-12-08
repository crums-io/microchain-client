/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.api.receipt;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.net.URI;
import java.util.List;
import java.util.NoSuchElementException;

import org.junit.jupiter.api.Test;

import io.crums.micro.api.receipt.RowRelation.BindOp;
import io.crums.micro.api.receipt.RowRelation.CellOrRowNo;
import io.crums.micro.api.receipt.RowRelation.CellRef;
import io.crums.micro.api.receipt.RowRelation.RowNoRef;
import io.crums.sldg.src.Cell;
import io.crums.sldg.src.DataType;
import io.crums.sldg.src.SourceRow;
import io.crums.sldg.src.SourceRowBuilder;
import io.crums.testing.SelfAwareTestCase;
import io.crums.util.json.JsonPrinter;
import io.crums.util.json.simple.JSONObject;

/**
 * Tests {@link RowRelation.BindOp}'s eval semantics (including the
 * redaction-hardening rule), {@link RowRelation.CellOrRowNo}'s equals/
 * hashCode, and {@link RowRelation}'s JSON round-trip.
 */
public class RowRelationTest extends SelfAwareTestCase {

  private final static URI ORDERS = URI.create("https://micro.crums.io/bikeshop/orders");
  private final static URI ITEMS  = URI.create("https://micro.crums.io/bikeshop/order_items");

  private final SourceRowBuilder builder = new SourceRowBuilder();

  private Cell cellAt(SourceRow row, int index) {
    return row.cells().get(index);
  }


  // -- BindOp.EQ ---------------------------------------------------------------

  @Test
  public void testEq_equalValues_holds() {
    SourceRow a = builder.buildRow(1L, "order-1", 42L);
    SourceRow b = builder.buildRow(7L, 42L); // same value, different column
    assertTrue(BindOp.EQ.eval(new CellOrRowNo(cellAt(a, 1)), new CellOrRowNo(cellAt(b, 0))));
  }

  @Test
  public void testEq_unequalValues_fails() {
    SourceRow a = builder.buildRow(1L, 42L);
    SourceRow b = builder.buildRow(7L, 43L);
    assertFalse(BindOp.EQ.eval(new CellOrRowNo(cellAt(a, 0)), new CellOrRowNo(cellAt(b, 0))));
  }

  @Test
  public void testEq_numericCoercion_longVsBigDecimal_holds() {
    SourceRow a = builder.buildRow(1L, 5L);
    SourceRow b = builder.buildRow(7L, BigDecimal.valueOf(5.00));
    assertTrue(BindOp.EQ.eval(new CellOrRowNo(cellAt(a, 0)), new CellOrRowNo(cellAt(b, 0))));
  }

  @Test
  public void testEq_rowNoRef_matches() {
    SourceRow a = builder.buildRow(1L, 7L); // cell literally holds the value 7
    assertTrue(BindOp.EQ.eval(new CellOrRowNo(cellAt(a, 0)), new CellOrRowNo(7L)));
    assertFalse(BindOp.EQ.eval(new CellOrRowNo(cellAt(a, 0)), new CellOrRowNo(8L)));
  }


  // -- hardening: redaction / NULL -----------------------------------------------

  @Test
  public void testEq_oneSideRedacted_matchingValue_stillHolds() {
    // redacting only ONE side doesn't block verification: Cell#equalValue
    // falls back to a hash comparison, which legitimately proves equality
    // without revealing the value -- the revealed side is a real anchor.
    SourceRow a = builder.buildRow(1L, 42L);
    SourceRow b = builder.buildRow(7L, 42L);
    Cell left = cellAt(a, 0).redact();
    Cell right = cellAt(b, 0);
    assertTrue(BindOp.EQ.eval(new CellOrRowNo(left), new CellOrRowNo(right)));
  }

  @Test
  public void testEq_oneSideRedacted_mismatchedValue_fails() {
    SourceRow a = builder.buildRow(1L, 42L);
    SourceRow b = builder.buildRow(7L, 43L);
    Cell left = cellAt(a, 0).redact();
    Cell right = cellAt(b, 0);
    assertFalse(BindOp.EQ.eval(new CellOrRowNo(left), new CellOrRowNo(right)));
  }

  @Test
  public void testEq_bothSidesRedacted_hardenedToFalse_evenIfValuesWouldMatch() {
    SourceRow a = builder.buildRow(1L, 42L);
    SourceRow b = builder.buildRow(7L, 42L); // same underlying value as a
    Cell left = cellAt(a, 0).redact();
    Cell right = cellAt(b, 0).redact();
    // hashes WOULD agree (identical unsalted value) -- but a doubly-redacted
    // comparison is hardened to false regardless: that's the whole point
    // (it's what stops two unrelated receipts being stitched into a forged
    // one by redacting away the discriminating cell).
    assertFalse(BindOp.EQ.eval(new CellOrRowNo(left), new CellOrRowNo(right)));
  }

  @Test
  public void testEq_nullValue_hardenedToFalse() {
    SourceRow a = builder.buildRow(1L, (Object) null);
    SourceRow b = builder.buildRow(7L, (Object) null);
    assertFalse(BindOp.EQ.eval(new CellOrRowNo(cellAt(a, 0)), new CellOrRowNo(cellAt(b, 0))));
  }


  // -- BindOp.EQ_H ---------------------------------------------------------------

  @Test
  public void testHEq_leftHoldsRightsHash_holds() {
    SourceRow b = builder.buildRow(7L, "secret-value");
    Cell bCell = cellAt(b, 0);
    byte[] hashBytes = new byte[32];
    bCell.hash().duplicate().get(hashBytes);

    SourceRow a = builder.buildRow(1L, List.of(DataType.HASH), List.of(hashBytes));
    assertTrue(BindOp.EQ_H.eval(new CellOrRowNo(cellAt(a, 0)), new CellOrRowNo(bCell)));
  }

  @Test
  public void testHEq_mismatchedHash_fails() {
    SourceRow b = builder.buildRow(7L, "secret-value");
    Cell bCell = cellAt(b, 0);
    byte[] wrongHash = new byte[32]; // all zeros -- not b's real hash

    SourceRow a = builder.buildRow(1L, List.of(DataType.HASH), List.of(wrongHash));
    assertFalse(BindOp.EQ_H.eval(new CellOrRowNo(cellAt(a, 0)), new CellOrRowNo(bCell)));
  }


  // -- BindOp symbol round trip --------------------------------------------------

  @Test
  public void testBindOp_symbolRoundtrip() {
    for (BindOp op : BindOp.values())
      assertSame(op, BindOp.forSymbol(op.symbol()));
  }

  @Test
  public void testBindOp_unknownSymbolThrows() {
    assertThrows(IllegalArgumentException.class, () -> BindOp.forSymbol("<>"));
  }


  // -- CellOrRowNo equals/hashCode -----------------------------------------------

  @Test
  public void testCellOrRowNo_reflexive() {
    CellOrRowNo c = new CellOrRowNo(5L);
    assertEquals(c, c);
  }

  @Test
  public void testCellOrRowNo_sameRowNo_equal() {
    assertEquals(new CellOrRowNo(5L), new CellOrRowNo(5L));
    assertEquals(new CellOrRowNo(5L).hashCode(), new CellOrRowNo(5L).hashCode());
  }

  @Test
  public void testCellOrRowNo_differentRowNo_notEqual() {
    assertNotEquals(new CellOrRowNo(5L), new CellOrRowNo(6L));
  }

  @Test
  public void testCellOrRowNo_equalCellHash_equal() {
    SourceRow a = builder.buildRow(1L, "same");
    SourceRow b = builder.buildRow(2L, "same"); // same value -> same hash (unsalted)
    CellOrRowNo ca = new CellOrRowNo(cellAt(a, 0));
    CellOrRowNo cb = new CellOrRowNo(cellAt(b, 0));
    assertEquals(ca, cb);
    assertEquals(ca.hashCode(), cb.hashCode());
  }

  @Test
  public void testCellOrRowNo_differentCellHash_notEqual() {
    SourceRow a = builder.buildRow(1L, "foo");
    SourceRow b = builder.buildRow(2L, "bar");
    assertNotEquals(new CellOrRowNo(cellAt(a, 0)), new CellOrRowNo(cellAt(b, 0)));
  }

  @Test
  public void testCellOrRowNo_cellBased_neverEqualsRowNoBased() {
    SourceRow a = builder.buildRow(1L, 5L);
    assertNotEquals(new CellOrRowNo(cellAt(a, 0)), new CellOrRowNo(5L));
  }

  @Test
  public void testCellOrRowNo_hasRowNo() {
    assertTrue(new CellOrRowNo(5L).isRowNo());
    SourceRow a = builder.buildRow(1L, 5L);
    assertFalse(new CellOrRowNo(cellAt(a, 0)).isRowNo());
  }

  @Test
  public void testCellOrRowNo_rowNo_throwsWhenCellBased() {
    SourceRow a = builder.buildRow(1L, 5L);
    CellOrRowNo c = new CellOrRowNo(cellAt(a, 0));
    assertThrows(NoSuchElementException.class, c::rowNo);
  }


  // -- JSON round trip -------------------------------------------------------

  private void assertRoundtrip(RowRelation rel) {
    JSONObject jObj = RowRelation.PARSER.toJsonObject(rel);
    RowRelation rel2 = RowRelation.PARSER.toEntity(jObj);
    assertNotSame(rel, rel2);
    assertEquals(rel, rel2);
    assertEquals(rel.hashCode(), rel2.hashCode());
  }

  @Test
  public void testRoundtrip_rowNoRef() {
    assertRoundtrip(new RowRelation(ITEMS, 0, BindOp.EQ, new RowNoRef(ORDERS)));
  }

  @Test
  public void testRoundtrip_cellRef() {
    assertRoundtrip(new RowRelation(ITEMS, 1, BindOp.EQ_H, new CellRef(ORDERS, 2)));
  }


  // -- JSON printouts, for eyeballing the actual wire shape --------------------

  private void printMethod(Object label) {
    System.out.println("%n====%n== %s():%n====%n".formatted(method(label)));
  }

  @Test
  public void printJson_rowNoRef() {
    final Object label = new Object() { };
    printMethod(label);
    RowRelation rel = new RowRelation(ITEMS, 0, BindOp.EQ, new RowNoRef(ORDERS));
    System.out.println("RowRelation (ROW_NO ref):");
    System.out.println(JsonPrinter.toJson(RowRelation.PARSER.toJsonObject(rel)));
  }

  @Test
  public void printJson_cellRef() {
    final Object label = new Object() { };
    printMethod(label);
    RowRelation rel = new RowRelation(ITEMS, 1, BindOp.EQ_H, new CellRef(ORDERS, 2));
    System.out.println("RowRelation (cell ref, EQ_H):");
    System.out.println(JsonPrinter.toJson(RowRelation.PARSER.toJsonObject(rel)));
  }
}
