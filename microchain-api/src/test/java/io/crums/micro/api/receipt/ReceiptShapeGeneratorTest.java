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
 * Tests {@link ReceiptShapeGenerator#from(List, Map)} (what translates and
 * what's rejected) and {@link ReceiptShapeGenerator#columnLabels(String)}
 * (the connection-free {@code SELECT} column-list parser it relies on).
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

    ReceiptShape shape = ReceiptShapeGenerator.from(selectors, columnLabelByUri);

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

    ReceiptShape shape = ReceiptShapeGenerator.from(selectors, columnLabelByUri);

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
    assertThrows(IllegalArgumentException.class,
        () -> ReceiptShapeGenerator.from(selectors, Map.of()));
  }

  @Test
  public void testEmptySelectors_throws() {
    assertThrows(IllegalArgumentException.class,
        () -> ReceiptShapeGenerator.from(List.of(), Map.of()));
  }


  // -- rejections: unresolved chainUri ------------------------------------------

  @Test
  public void testMissingChainUri_throws() {
    List<LedgerRowSelector> selectors = List.of(
        new LedgerRowSelector("orders", Optional.empty(), List.of()), // never resolved
        selector("order_items", ITEMS, "order_id = ?", "ROW_NO(:orders)"));
    assertThrows(IllegalArgumentException.class,
        () -> ReceiptShapeGenerator.from(selectors, Map.of(ITEMS, List.of("order_id"))));
  }


  // -- rejections: where-clause complexity --------------------------------------

  @Test
  public void testCompoundWhere_throws() {
    List<LedgerRowSelector> selectors = List.of(
        driver("orders", ORDERS),
        new LedgerRowSelector("order_items", Optional.of("order_id = ? AND warehouse_id = ?"),
            List.of("ROW_NO(:orders)", "ROW_NO(:orders)")).withChainUri(ITEMS));
    assertThrows(IllegalArgumentException.class,
        () -> ReceiptShapeGenerator.from(selectors, Map.of(ITEMS, List.of("order_id"))));
  }

  @Test
  public void testNonEqualityOperator_throws() {
    List<LedgerRowSelector> selectors = List.of(
        driver("orders", ORDERS),
        selector("order_items", ITEMS, "order_id > ?", "ROW_NO(:orders)"));
    assertThrows(IllegalArgumentException.class,
        () -> ReceiptShapeGenerator.from(selectors, Map.of(ITEMS, List.of("order_id"))));
  }

  @Test
  public void testTableQualifiedWhereColumn_qualifierStripped() {
    List<LedgerRowSelector> selectors = List.of(
        driver("orders", ORDERS),
        selector("order_items", ITEMS, "t.order_id = ?", "ROW_NO(:orders)"));
    ReceiptShape shape = ReceiptShapeGenerator.from(
        selectors, Map.of(ITEMS, List.of("order_id")));
    assertEquals(0, relationFor(shape, ITEMS).cellIndex());
  }


  // -- rejections: unresolvable alias / column / args expression ---------------

  @Test
  public void testArgReferencesUnknownAlias_throws() {
    List<LedgerRowSelector> selectors = List.of(
        driver("orders", ORDERS),
        selector("order_items", ITEMS, "order_id = ?", "ROW_NO(:nonexistent)"));
    assertThrows(IllegalArgumentException.class,
        () -> ReceiptShapeGenerator.from(selectors, Map.of(ITEMS, List.of("order_id"))));
  }

  @Test
  public void testUnrecognizedArgsExpression_throws() {
    List<LedgerRowSelector> selectors = List.of(
        driver("orders", ORDERS),
        selector("order_items", ITEMS, "order_id = ?", "SOMETHING_ELSE(:orders)"));
    assertThrows(IllegalArgumentException.class,
        () -> ReceiptShapeGenerator.from(selectors, Map.of(ITEMS, List.of("order_id"))));
  }

  @Test
  public void testMissingColumnLabels_forReferencedChain_throws() {
    List<LedgerRowSelector> selectors = List.of(
        driver("orders", ORDERS),
        selector("order_items", ITEMS, "order_id = ?", "ROW_NO(:orders)"));
    // ITEMS has no entry in columnLabelByUri
    assertThrows(IllegalArgumentException.class,
        () -> ReceiptShapeGenerator.from(selectors, Map.of()));
  }

  @Test
  public void testColumnNotFoundInLabels_throws() {
    List<LedgerRowSelector> selectors = List.of(
        driver("orders", ORDERS),
        selector("order_items", ITEMS, "nonexistent_col = ?", "ROW_NO(:orders)"));
    assertThrows(IllegalArgumentException.class,
        () -> ReceiptShapeGenerator.from(
            selectors, Map.of(ITEMS, List.of("item_id", "order_id"))));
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
}
