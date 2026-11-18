/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.api.receipt;

import static io.crums.micro.api.ApiConstants.*;

import java.net.URI;
import java.util.Objects;

import io.crums.util.json.JsonEntityParser;
import io.crums.util.json.JsonParsingException;
import io.crums.util.json.JsonUtils;
import io.crums.util.json.simple.JSONObject;

/**
 * One relationship predicate within a {@link ReceiptShape}: declares that
 * the single row already resolved for the chain identified by {@link
 * #chainUri()} has, at {@link #cellIndex()}, a value that compares (via
 * {@link #op()}) to the value {@link #arg()} derives from another
 * chain's revealed row.
 *
 * <p>The public-safe counterpart to {@link RowSelector}'s SQL {@code
 * where}/{@code args}: a local alias and column name are neither public
 * nor stable enough to publish (see {@link ReceiptShape}), so {@code
 * chainUri}/{@code cellIndex} replace them -- the same chain identifier
 * {@link ChainReceipt#chainUri()} carries, and a cell position within
 * that chain entry's single resolved row's {@code cells()}. A chain's
 * {@code chainUri} is how a {@link ReceiptShape} binds to the {@code
 * Receipt} it's checked against, rather than relying on {@code
 * Receipt#chains()}' incidental list order -- the same reason {@code
 * Receipt}'s constructor is meant to reject duplicate chain URIs, which
 * is what keeps this lookup unambiguous. {@link ArgRef} replaces one
 * {@code RowSelector} {@code args[i]} expression, restricted to the same
 * two forms that already exist there: a referenced chain's row number
 * ({@link RowNoRef}), or one of its cells ({@link CellRef}).</p>
 */
public final class RowRelation {

  public static final Parser PARSER = new Parser();

  private final URI chainUri;
  private final int cellIndex;
  private final Op op;
  private final ArgRef arg;

  /**
   * @param chainUri  identifies the chain entry this predicate
   *                   constrains -- matched against a {@code Receipt}'s
   *                   {@code chains()} by {@link ChainReceipt#chainUri()}
   * @param cellIndex index into that entry's single resolved row's
   *                  {@code cells()}
   */
  public RowRelation(URI chainUri, int cellIndex, Op op, ArgRef arg) {
    Objects.requireNonNull(chainUri, "chainUri");
    if (cellIndex < 0)
      throw new IllegalArgumentException("negative cellIndex: " + cellIndex);
    Objects.requireNonNull(op, "op");
    Objects.requireNonNull(arg, "arg");
    this.chainUri = chainUri;
    this.cellIndex = cellIndex;
    this.op = op;
    this.arg = arg;
  }

  public URI chainUri()  { return chainUri; }
  public int cellIndex() { return cellIndex; }
  public Op op()         { return op; }
  public ArgRef arg()    { return arg; }

  @Override
  public boolean equals(Object o) {
    if (o == this)
      return true;
    return o instanceof RowRelation other &&
        chainUri.equals(other.chainUri) && cellIndex == other.cellIndex &&
        op == other.op && arg.equals(other.arg);
  }

  @Override
  public int hashCode() {
    int h = chainUri.hashCode();
    h = 31 * h + cellIndex;
    h = 31 * h + op.hashCode();
    h = 31 * h + arg.hashCode();
    return h;
  }

  /** Comparison operator -- the same set {@link RowSelector}'s opaque SQL {@code where} already allows. */
  public enum Op {
    EQ("="), NE("!="), LT("<"), LE("<="), GT(">"), GE(">=");

    private final String symbol;

    Op(String symbol) { this.symbol = symbol; }

    public String symbol() { return symbol; }

    public static Op fromSymbol(String symbol) {
      for (Op op : values())
        if (op.symbol.equals(symbol))
          return op;
      throw new IllegalArgumentException("unrecognized operator: '" + symbol + "'");
    }
  }

  /**
   * The value {@link #arg()} derives, both forms keyed by chain identity
   * -- see {@link RowSelector}'s {@code ROW_NO(:alias)} / {@code
   * :alias.column} forms, which these mirror.
   */
  public sealed interface ArgRef permits RowNoRef, CellRef {
    URI chainUri();
  }

  /** Mirrors {@code ROW_NO(:alias)}: the referenced chain's single resolved row's own row number. */
  public static final class RowNoRef implements ArgRef {
    private final URI chainUri;

    public RowNoRef(URI chainUri) {
      this.chainUri = Objects.requireNonNull(chainUri, "chainUri");
    }

    @Override
    public URI chainUri() { return chainUri; }

    @Override
    public boolean equals(Object o) {
      return o == this || o instanceof RowNoRef other && chainUri.equals(other.chainUri);
    }

    @Override
    public int hashCode() { return chainUri.hashCode(); }
  }

  /** Mirrors {@code :alias.column}: one of the referenced chain's single resolved row's cells. */
  public static final class CellRef implements ArgRef {
    private final URI chainUri;
    private final int cellIndex;

    public CellRef(URI chainUri, int cellIndex) {
      this.chainUri = Objects.requireNonNull(chainUri, "chainUri");
      if (cellIndex < 0)
        throw new IllegalArgumentException("negative cellIndex: " + cellIndex);
      this.cellIndex = cellIndex;
    }

    @Override
    public URI chainUri()  { return chainUri; }
    public int cellIndex() { return cellIndex; }

    @Override
    public boolean equals(Object o) {
      return o == this ||
          o instanceof CellRef other &&
          chainUri.equals(other.chainUri) && cellIndex == other.cellIndex;
    }

    @Override
    public int hashCode() { return 31 * chainUri.hashCode() + cellIndex; }
  }


  // -- JSON parser -----------------------------------------------------------

  /**
   * {@code arg} is {@code {"chain_uri": "..."}} for a {@link RowNoRef},
   * or {@code {"chain_uri": "...", "cell_index": M}} for a {@link
   * CellRef} -- presence of {@code cell_index} alone disambiguates the
   * two; no separate type tag is needed.
   */
  public static class Parser implements JsonEntityParser<RowRelation> {

    @Override
    public JSONObject injectEntity(RowRelation rel, JSONObject jObj) {
      jObj.put(CHAIN_URI_KEY, rel.chainUri().toString());
      jObj.put(CELL_INDEX_KEY, (long) rel.cellIndex());
      jObj.put(OP_KEY, rel.op().symbol());
      jObj.put(ARG_KEY, injectArg(rel.arg(), new JSONObject()));
      return jObj;
    }

    private JSONObject injectArg(ArgRef arg, JSONObject jObj) {
      jObj.put(CHAIN_URI_KEY, arg.chainUri().toString());
      if (arg instanceof CellRef c)
        jObj.put(CELL_INDEX_KEY, (long) c.cellIndex());
      return jObj;
    }

    @Override
    public RowRelation toEntity(JSONObject jObj) throws JsonParsingException {
      URI chainUri = parseUri(JsonUtils.getString(jObj, CHAIN_URI_KEY, true));
      int cellIndex = JsonUtils.getInt(jObj, CELL_INDEX_KEY);
      Op op = Op.fromSymbol(JsonUtils.getString(jObj, OP_KEY, true));
      ArgRef arg = toArg(JsonUtils.getJsonObject(jObj, ARG_KEY, true));
      return new RowRelation(chainUri, cellIndex, op, arg);
    }

    private ArgRef toArg(JSONObject jObj) throws JsonParsingException {
      URI chainUri = parseUri(JsonUtils.getString(jObj, CHAIN_URI_KEY, true));
      return jObj.containsKey(CELL_INDEX_KEY)
          ? new CellRef(chainUri, JsonUtils.getInt(jObj, CELL_INDEX_KEY))
          : new RowNoRef(chainUri);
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
