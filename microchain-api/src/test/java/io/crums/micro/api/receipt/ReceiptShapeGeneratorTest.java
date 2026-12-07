/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.api.receipt;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import io.crums.micro.api.receipt.RowRelation.BindOp;
import io.crums.micro.api.receipt.RowRelation.CellRef;
import io.crums.micro.api.receipt.RowRelation.RowNoRef;

/**
 * Tests {@link ReceiptShapeGenerator#from(List, Map, Map)} (what translates
 * and what's rejected), {@link ReceiptShapeGenerator#columnLabels(String)},
 * and {@link ReceiptShapeGenerator#rowKeyColumn(String)} (the connection-free
 * parsers it relies on).
 */
public class ReceiptShapeGeneratorTest {

  private static final URI ORDERS = URI.create("https://micro.crums.io/bikeshop/orders");
  private static final URI ITEMS  = URI.create("https://micro.crums.io/bikeshop/order_items");
  private static final URI CUSTOMERS = URI.create("https://micro.crums.io/bikeshop/customers");
  private static final URI SHIPMENTS = URI.create("https://micro.crums.io/bikeshop/shipments");

  private LedgerRowSelector driver(String alias, URI chainUri) {
    return new LedgerRowSelector(alias, Optional.empty(), List.of()).withChainUri(chainUri);
  }

  private LedgerRowSelector selector(String alias, URI chainUri, String where, String arg) {
    return new LedgerRowSelector(alias, Optional.of(where), List.of(arg)).withChainUri(chainUri);
  }

  /** @see ReceiptShapeGenerator#from(List, Map, Map) */
  private ReceiptShape from(List<LedgerRowSelector> selectors, Map<URI, List<String>> columnLabelByUri) {
    return ReceiptShapeGenerator.from(selectors, columnLabelByUri, Map.of());
  }


  // -- happy path: the top-level README's bikeshop example --------------------

  @Test
  public void testBikeshopTemplate_producesExpectedShape() {
    List<LedgerRowSelector> selectors = List.of(
        driver("orders", ORDERS),
        selector("order_items", ITEMS, "order_id = ?", "ROW_NO(:orders)"),
        selector("customers", CUSTOMERS, "customer_id = ?", ":orders.customer_id"));

    Map<URI, List<String>> columnLabelByUri = Map.of(
        ORDERS, List.of("order_id", "customer_id", "total"),
        ITEMS, List.of("item_id", "order_id", "qty"),
        CUSTOMERS, List.of("customer_id", "name", "email"));

    ReceiptShape shape = from(selectors, columnLabelByUri);

    assertEquals(1, shape.primaryChains().size());
    assertEquals(ORDERS, shape.primaryChains().get(0).chainUri());
    assertEquals(1, shape.primaryChains().get(0).rows());

    assertEquals(2, shape.relations().size());

    RowRelation itemsRel = relationFor(shape, ITEMS);
    assertEquals(1, itemsRel.cellIndex());  // order_id is index 1 in order_items' columns
    assertEquals(BindOp.EQ, itemsRel.op());
    assertInstanceOf(RowNoRef.class, itemsRel.arg());
    assertEquals(ORDERS, itemsRel.arg().chainUri());

    RowRelation customersRel = relationFor(shape, CUSTOMERS);
    assertEquals(0, customersRel.cellIndex()); // customer_id is index 0 in customers' columns
    assertEquals(BindOp.EQ, customersRel.op());
    assertInstanceOf(CellRef.class, customersRel.arg());
    assertEquals(ORDERS, customersRel.arg().chainUri());
    assertEquals(1, ((CellRef) customersRel.arg()).cellIndex()); // customer_id is index 1 in orders
  }

  @Test
  public void testMultiLevelChain_intermediateNonPrimaryColumnResolves() {
    // orders -> order_items -> shipments (shipments keyed off order_items' own order_id column)
    List<LedgerRowSelector> selectors = List.of(
        driver("orders", ORDERS),
        selector("order_items", ITEMS, "order_id = ?", "ROW_NO(:orders)"),
        selector("shipments", SHIPMENTS, "order_id = ?", ":order_items.order_id"));

    Map<URI, List<String>> columnLabelByUri = Map.of(
        ORDERS, List.of("order_id"),
        ITEMS, List.of("item_id", "order_id"),
        SHIPMENTS, List.of("order_id", "carrier"));

    ReceiptShape shape = from(selectors, columnLabelByUri);

    RowRelation shipRel = relationFor(shape, SHIPMENTS);
    assertEquals(0, shipRel.cellIndex());
    assertInstanceOf(CellRef.class, shipRel.arg());
    assertEquals(ITEMS, shipRel.arg().chainUri());
    assertEquals(1, ((CellRef) shipRel.arg()).cellIndex());
  }

  private RowRelation relationFor(ReceiptShape shape, URI chainUri) {
    return shape.relations().stream()
        .filter(r -> r.chainUri().equals(chainUri))
        .findFirst().orElseThrow();
  }


  // -- rejections: driver-only / empty -----------------------------------------

  @Test
  public void testOnlyDriver_throws() {
    List<LedgerRowSelector> selectors = List.of(driver("orders", ORDERS));
    assertThrows(IllegalArgumentException.class, () -> from(selectors, Map.of()));
  }

  @Test
  public void testEmptySelectors_throws() {
    assertThrows(IllegalArgumentException.class, () -> from(List.of(), Map.of()));
  }


  // -- rejections: unresolved chainUri ------------------------------------------

  @Test
  public void testMissingChainUri_throws() {
    List<LedgerRowSelector> selectors = List.of(
        new LedgerRowSelector("orders", Optional.empty(), List.of()), // never resolved
        selector("order_items", ITEMS, "order_id = ?", "ROW_NO(:orders)"));
    assertThrows(IllegalArgumentException.class,
        () -> from(selectors, Map.of(ITEMS, List.of("order_id"))));
  }


  // -- rejections: where-clause complexity --------------------------------------

  @Test
  public void testCompoundWhere_throws() {
    List<LedgerRowSelector> selectors = List.of(
        driver("orders", ORDERS),
        new LedgerRowSelector("order_items", Optional.of("order_id = ? AND warehouse_id = ?"),
            List.of("ROW_NO(:orders)", "ROW_NO(:orders)")).withChainUri(ITEMS));
    assertThrows(IllegalArgumentException.class,
        () -> from(selectors, Map.of(ITEMS, List.of("order_id"))));
  }

  @Test
  public void testNonEqualityOperator_throws() {
    List<LedgerRowSelector> selectors = List.of(
        driver("orders", ORDERS),
        selector("order_items", ITEMS, "order_id > ?", "ROW_NO(:orders)"));
    assertThrows(IllegalArgumentException.class,
        () -> from(selectors, Map.of(ITEMS, List.of("order_id"))));
  }

  @Test
  public void testTableQualifiedWhereColumn_qualifierStripped() {
    List<LedgerRowSelector> selectors = List.of(
        driver("orders", ORDERS),
        selector("order_items", ITEMS, "t.order_id = ?", "ROW_NO(:orders)"));
    ReceiptShape shape = from(selectors, Map.of(ITEMS, List.of("order_id")));
    assertEquals(0, relationFor(shape, ITEMS).cellIndex());
  }


  // -- rejections: unresolvable alias / column / args expression ---------------

  @Test
  public void testArgReferencesUnknownAlias_throws() {
    List<LedgerRowSelector> selectors = List.of(
        driver("orders", ORDERS),
        selector("order_items", ITEMS, "order_id = ?", "ROW_NO(:nonexistent)"));
    assertThrows(IllegalArgumentException.class,
        () -> from(selectors, Map.of(ITEMS, List.of("order_id"))));
  }

  @Test
  public void testUnrecognizedArgsExpression_throws() {
    List<LedgerRowSelector> selectors = List.of(
        driver("orders", ORDERS),
        selector("order_items", ITEMS, "order_id = ?", "SOMETHING_ELSE(:orders)"));
    assertThrows(IllegalArgumentException.class,
        () -> from(selectors, Map.of(ITEMS, List.of("order_id"))));
  }

  @Test
  public void testMissingColumnLabels_forReferencedChain_throws() {
    List<LedgerRowSelector> selectors = List.of(
        driver("orders", ORDERS),
        selector("order_items", ITEMS, "order_id = ?", "ROW_NO(:orders)"));
    // ITEMS has no entry in columnLabelByUri
    assertThrows(IllegalArgumentException.class, () -> from(selectors, Map.of()));
  }

  @Test
  public void testColumnNotFoundInLabels_throws() {
    List<LedgerRowSelector> selectors = List.of(
        driver("orders", ORDERS),
        selector("order_items", ITEMS, "nonexistent_col = ?", "ROW_NO(:orders)"));
    assertThrows(IllegalArgumentException.class,
        () -> from(selectors, Map.of(ITEMS, List.of("item_id", "order_id"))));
  }


  // -- the row-key-column fallback: a where-column that's really a ROW_NO key --

  @Test
  public void testWhereColumnIsOwnRowKey_producesByRowNoRelation() {
    // bikeshop_customers' by_no_query binds its row number directly off
    // customer_id -- never exposed as a displayed column -- exactly the
    // real-world bug this fallback fixes.
    List<LedgerRowSelector> selectors = List.of(
        driver("orders", ORDERS),
        selector("customers", CUSTOMERS, "customer_id = ?", ":orders.customer_id"));

    Map<URI, List<String>> columnLabelByUri = Map.of(
        ORDERS, List.of("order_id", "customer_id", "total"),
        CUSTOMERS, List.of("first_name", "last_name", "email")); // no customer_id here

    ReceiptShape shape = ReceiptShapeGenerator.from(
        selectors, columnLabelByUri, Map.of(CUSTOMERS, "customer_id"));

    // customers stays the subject (cellIndex -1, byRowNo) -- nothing about
    // which chain is primary changes: orders is still the sole primary.
    assertEquals(1, shape.relations().size());
    RowRelation rel = shape.relations().get(0);
    assertEquals(CUSTOMERS, rel.chainUri());
    assertTrue(rel.byRowNo());
    assertEquals(-1, rel.cellIndex());
    assertEquals(BindOp.EQ, rel.op());
    assertInstanceOf(CellRef.class, rel.arg());
    assertEquals(ORDERS, rel.arg().chainUri());
    assertEquals(1, ((CellRef) rel.arg()).cellIndex()); // customer_id is index 1 in orders

    assertEquals(1, shape.primaryChains().size());
    assertEquals(ORDERS, shape.primaryChains().get(0).chainUri());
    assertEquals(1, shape.primaryChains().get(0).rows());
  }

  @Test
  public void testWhereColumnMatchesNeitherDisplayedNorRowKey_originalErrorStillThrows() {
    // No rowKeyColumnByUri entry at all for CUSTOMERS -- same original
    // "column not found" failure as before this fallback existed.
    List<LedgerRowSelector> selectors = List.of(
        driver("orders", ORDERS),
        selector("customers", CUSTOMERS, "customer_id = ?", ":orders.customer_id"));

    Map<URI, List<String>> columnLabelByUri = Map.of(
        ORDERS, List.of("order_id", "customer_id"),
        CUSTOMERS, List.of("first_name", "last_name", "email"));

    assertThrows(IllegalArgumentException.class,
        () -> ReceiptShapeGenerator.from(selectors, columnLabelByUri, Map.of()));
  }

  @Test
  public void testWhereColumnIsOwnRowKey_rowNoArgStillWorks() {
    // The fallback doesn't care what form args[0] takes -- toArgRef is
    // unchanged, only cellIndex becomes -1 on this selector's own relation.
    List<LedgerRowSelector> selectors = List.of(
        driver("orders", ORDERS),
        selector("customers", CUSTOMERS, "customer_id = ?", "ROW_NO(:orders)"));

    Map<URI, List<String>> columnLabelByUri = Map.of(
        ORDERS, List.of("order_id"),
        CUSTOMERS, List.of("first_name", "last_name", "email"));

    ReceiptShape shape = ReceiptShapeGenerator.from(
        selectors, columnLabelByUri, Map.of(CUSTOMERS, "customer_id"));

    RowRelation rel = shape.relations().get(0);
    assertEquals(CUSTOMERS, rel.chainUri());
    assertTrue(rel.byRowNo());
    assertInstanceOf(RowNoRef.class, rel.arg());
    assertEquals(ORDERS, rel.arg().chainUri());
  }


  // -- columnLabels(String): connection-free SELECT column-list parsing --------

  @Test
  public void testColumnLabels_plainColumns() {
    assertEquals(List.of("a", "b", "c"),
        ReceiptShapeGenerator.columnLabels("SELECT a, b, c FROM t WHERE row_no = ?"));
  }

  @Test
  public void testColumnLabels_tableQualified() {
    assertEquals(List.of("a", "b"),
        ReceiptShapeGenerator.columnLabels("select t.a, t.b from t where row_no = ?"));
  }

  @Test
  public void testColumnLabels_asAlias() {
    assertEquals(List.of("a", "cc"),
        ReceiptShapeGenerator.columnLabels("SELECT a, c AS cc FROM t WHERE row_no = ?"));
  }

  @Test
  public void testColumnLabels_mixedQualifierAndAlias() {
    assertEquals(List.of("a", "cc"),
        ReceiptShapeGenerator.columnLabels("select t.a, t.c as cc from t where row_no = ?"));
  }

  @Test
  public void testColumnLabels_notASelectQuery_throws() {
    assertThrows(IllegalArgumentException.class,
        () -> ReceiptShapeGenerator.columnLabels("UPDATE t SET a = 1"));
  }

  @Test
  public void testColumnLabels_star_throws() {
    assertThrows(IllegalArgumentException.class,
        () -> ReceiptShapeGenerator.columnLabels("SELECT * FROM t WHERE row_no = ?"));
  }

  @Test
  public void testColumnLabels_functionCall_throws() {
    assertThrows(IllegalArgumentException.class,
        () -> ReceiptShapeGenerator.columnLabels("SELECT UPPER(a) FROM t WHERE row_no = ?"));
  }


  // -- rowKeyColumn(String): connection-free by_no_query row-key parsing -------

  @Test
  public void testRowKeyColumn_plainEquality() {
    assertEquals(Optional.of("customer_id"), ReceiptShapeGenerator.rowKeyColumn(
        "SELECT first_name, last_name, email FROM customers WHERE customer_id = ?"));
  }

  @Test
  public void testRowKeyColumn_tableQualified_qualifierStripped() {
    assertEquals(Optional.of("customer_id"), ReceiptShapeGenerator.rowKeyColumn(
        "SELECT first_name FROM customers c WHERE c.customer_id = ?"));
  }

  @Test
  public void testRowKeyColumn_noWhereClause_empty() {
    assertEquals(Optional.empty(), ReceiptShapeGenerator.rowKeyColumn(
        "SELECT first_name FROM customers"));
  }

  @Test
  public void testRowKeyColumn_compoundWhere_empty() {
    assertEquals(Optional.empty(), ReceiptShapeGenerator.rowKeyColumn(
        "SELECT first_name FROM customers WHERE customer_id = ? AND active = 1"));
  }

  @Test
  public void testRowKeyColumn_anyParenthesis_empty() {
    // Subquery/window-function -- deliberately not trusted to guess which
    // WHERE is the real, outermost one; see the class javadoc.
    assertEquals(Optional.empty(), ReceiptShapeGenerator.rowKeyColumn(
        "SELECT a FROM (SELECT ROW_NUMBER() OVER (ORDER BY created_at) AS rn, a FROM t) WHERE rn = ?"));
  }

  @Test
  public void testRowKeyColumn_nonEqualityOperator_empty() {
    assertEquals(Optional.empty(), ReceiptShapeGenerator.rowKeyColumn(
        "SELECT a FROM t WHERE id > ?"));
  }
}
