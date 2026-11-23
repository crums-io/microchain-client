/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.api.receipt;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import io.crums.micro.api.receipt.ReceiptShape.PrimaryChain;
import io.crums.micro.api.receipt.RowRelation.BindOp;
import io.crums.micro.api.receipt.RowRelation.RowNoRef;
import io.crums.testing.SelfAwareTestCase;
import io.crums.util.json.JsonPrinter;
import io.crums.util.json.simple.JSONObject;

/**
 * Tests {@link ReceiptShape}'s primary-chain discovery, the {@code
 * primaryRows} lookup (vs. the no-arg constructor's narrower default),
 * cycle/duplicate-subject validation, coverage, and JSON round-trip.
 */
public class ReceiptShapeTest extends SelfAwareTestCase {

  private static final URI ORDERS     = URI.create("https://micro.crums.io/bikeshop/orders");
  private static final URI ITEMS      = URI.create("https://micro.crums.io/bikeshop/order_items");
  private static final URI WAREHOUSES = URI.create("https://micro.crums.io/bikeshop/warehouses");
  private static final URI SHIPMENTS  = URI.create("https://micro.crums.io/bikeshop/shipments");

  private RowRelation rel(URI chainUri, URI refChainUri) {
    return new RowRelation(chainUri, 0, BindOp.EQ, new RowNoRef(refChainUri));
  }

  private PrimaryChain primaryOf(ReceiptShape shape, URI chainUri) {
    return shape.primaryChains().stream()
        .filter(pc -> pc.chainUri().equals(chainUri))
        .findFirst()
        .orElseThrow();
  }


  // -- discovery / defaults ---------------------------------------------------

  @Test
  public void testSingleRelation_defaultsToOneRow() {
    ReceiptShape shape = new ReceiptShape(List.of(rel(ITEMS, ORDERS)));
    List<PrimaryChain> primaries = shape.primaryChains();
    assertEquals(1, primaries.size());
    assertEquals(ORDERS, primaries.get(0).chainUri());
    assertEquals(1, primaries.get(0).rows());
    assertTrue(primaries.get(0).permitsRows(1));
    assertFalse(primaries.get(0).permitsRows(2));
  }

  @Test
  public void testChainOfRelations_onlyOrdersIsPrimary() {
    // ITEMS -> ORDERS; WAREHOUSES is itself defined in terms of ITEMS, so
    // it's not a root -- ORDERS is the only discovered primary chain.
    RowRelation r0 = rel(ITEMS, ORDERS);
    RowRelation r1 = rel(WAREHOUSES, ITEMS);
    ReceiptShape shape = new ReceiptShape(List.of(r0, r1));

    List<PrimaryChain> primaries = shape.primaryChains();
    assertEquals(1, primaries.size());
    assertEquals(ORDERS, primaries.get(0).chainUri());
  }

  @Test
  public void testMultiplePrimaryChains_explicitMap() {

    // Two independent anchors in the same shape: ORDERS (root of ITEMS)
    // and WAREHOUSES (root of SHIPMENTS) -- a forest, not a single tree.
    RowRelation r0 = rel(ITEMS, ORDERS);
    RowRelation r1 = rel(SHIPMENTS, WAREHOUSES);
    ReceiptShape shape = new ReceiptShape(List.of(r0, r1), Map.of(WAREHOUSES, 3));

    Set<URI> primaryUris = shape.primaryChains().stream()
        .map(PrimaryChain::chainUri).collect(Collectors.toSet());
    assertEquals(Set.of(ORDERS, WAREHOUSES), primaryUris);

    assertEquals(0, primaryOf(shape, ORDERS).rows());      // no entry -> default 0
    assertEquals(3, primaryOf(shape, WAREHOUSES).rows());  // explicit entry
  }

  @Test
  public void testSansMapConstructor_onlyFirstRelationsRefs_defaultToOne() {
    
    // The no-arg convenience constructor only defaults relations.get(0)'s
    // refChainUris() to rows=1; any OTHER discovered primary chain still
    // defaults to 0 -- a deliberate, narrow scoping (the original
    // single-primary-chain case), not an attempt to default every primary
    // chain uniformly. Order-dependent by design: use the explicit
    // Map<URI,Integer> constructor when that matters.
    RowRelation r0 = rel(ITEMS, ORDERS);
    RowRelation r1 = rel(SHIPMENTS, WAREHOUSES);
    ReceiptShape shape = new ReceiptShape(List.of(r0, r1));

    assertEquals(1, primaryOf(shape, ORDERS).rows());
    assertEquals(0, primaryOf(shape, WAREHOUSES).rows());
  }


  // -- validation ---------------------------------------------------------------

  @Test
  public void testEmptyRelations_throws() {
    assertThrows(IllegalArgumentException.class, () -> new ReceiptShape(List.of()));
  }

  @Test
  public void testDuplicateSubject_throws() {
    RowRelation r0 = rel(ITEMS, ORDERS);
    RowRelation r1 = rel(ITEMS, WAREHOUSES); // ITEMS defined twice -- illegal
    assertThrows(IllegalArgumentException.class, () -> new ReceiptShape(List.of(r0, r1)));
  }

  @Test
  public void testSelfReference_throws() {
    RowRelation r0 = rel(ITEMS, ITEMS);
    assertThrows(IllegalArgumentException.class, () -> new ReceiptShape(List.of(r0)));
  }

  @Test
  public void testTwoChainCycle_throws() {
    RowRelation r0 = rel(ORDERS, ITEMS);
    RowRelation r1 = rel(ITEMS, ORDERS);
    assertThrows(IllegalArgumentException.class, () -> new ReceiptShape(List.of(r0, r1)));
  }

  @Test
  public void testDiamondDependency_notACycle() {
    // ITEMS and SHIPMENTS both depend on ORDERS -- a shared ancestor
    // reached via two different relations, not a cycle.
    RowRelation r0 = rel(ITEMS, ORDERS);
    RowRelation r1 = rel(SHIPMENTS, ORDERS);
    ReceiptShape shape = new ReceiptShape(List.of(r0, r1));
    assertEquals(List.of(ORDERS), shape.primaryChains().stream().map(PrimaryChain::chainUri).toList());
  }


  // -- coverage -------------------------------------------------------------

  @Test
  public void testCoversChain_andCoveredChains() {
    ReceiptShape shape = new ReceiptShape(List.of(rel(ITEMS, ORDERS)));
    assertTrue(shape.coversChain(ITEMS));
    assertTrue(shape.coversChain(ORDERS));
    assertFalse(shape.coversChain(WAREHOUSES));
    assertEquals(Set.of(ITEMS, ORDERS), shape.coveredChains());
  }


  // -- JSON round trip -------------------------------------------------------

  private void assertRoundtrip(ReceiptShape shape) {
    JSONObject jObj = ReceiptShape.PARSER.toJsonObject(shape);
    ReceiptShape shape2 = ReceiptShape.PARSER.toEntity(jObj);
    assertNotSame(shape, shape2);
    assertEquals(shape, shape2);
    assertEquals(shape.hashCode(), shape2.hashCode());
  }

  @Test
  public void testRoundtrip_noPrimaryRowsMap() {
    assertRoundtrip(new ReceiptShape(List.of(rel(ITEMS, ORDERS)), Map.of()));
  }

  @Test
  public void testRoundtrip_withPrimaryRowsMap() {
    assertRoundtrip(new ReceiptShape(List.of(rel(ITEMS, ORDERS)), Map.of(ORDERS, 3)));
  }

  @Test
  public void testRoundtrip_multiRelationMultiPrimary() {
    RowRelation r0 = rel(ITEMS, ORDERS);
    RowRelation r1 = rel(SHIPMENTS, WAREHOUSES);
    assertRoundtrip(new ReceiptShape(List.of(r0, r1), Map.of(ORDERS, 1, WAREHOUSES, 3)));
  }


  // -- JSON printouts, for eyeballing the actual wire shape --------------------


  private void printMethod(Object label) {
    System.out.println("%n====%n== %s():%n====%n".formatted(method(label)));
  }

  @Test
  public void printJson_singlePrimary() {
    final Object label = new Object() { };
    printMethod(label);
    ReceiptShape shape = new ReceiptShape(List.of(rel(ITEMS, ORDERS)), Map.of(ORDERS, 1));
    System.out.println("ReceiptShape (single primary chain):");
    System.out.println(JsonPrinter.toJson(ReceiptShape.PARSER.toJsonObject(shape)));
  }

  @Test
  public void printJson_multiPrimary_noRowsMap() {
    final Object label = new Object() { };
    printMethod(label);
    RowRelation r0 = rel(ITEMS, ORDERS);
    RowRelation r1 = rel(SHIPMENTS, WAREHOUSES);
    ReceiptShape shape = new ReceiptShape(List.of(r0, r1), Map.of());
    System.out.println("ReceiptShape (two primary chains, no primary_rows):");
    System.out.println(JsonPrinter.toJson(ReceiptShape.PARSER.toJsonObject(shape)));
  }


}
