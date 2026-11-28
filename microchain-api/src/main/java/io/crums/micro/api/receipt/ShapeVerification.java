/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.api.receipt;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;

import io.crums.sldg.Path;
import io.crums.sldg.PathPack;
import io.crums.sldg.src.Cell;
import io.crums.sldg.src.SourceRow;
import io.crums.util.collections.Lists;
import io.crums.util.collections.Maps;

/**
 * The result of checking a {@link ReceiptShape}'s relations against a
 * concrete {@link Receipt} -- see {@link #verify(Receipt, ReceiptShape)}.
 *
 * <p>Deliberately minimal on the happy path: {@link #uncoveredChains()} and
 * {@link #unmatchedRowNos()} are both empty when nothing is wrong, and
 * verification only ever tracks <em>violations</em>. Unlike an ordinary
 * query predicate, a relation that can't be positively confirmed -- a
 * redacted relationship cell, a {@code NULL} value, an {@code arg}
 * referencing a chain absent from this receipt or whose row isn't
 * singular -- counts the same as one definitively disproved: both end up
 * in {@link #unmatchedRowNos()} -- see {@link
 * RowRelation.BindOp#eval(Cell, RowRelation.CellOrRowNo)} for why
 * redaction specifically is hardened this way, rather than treated as
 * merely unresolved. {@link #violatingRows()} and friends resolve the
 * tracked row numbers back to actual {@link SourceRow}s on demand,
 * rather than this class holding them eagerly.</p>
 */
public final class ShapeVerification {

  private static Map<URI, List<Long>> add(URI uri, Long row, Map<URI, List<Long>> map) {
    if (map.isEmpty())
      map = new LinkedHashMap<>(map);

    List<Long> rows = map.get(uri);

    if (rows == null) {
      rows = new ArrayList<>(8);
      rows.add(row);
      map.put(uri, rows);
      return map;
    }

    int si = Lists.binarySearch(rows, row);
    if (si < 0)
      rows.add(-1 - si, row);

    return map;
  }


  private static Map<URI, List<Long>> addAll(URI uri, List<Long> rows, Map<URI, List<Long>> map) {
    for (var row : rows)
      map = add(uri, row, map);
    return map;
  }



  public static ShapeVerification verify(Receipt receipt, ReceiptShape shape) {
    Map<URI, ChainReceipt> receiptMap = Maps.toMapView(receipt.chains(), ChainReceipt::chainUri);

    // every primary chain must be present in the receipt, with the right
    // no. of rows; if any is missing or has the wrong row count, the whole
    // receipt is invalid.
    for (var primary : shape.primaryChains()) {
      ChainReceipt pkCr = receiptMap.get(primary.chainUri());
      if (pkCr == null || !primary.permitsRows(pkCr.rows().size()))
        return new ShapeVerification(
            receipt, shape,
            Maps.mapValues(receiptMap, ChainReceipt::rowNumbers));
    }

    Map<URI, RowRelation> relByChain = new LinkedHashMap<>();
    for (RowRelation rel : shape.relations())
      relByChain.put(rel.chainUri(), rel);

    Map<URI, List<Long>> uncovered = Map.of();

    for (var cr : receipt.chains()) {
      if (!shape.coversChain(cr.chainUri())) {
        uncovered = addAll(cr.chainUri(), cr.rowNumbers(), uncovered);
        continue;
      }

      // covered, but not necessarily *as a subject* -- a primary chain is
      // covered only because something else references it, and has no
      // relation of its own to disprove
      RowRelation rel = relByChain.get(cr.chainUri());
      if (rel == null)
        continue;

      for (var srcRow : cr.rows())
        if (!relationHolds(rel, srcRow, receiptMap))
          uncovered = add(cr.chainUri(), srcRow.no(), uncovered);
    }

    if (!uncovered.isEmpty())
      uncovered = Maps.mapValues(uncovered, Collections::unmodifiableList);

    return new ShapeVerification(receipt, shape, uncovered);
  }



  private final Receipt receipt;
  private final ReceiptShape shape;
  private final Map<URI, List<Long>> unmatchedRowNos;

  private ShapeVerification(
      Receipt receipt, ReceiptShape shape, Map<URI, List<Long>> unmatchedRowNos) {
    this.receipt = receipt;
    this.shape = shape;
    this.unmatchedRowNos = unmatchedRowNos;
  }

  public Receipt receipt() { return receipt; }
  public ReceiptShape shape() { return shape; }

  /** Chains in {@link #receipt()} that {@link #shape()} says nothing about at all (neither a relation's subject nor referenced by one). */
  public List<URI> uncoveredChains() {
    
    // TODO: compute on the fly
    throw new UnsupportedOperationException();
  }

  /** Row numbers, by chain, that a relation either disproved or couldn't confirm. Empty on the happy path. */
  public Map<URI, List<Long>> unmatchedRowNos() { return unmatchedRowNos; }

  /** {@code true} iff {@link #unmatchedRowNos()} is empty -- the happy path. */
  public boolean isValid() { return unmatchedRowNos.isEmpty(); }


  // -- convenience / drill-down (resolved on demand, not held eagerly) -------

  /** {@link #unmatchedRowNos()} for one chain, resolved to the actual {@link SourceRow}s. */
  public List<SourceRow> violatingRows(URI chainUri) {
    List<Long> badNos = unmatchedRowNos.get(chainUri);
    if (badNos == null || badNos.isEmpty())
      return List.of();
    Set<Long> badSet = new HashSet<>(badNos);
    List<SourceRow> rows = new ArrayList<>(badNos.size());
    for (SourceRow row : findChain(chainUri).rows())
      if (badSet.contains(row.no()))
        rows.add(row);
    return List.copyOf(rows);
  }

  /** {@link #violatingRows(URI)}, for every chain in {@link #unmatchedRowNos()}. */
  public Map<URI, List<SourceRow>> violatingRows() {
    if (unmatchedRowNos.isEmpty())
      return Map.of();
    Map<URI, List<SourceRow>> result = new LinkedHashMap<>();
    for (URI chainUri : unmatchedRowNos.keySet())
      result.put(chainUri, violatingRows(chainUri));
    return Map.copyOf(result);
  }

  private ChainReceipt findChain(URI chainUri) {
    for (ChainReceipt cr : receipt.chains())
      if (cr.chainUri().equals(chainUri))
        return cr;
    throw new NoSuchElementException("no such chain in this receipt: " + chainUri);
  }


  // -- evaluation -------------------------------------------------------------

  /**
   * Returns {@code true} iff {@code rel} holds for {@code row}, via
   * {@link RowRelation.BindOp#eval(Cell, RowRelation.CellOrRowNo)}. An
   * out-of-range {@code cellIndex} on either side, or an {@code arg}
   * referencing a chain absent from this receipt or whose row isn't
   * singular, counts as {@code false} -- {@code BindOp.eval} itself
   * additionally hardens a redacted or {@code NULL} cell on either side to
   * {@code false}, rather than "unresolved": treating redaction as merely
   * unresolved would let two otherwise-unrelated receipts be stitched
   * together into a forged one, simply by redacting whichever
   * relationship cell would have disproved the join.
   */
  private static boolean relationHolds(RowRelation rel, SourceRow row, Map<URI, ChainReceipt> byUri) {
    List<Cell> cells = row.cells();
    if (rel.cellIndex() >= cells.size())
      return false;
    Cell subject = cells.get(rel.cellIndex());

    Optional<RowRelation.CellOrRowNo> arg = resolveArg(rel.op(), rel.arg(), byUri);
    if (arg.isEmpty())
      return false;

    return rel.op().eval(subject, arg.get());
  }

  private static Optional<RowRelation.CellOrRowNo> resolveArg(
      RowRelation.BindOp op, RowRelation.ArgRef arg, Map<URI, ChainReceipt> byUri) {
    ChainReceipt chain = byUri.get(arg.chainUri());
    if (chain == null || chain.rows().size() != 1)
      return Optional.empty();
    SourceRow singleRow = chain.rows().get(0);

    if (op == RowRelation.BindOp.EQ_C)
      return resolveCommitmentHash(chain, singleRow.no(), arg);

    if (arg instanceof RowRelation.CellRef cellRef) {
      List<Cell> cells = singleRow.cells();
      if (cellRef.cellIndex() >= cells.size())
        return Optional.empty();
      return Optional.of(new RowRelation.CellOrRowNo(cells.get(cellRef.cellIndex())));
    }
    return Optional.of(new RowRelation.CellOrRowNo(singleRow.no()));
  }

  /**
   * Resolves {@link RowRelation.BindOp#EQ_C}'s argument: the skipledger
   * commitment hash of {@code rowNo} in {@code chain}. Requires a {@link
   * RowRelation.RowNoRef} ({@code arg} must name a row, not a cell value --
   * a {@link RowRelation.CellRef} has no defined meaning here) and an
   * anchored {@code chain} whose {@link Path} actually covers {@code
   * rowNo}; anything else is unresolvable, same as any other {@code
   * resolveArg} failure.
   */
  private static Optional<RowRelation.CellOrRowNo> resolveCommitmentHash(
      ChainReceipt chain, long rowNo, RowRelation.ArgRef arg) {
    if (!(arg instanceof RowRelation.RowNoRef))
      return Optional.empty();
    Optional<Path> path = chain.state().map(PathPack::path);
    if (path.isEmpty() || !path.get().hasRowCovered(rowNo))
      return Optional.empty();
    return Optional.of(RowRelation.CellOrRowNo.ofHash(path.get().getRowHash(rowNo)));
  }
}
