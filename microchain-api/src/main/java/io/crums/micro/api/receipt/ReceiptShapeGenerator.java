/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.api.receipt;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.crums.micro.api.receipt.RowRelation.ArgRef;
import io.crums.micro.api.receipt.RowRelation.BindOp;
import io.crums.micro.api.receipt.RowRelation.CellRef;
import io.crums.micro.api.receipt.RowRelation.RowNoRef;

/**
 * Converts a {@link LedgerRowSelector} list into a {@link ReceiptShape}.
 * Takes only already-resolved settings -- no JDBC, no HTTP, no {@code
 * LocalConfig} -- including every selector's own {@link
 * LedgerRowSelector#chainUri() chainUri()} (see {@link
 * LedgerRowSelector#withChainUri(URI)}).
 *
 * <h2>What translates, and what doesn't</h2>
 * <p>
 * A {@link LedgerRowSelector}'s {@code where} is opaque SQL; a {@link
 * RowRelation} is deliberately narrower (one {@link BindOp#EQ} or {@link
 * BindOp#EQ_H} comparison, no ordering operators, no compound {@code
 * AND}/{@code OR}). Only a {@code where} of the exact shape {@code "column
 * = ?"} (a single predicate, one placeholder) translates; anything else --
 * a compound predicate, a non-equality operator, more than one {@code ?}
 * -- is rejected with a clear error rather than partially translated. The
 * first (driver) selector never needs translating at all: it's fed from
 * caller-supplied inputs, not from another chain, and becomes one of the
 * resulting shape's {@linkplain ReceiptShape#primaryChains() primary
 * chains} purely by discovery, the same way it would if the shape had been
 * hand-written.
 * </p>
 *
 * <h2>Column names, without a database</h2>
 * <p>
 * Resolving {@code :alias.column} (or a {@code where}'s own subject
 * column) to the {@link RowRelation#cellIndex() cellIndex()} a {@code
 * RowRelation} actually needs requires knowing each chain's column order.
 * {@link #columnLabels(String)} gets that by parsing a {@code SELECT ..
 * FROM ..} query's column list as text -- deliberately never by opening a
 * connection and reading {@code ResultSetMetaData}, so this stays usable
 * offline and without DB credentials. It's conservative on purpose:
 * anything it isn't confident about (a function call, a subquery, {@code
 * SELECT *}) is rejected, not guessed at -- a wrong column index here
 * would silently corrupt a published shape.
 * </p>
 *
 * <h2>A where-column that's really a row-number key</h2>
 * <p>
 * A selector's own {@code where} column need not be one of its chain's
 * displayed columns. Some chains bind their row number directly off a
 * business key rather than exposing it as output -- e.g. a {@code
 * customers} chain whose {@code by_no_query} is {@code SELECT first_name,
 * last_name FROM customers WHERE customer_id = ?}: {@code "customer_id =
 * ?"} there is really a {@link RowRelation#byRowNo() byRowNo} lookup
 * spelled as an ordinary equality, not a reference to a displayed cell.
 * See {@code rowKeyColumnByUri} on {@link #from} for how that's detected
 * and expressed instead -- as {@link RowRelation#cellIndex() cellIndex}
 * {@code -1} on the selector's own, unchanged relation, never by
 * reassigning which chain is the subject.
 * </p>
 */
public final class ReceiptShapeGenerator {

  private ReceiptShapeGenerator() { }


  /**
   * Converts {@code selectors} into a {@link ReceiptShape}.
   *
   * @param selectors        not empty; every entry's {@link
   *                         LedgerRowSelector#chainUri() chainUri()} must be
   *                         present (see {@link
   *                         LedgerRowSelector#withChainUri(URI)}); {@code
   *                         selectors.get(0)} is the driver, fed from
   *                         caller inputs, not from another chain -- see
   *                         the class javadoc
   * @param columnLabelByUri   each referenced chain's column names, keyed
   *                           by its {@code chainUri()}, in the same order
   *                           its rows' {@code cells()} appear in -- see
   *                           {@link #columnLabels(String)}
   * @param rowKeyColumnByUri  each referenced chain's row-number-binding
   *                           column, keyed by {@code chainUri()}, where
   *                           known -- see {@link #rowKeyColumn(String)}.
   *                           Absent (or empty) entries are fine: a chain
   *                           just never qualifies for the fallback below.
   *                           Used only when a selector's own {@code
   *                           where} column doesn't match any entry in
   *                           {@code columnLabelByUri} for its own chain:
   *                           if that column instead matches <em>this</em>
   *                           chain's row-key column (one whose {@code
   *                           by_no_query} binds its row number directly
   *                           off a business key, e.g. {@code customer_id},
   *                           rather than exposing it as a displayed
   *                           column), the predicate is really a {@link
   *                           RowRelation#byRowNo() byRowNo} lookup spelled
   *                           as an ordinary equality -- the resulting
   *                           relation uses {@code cellIndex -1} instead,
   *                           still on this same selector's own chain;
   *                           nothing about which chain is the subject
   *                           changes.
   *
   * @throws IllegalArgumentException if {@code selectors} has only the
   *         driver (nothing to express as a shape); if any selector's
   *         {@code chainUri()} is absent; if any non-driver selector's
   *         {@code where} isn't a single {@code "column = ?"} predicate;
   *         if an {@code args} expression refers to an alias not among
   *         {@code selectors}; or if a referenced column isn't found in
   *         {@code columnLabelByUri} and doesn't match the row-key
   *         fallback above either
   */
  public static ReceiptShape from(
      List<LedgerRowSelector> selectors, Map<URI, List<String>> columnLabelByUri,
      Map<URI, String> rowKeyColumnByUri) {

    if (selectors.size() < 2)
      throw new IllegalArgumentException(
          "only the driver chain ('" + (selectors.isEmpty() ? "<none>" : selectors.get(0).alias())
          + "') -- nothing to express as a shape");

    Map<String, URI> uriByAlias = new HashMap<>();
    for (LedgerRowSelector sel : selectors)
      uriByAlias.put(sel.alias(), requireChainUri(sel));

    List<RowRelation> relations = new ArrayList<>(selectors.size() - 1);
    for (int i = 1; i < selectors.size(); ++i) {
      LedgerRowSelector sel = selectors.get(i);
      URI subjectUri = requireChainUri(sel);

      String column = singleEqualityColumn(sel);
      List<String> subjectColumns = requireColumns(columnLabelByUri, subjectUri);
      int cellIndex = tryIndexOf(subjectColumns, column);
      if (cellIndex < 0) {
        String rowKeyColumn = rowKeyColumnByUri.get(subjectUri);
        if (rowKeyColumn == null || !column.equalsIgnoreCase(rowKeyColumn))
          throw new IllegalArgumentException(
              "column '" + column + "' not found among " + subjectColumns +
              " for alias '" + sel.alias() + "'");
        cellIndex = -1; // byRowNo() -- see rowKeyColumnByUri above
      }

      ArgRef arg = toArgRef(sel.args().get(0), uriByAlias, columnLabelByUri);
      relations.add(new RowRelation(subjectUri, cellIndex, BindOp.EQ, arg));
    }
    return new ReceiptShape(relations);
  }

  private static URI requireChainUri(LedgerRowSelector sel) {
    return sel.chainUri().orElseThrow(() -> new IllegalArgumentException(
        "'" + sel.alias() + "': no resolved chainUri() -- see LedgerRowSelector#withChainUri"));
  }


  // -- where-clause parsing: only "column = ?" translates ---------------------

  private static final Pattern SINGLE_EQ = Pattern.compile("^\\s*([\\w.]+)\\s*=\\s*\\?\\s*$");

  private static String singleEqualityColumn(LedgerRowSelector sel) {
    String where = sel.where().orElseThrow(() -> new IllegalArgumentException(
        "'" + sel.alias() + "': only the first (driver) chain may omit 'where'"));
    if (sel.args().size() != 1)
      throw new IllegalArgumentException(
          "'" + sel.alias() + "': a ReceiptShape relation needs exactly one "
          + "'?' / args entry; got " + sel.args().size());
    Matcher m = SINGLE_EQ.matcher(where);
    if (!m.matches())
      throw new IllegalArgumentException(
          "'" + sel.alias() + "': where clause '" + where + "' is too complex to express "
          + "as a ReceiptShape relation -- only a single 'column = ?' predicate translates");
    String column = m.group(1);
    int dot = column.lastIndexOf('.');
    return dot < 0 ? column : column.substring(dot + 1); // strip any table qualifier
  }


  // -- args[0] -> ArgRef: the same two forms LedgerRowSelector's own grammar allows -

  private static final Pattern ROW_NO_PATTERN = Pattern.compile("^ROW_NO\\(:([\\w-]+)\\)$");
  private static final Pattern COLUMN_PATTERN = Pattern.compile("^:([\\w-]+)\\.(.+)$");

  private static ArgRef toArgRef(
      String expr, Map<String, URI> uriByAlias, Map<URI, List<String>> columnLabelByUri) {

    Matcher m = ROW_NO_PATTERN.matcher(expr);
    if (m.matches())
      return new RowNoRef(requireAliasUri(uriByAlias, m.group(1)));

    m = COLUMN_PATTERN.matcher(expr);
    if (m.matches()) {
      String alias = m.group(1);
      URI refUri = requireAliasUri(uriByAlias, alias);
      int idx = indexOf(requireColumns(columnLabelByUri, refUri), m.group(2), alias);
      return new CellRef(refUri, idx);
    }

    throw new IllegalArgumentException("unrecognized args expression: '" + expr + "'");
  }

  private static URI requireAliasUri(Map<String, URI> uriByAlias, String alias) {
    URI uri = uriByAlias.get(alias);
    if (uri == null)
      throw new IllegalArgumentException(
          "'" + alias + "' refers to an alias not among this template's selectors");
    return uri;
  }

  private static List<String> requireColumns(Map<URI, List<String>> columnLabelByUri, URI chainUri) {
    List<String> labels = columnLabelByUri.get(chainUri);
    if (labels == null)
      throw new IllegalArgumentException("no column labels given for chain " + chainUri);
    return labels;
  }

  private static int indexOf(List<String> labels, String column, String alias) {
    int idx = tryIndexOf(labels, column);
    if (idx < 0)
      throw new IllegalArgumentException(
          "column '" + column + "' not found among " + labels + " for alias '" + alias + "'");
    return idx;
  }

  /** @return the column's index, or {@code -1} if not found -- unlike {@link #indexOf}, never throws. */
  private static int tryIndexOf(List<String> labels, String column) {
    for (int i = 0; i < labels.size(); ++i)
      if (column.equalsIgnoreCase(labels.get(i)))
        return i;
    return -1;
  }


  // -- column-label discovery, from a SELECT query's TEXT, no connection -------

  private static final Pattern SELECT_FROM =
      Pattern.compile("(?is)^\\s*select\\s+(.+?)\\s+from\\s+.+$");
  private static final Pattern AS_KEYWORD = Pattern.compile("(?i)\\s+as\\s+");

  /**
   * Parses a {@code SELECT <cols> FROM ..} query's output column names, in
   * projection order -- text only, no JDBC, no connection. Each column
   * entry resolves to its {@code AS} alias if present, else the bare
   * column reference with any table qualifier (e.g. {@code t.}) stripped.
   *
   * @throws IllegalArgumentException if {@code sql} doesn't parse as a
   *         plain {@code SELECT .. FROM ..}, or its column list has
   *         anything this won't guess at: a function call or subquery
   *         (a parenthesis), or a bare {@code *}
   */
  public static List<String> columnLabels(String sql) {
    Matcher m = SELECT_FROM.matcher(sql);
    if (!m.matches())
      throw new IllegalArgumentException("not a recognizable 'SELECT .. FROM ..' query: " + sql);

    String selectList = m.group(1);
    if (selectList.indexOf('(') >= 0)
      throw new IllegalArgumentException(
          "select list has a function call or subquery -- can't infer column names "
          + "from text alone: " + selectList);
    if (selectList.trim().equals("*"))
      throw new IllegalArgumentException("SELECT * has no explicit column list: " + sql);

    List<String> labels = new ArrayList<>();
    for (String raw : selectList.split(",")) {
      String col = raw.trim();
      Matcher asM = AS_KEYWORD.matcher(col);
      String label = asM.find() ? col.substring(asM.end()).trim() : col;
      int dot = label.lastIndexOf('.');
      label = dot < 0 ? label : label.substring(dot + 1);
      if (label.isEmpty())
        throw new IllegalArgumentException("couldn't parse a column name from: '" + raw + "'");
      labels.add(label);
    }
    return List.copyOf(labels);
  }


  // -- row-key-column discovery, from a by_no_query's TEXT, no connection -----

  private static final Pattern SELECT_FROM_WHERE =
      Pattern.compile("(?is)^\\s*select\\s+.+?\\s+from\\s+.+?\\s+where\\s+([\\w.]+)\\s*=\\s*\\?\\s*$");

  /**
   * Parses the column a {@code SELECT .. FROM .. WHERE col = ?} query's
   * row-number parameter binds to -- text only, same offline discipline as
   * {@link #columnLabels(String)}, and just as conservative: a query with
   * any parenthesis at all (a function call, a subquery, a window
   * function) returns {@link Optional#empty()} rather than guessing which
   * {@code WHERE} is the real, outermost one.
   *
   * <p>Used only as the fallback {@link #from} falls back to when a
   * selector's own {@code where} column doesn't match any of its chain's
   * displayed columns -- most {@code by_no_query}s need never be passed
   * through this at all.</p>
   */
  public static Optional<String> rowKeyColumn(String byNoQuery) {
    if (byNoQuery.indexOf('(') >= 0)
      return Optional.empty();
    Matcher m = SELECT_FROM_WHERE.matcher(byNoQuery);
    if (!m.matches())
      return Optional.empty();
    String column = m.group(1);
    int dot = column.lastIndexOf('.');
    return Optional.of(dot < 0 ? column : column.substring(dot + 1));
  }
}
