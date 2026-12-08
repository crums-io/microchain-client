/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.api.receipt;

import static io.crums.micro.api.ApiConstants.*;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

import io.crums.util.collections.Maps;
import io.crums.util.json.JsonEntityParser;
import io.crums.util.json.JsonParsingException;
import io.crums.util.json.JsonUtils;
import io.crums.util.json.simple.JSONArray;
import io.crums.util.json.simple.JSONObject;

/**
 * Encodes the <em>shape</em> of a {@link Receipt}. This is a forest of
 * {@link RowRelation}s declaring how the chain entries of a {@code
 * Receipt} relate to one another. It is the public, publishable,
 * chain-URI-keyed counterpart to a {@link ReceiptGeneratorTemplate}'s
 * {@code chains()} list.
 *
 * <h2>Model</h2>
 * <p>
 * Every {@link RowRelation} in {@link #relations()} <em>defines</em> one
 * chain -- its {@linkplain RowRelation#chainUri() chainUri()} -- in terms
 * of a row already resolved for another chain, or chains -- its
 * {@linkplain RowRelation#refChainUris() refChainUris()}. A chain may be
 * defined this way by at most one relation. Any chain a relation refers
 * to that is <em>not itself defined</em> by some other relation is, by
 * construction, one of this shape's {@linkplain #primaryChains() primary
 * chains} -- an independent root the rest of the shape hangs off of.
 * Which chains are primary is always <em>discovered</em> from {@link
 * #relations()}, never declared: the {@code primaryRows} constructor
 * argument only supplies each discovered chain's {@linkplain
 * PrimaryChain#rows() row-count code} (by lookup, keyed by chain URI); a
 * discovered chain absent from that map defaults to {@code 0}
 * (unbounded). Because the set of primary chains is never itself an
 * input, there's nothing to verify it against. A shape may have more
 * than one primary chain (unrelated anchors sharing the same receipt),
 * and no relation may form a cycle back to a chain it (transitively)
 * depends on.
 * </p><p>
 * <strong>No support for single chain case:</strong> presently, a receipt
 * from a single chain has no shape.
 * </p>
 *
 * <h3>Comparison with client-side receipt generator</h3>
 * <p>
 * Where a {@code ReceiptGeneratorTemplate} is a local, never-published recipe
 * for <em>selecting</em> rows (keyed by alias and SQL column name, meaningful
 * only against one user's own local config), a {@code ReceiptShape} is
 * the same relationships expressed in neutral, non-SQL terms that are still
 * verifiable, but don't reveal private, schema-specific SQL internals.
 * </p>
 */
public final class ReceiptShape {

  public final static Parser PARSER = new Parser();


  private final List<RowRelation> relations;
  private final Map<URI, Integer> primaryRows;

  /**
   * Creates a new instance using default primary-chain row-count
   * expectations. The first {@linkplain #relations() relation}'s
   * {@linkplain RowRelation#refChainUris() refChainUris()} default to
   * {@link PrimaryChain#rows() rows} {@code 1} (exactly one row) -- the
   * single-primary-chain case this class originally supported -- and every
   * other discovered primary chain defaults to {@code 0} (unbounded).
   *
   * @param relations not empty ordered list of relations (copied)
   */
  public ReceiptShape(List<RowRelation> relations) throws IllegalArgumentException {
    this(relations, defaultMap(relations));
  }

  private static Map<URI, Integer> defaultMap(List<RowRelation> relations) {
    if (relations.isEmpty())
      throw new IllegalArgumentException("empty relations");
    return
      Maps.toMapView(
        relations.get(0).refChainUris(),
        Function.identity(),
        uri -> 1);
  }

  /**
   * Full constructor.
   *
   * @param relations   not empty ordered list of relations (copied)
   * @param primaryRows per discovered-primary-chain {@linkplain
   *                    PrimaryChain#rows() row-count code}, keyed by chain
   *                    URI (copied). Does not determine which chains are
   *                    primary -- see {@link #primaryChains()} -- it's
   *                    only consulted, by lookup, for chains discovery
   *                    already found; an entry here for a chain that
   *                    isn't actually discovered as primary is simply
   *                    never looked up. A discovered chain absent from
   *                    this map defaults to {@code 0} (unbounded).
   */
  public ReceiptShape(List<RowRelation> relations, Map<URI, Integer> primaryRows)
      throws IllegalArgumentException {
    this(List.copyOf(relations), Map.copyOf(primaryRows), false);
  }

  private ReceiptShape(
      List<RowRelation> relations, Map<URI, Integer> primaryRows, boolean dummyFlag)
      throws IllegalArgumentException {
    if (relations.isEmpty())
      throw new IllegalArgumentException("empty relations");
    this.relations = relations;
    this.primaryRows = primaryRows;
    checkRelations();
  }


  private void checkRelations() throws IllegalArgumentException {
    

    Map<URI, RowRelation> definedBy = new HashMap<>();
    for (RowRelation relation : relations) {
      URI def = relation.chainUri();
      if (definedBy.put(def, relation) != null)
        throw new IllegalArgumentException(
            "chain %s is the subject of more than one relation".formatted(def));
    }

    // cycle check: every defined chain's ref-chain(s) must eventually bottom
    // out at a primary chain, never loop back to a chain already on the
    // current dependency path (a shared ancestor reached via two different
    // paths is fine -- only a path that revisits itself is a cycle)
    for (URI start : definedBy.keySet())
      checkNoCycle(start, definedBy, new LinkedHashSet<>());
  }

  private void checkNoCycle(URI chainUri, Map<URI, RowRelation> definedBy, Set<URI> path) {
    if (!path.add(chainUri))
      throw new IllegalArgumentException(
          "cyclic chain dependency detected at %s (path: %s)".formatted(chainUri, path));
    RowRelation rel = definedBy.get(chainUri);
    if (rel != null)
      for (URI ref : rel.refChainUris())
        checkNoCycle(ref, definedBy, path);
    path.remove(chainUri);
  }


  /**
   * Returns {@code true} iff this shape mentions the given chain. This searches
   * the {@linkplain #relations() relations} sequentially, but may still be faster
   * than using {@link #coveredChains()}, if there are 10 or less relations.
   */
  public boolean coversChain(URI chainUri) {
    for (RowRelation relation : relations)
      if (relation.chainUri().equals(chainUri) || relation.refChainUris().contains(chainUri))
        return true;
    return false;
  }


  /**
   * Constructs and returns the set of chain {@code URI}s this shape mentions.
   *
   * @return read-only set
   * @see #coversChain(URI)
   */
  public Set<URI> coveredChains() {
    Set<URI> covered = new LinkedHashSet<>();
    for (RowRelation relation : relations) {
      covered.add(relation.chainUri());
      covered.addAll(relation.refChainUris());
    }
    return Collections.unmodifiableSet(covered);
  }


  /** Returns the ordered {@code List} of relations. */
  public List<RowRelation> relations() {
    return relations;
  }

  /**
   * Returns this shape's primary chains -- the independent roots {@link
   * #relations()} hang off of. Usually a singleton. Each one's row-count
   * code is resolved via the {@code primaryRows} map this shape was
   * constructed with (defaulting to {@code 0}, unbounded, when a
   * discovered chain has no entry there); computed fresh from {@link
   * #relations()} on every call, not cached.
   */
  public List<PrimaryChain> primaryChains() {
    Set<URI> defined = new HashSet<>();
    for (RowRelation relation : relations)
      defined.add(relation.chainUri());
    Set<URI> discovered = new LinkedHashSet<>();
    for (RowRelation relation : relations)
      for (URI ref : relation.refChainUris())
        if (!defined.contains(ref))
          discovered.add(ref);
    List<PrimaryChain> primaries = new ArrayList<>(discovered.size());
    for (URI chainUri : discovered)
      primaries.add(new PrimaryChain(chainUri, primaryRows.getOrDefault(chainUri, 0)));
    return List.copyOf(primaries);
  }

  @Override
  public boolean equals(Object o) {
    return
        o == this ||
        o instanceof ReceiptShape other &&
        relations.equals(other.relations) && primaryRows.equals(other.primaryRows);
  }

  @Override
  public int hashCode() {
    return 31 * relations.hashCode() + primaryRows.hashCode();
  }


  /**
   * One of a {@link ReceiptShape}'s independent root chains (see {@link
   * ReceiptShape#primaryChains()}), and the number of rows a conformant
   * {@code Receipt} must contain for it.
   */
  public final static class PrimaryChain {

    public final static Parser PARSER = new Parser();

    private final URI chainUri;
    private final int rows;

    /**
     * @param chainUri the primary chain's URI
     * @param rows     see {@link #rows()}
     */
    public PrimaryChain(URI chainUri, int rows) {
      this.chainUri = Objects.requireNonNull(chainUri, "chainUri");
      this.rows = rows;
    }

    public URI chainUri() { return chainUri; }

    /**
     * Returns the code for the number of rows from this primary chain a
     * conformant {@code Receipt} must contain.
     *
     * <h4>Semantics</h4>
     * <p>
     * A positive value means the chain (as encapsulated by one of the
     * {@code Receipt}'s {@linkplain Receipt#chains() chains}) has exactly that
     * many {@linkplain ChainReceipt#rows() rows}; zero means an unbounded many;
     * negative means the absolute-value of that many, or less.
     * </p><p>
     * Every value is semanticly distinct, except {@code 1} and {@code -1}: since
     * there must be at least one row in a {@code Receipt}'s primary chain,
     * one-or-less ({@code -1}) translates to exactly one ({@code 1}).
     * </p>
     *
     * @see #permitsRows(int)
     */
    public int rows() { return rows; }

    /**
     * Returns {@code true} if {@code count}-many rows from a {@code Receipt}'s
     * copy of this primary chain are allowed; {@code false}, otherwise.
     */
    public boolean permitsRows(int count) {
      if (count < 1)
        return false;
      if (rows > 0)
        return rows == count;
      else if (rows == 0)
        return true;
      else
        return -rows >= count;
    }

    @Override
    public boolean equals(Object o) {
      return
          o == this ||
          o instanceof PrimaryChain other &&
          chainUri.equals(other.chainUri) && rows == other.rows;
    }

    @Override
    public int hashCode() {
      return 31 * chainUri.hashCode() + rows;
    }


    // -- JSON parser -----------------------------------------------------------

    /**
     * {@code PrimaryChain} JSON parser. Stateless.
     *
     * @see PrimaryChain#PARSER
     */
    public static class Parser implements JsonEntityParser<PrimaryChain> {

      @Override
      public JSONObject injectEntity(PrimaryChain pc, JSONObject jObj) {
        jObj.put(CHAIN_URI_KEY, pc.chainUri().toString());
        jObj.put(ROWS_KEY, (long) pc.rows());
        return jObj;
      }

      @Override
      public PrimaryChain toEntity(JSONObject jObj) throws JsonParsingException {
        URI chainUri = parseUri(JsonUtils.getString(jObj, CHAIN_URI_KEY, true));
        int rows = JsonUtils.getInt(jObj, ROWS_KEY);
        return new PrimaryChain(chainUri, rows);
      }

      private URI parseUri(String uriStr) throws JsonParsingException {
        try {
          return URI.create(uriStr);
        } catch (IllegalArgumentException e) {
          throw new JsonParsingException("malformed " + CHAIN_URI_KEY + ": " + uriStr, e);
        }
      }
    }
  }


  // -- JSON parser -----------------------------------------------------------
  //
  // 'primary_rows' is serialized as a [{"chain_uri":.., "rows":N}, ..] array
  // -- the same shape PrimaryChain.PARSER already produces for a discovered
  // PrimaryChain -- reused here purely as a wire format for the constructor's
  // primaryRows lookup map, not for the (never-serialized) discovered list
  // ReceiptShape#primaryChains() returns.

  /**
   * {@code ReceiptShape} JSON parser. Stateless.
   *
   * @see ReceiptShape#PARSER
   */
  public static class Parser implements JsonEntityParser<ReceiptShape> {

    @Override
    public JSONObject injectEntity(ReceiptShape shape, JSONObject jObj) {
      jObj.put(RELATIONS_KEY, RowRelation.PARSER.toJsonArray(shape.relations()));
      if (!shape.primaryRows.isEmpty()) {
        List<PrimaryChain> entries = new ArrayList<>(shape.primaryRows.size());
        for (var e : shape.primaryRows.entrySet())
          entries.add(new PrimaryChain(e.getKey(), e.getValue()));
        jObj.put(PRIMARY_ROWS_KEY, PrimaryChain.PARSER.toJsonArray(entries));
      }
      return jObj;
    }

    @Override
    public ReceiptShape toEntity(JSONObject jObj) throws JsonParsingException {
      List<RowRelation> relations =
          RowRelation.PARSER.toEntityList(
              JsonUtils.getJsonArray(jObj, RELATIONS_KEY, true));
      if (relations.isEmpty())
        throw new JsonParsingException(
            "empty '%s' array in argument: %s"
            .formatted(RELATIONS_KEY, jObj.toString()));

      JSONArray primaryRowsArr = JsonUtils.getJsonArray(jObj, PRIMARY_ROWS_KEY, false);
      Map<URI, Integer> primaryRows;
      if (primaryRowsArr == null)
        primaryRows = Map.of();
      else {
        Map<URI, Integer> map = new LinkedHashMap<>();
        for (PrimaryChain pc : PrimaryChain.PARSER.toEntityList(primaryRowsArr))
          if (map.put(pc.chainUri(), pc.rows()) != null)
            throw new JsonParsingException(
                "duplicate '%s' entry for chain %s".formatted(PRIMARY_ROWS_KEY, pc.chainUri()));
        primaryRows = map;
      }
      return new ReceiptShape(relations, primaryRows, true);
    }
  }
}
