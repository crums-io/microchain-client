/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.api.receipt;

import static io.crums.micro.api.ApiConstants.*;
import static io.crums.sldg.src.SharedConstants.HASH_WIDTH;

import java.net.URI;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;

import io.crums.sldg.src.Cell;
import io.crums.sldg.src.DataType;
import io.crums.sldg.src.SourceRow;
import io.crums.util.json.JsonEntityParser;
import io.crums.util.json.JsonParsingException;
import io.crums.util.json.JsonUtils;
import io.crums.util.json.simple.JSONObject;

/**
 * One relationship predicate within a {@link ReceiptShape}. Declares
 * that the single row already resolved for the chain identified by
 * {@link #chainUri()} -- at {@link #cellIndex()}, or that row's own row
 * number when {@link #byRowNo()} -- has a value that compares (via
 * {@link #op()}) to the value {@link #arg()} derives from another
 * chain's revealed row.
 *
 * <p>The public-safe counterpart to {@link LedgerRowSelector}'s SQL {@code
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
 * {@code LedgerRowSelector} {@code args[i]} expression, restricted to the same
 * two forms that already exist there: a referenced chain's row number
 * ({@link RowNoRef}), or one of its cells ({@link CellRef}).</p>
 */
public final class RowRelation {

  public final static Parser PARSER = new Parser();

  private final URI chainUri;
  private final int cellIndex;
  private final BindOp op;
  private final ArgRef arg;

  /**
   * @param chainUri  identifies the chain entry this predicate
   *                   constrains -- matched against a {@code Receipt}'s
   *                   {@code chains()} by {@link ChainReceipt#chainUri()}
   * @param cellIndex index into that entry's single resolved row's
   *                  {@code cells()}; -1 means the row's row-no.
   */
  public RowRelation(URI chainUri, int cellIndex, BindOp op, ArgRef arg) {
    Objects.requireNonNull(chainUri, "chainUri");
    if (cellIndex < -1)
      throw new IllegalArgumentException("cellIndex: " + cellIndex);
    Objects.requireNonNull(op, "op");
    Objects.requireNonNull(arg, "arg");
    this.chainUri = chainUri;
    this.cellIndex = cellIndex;
    this.op = op;
    this.arg = arg;
  }

  /**
   * Returns URI of the chain whose [source] rows this relation constrains.
   *
   * @see #refChainUris()
   */
  public URI chainUri()  { return chainUri; }

  /** Index into the resolved row's {@code cells()}, or {@code -1} -- see {@link #byRowNo()}. */
  public int cellIndex() { return cellIndex; }

  /** {@code true} iff this relation compares against the chain's own row number, not one of its cells. */
  public boolean byRowNo() {
    return cellIndex == -1;
  }

  /** {@code true} iff this relation compares against one of the chain's cells, not its row number. */
  public boolean byCellIndex() {
    return cellIndex >= 0;
  }
  public BindOp op()     { return op; }
  public ArgRef arg()    { return arg; }


  /**
   * Returns the URIs of the chain(s) this relation references. Presently
   * always a singleton ({@link #arg()} is single-chain), but the plural
   * form is the stable surface {@link ReceiptShape} builds on, so it need
   * not change if {@link ArgRef} ever grows a compound form spanning more
   * than one chain.
   *
   * @return {@code List.of(arg().chainUri())}
   * @see ArgRef#chainUri()
   */
  public List<URI> refChainUris() {
    return List.of(arg.chainUri());
  }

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


  /**
   * A ledger cell or row no. Instances are used as both left- and
   * right-hand args when evaluating a {@link BindOp} between rows from
   * different ledgers -- unifying a ledger's row number with its other
   * columns (cells) under one comparable type.
   *
   * <h2>Why unify the two</h2>
   * <p>
   * Unlike a ledger's other columns, {@link SourceRow} treats a row's own
   * number differently from its cells: a row's number is never a
   * redactable property of the row, and the model allows a ledger's row
   * number to be derived directly from an SQL table's primary key (or any
   * monotonically ascending sequence -- gaps become <em>null</em> rows).
   * When a row number is derived from a primary key this way, a
   * primary-key/foreign-key relationship between two tables is really a
   * row-number comparison, not a comparison against some displayed
   * column -- see {@link RowRelation#byRowNo()}. {@code CellOrRowNo} is
   * what lets {@link BindOp#eval(CellOrRowNo, CellOrRowNo)} compare
   * either side uniformly, whichever form it turns out to be.
   * </p>
   *
   * @see #cell()
   * @see BindOp#eval(CellOrRowNo, CellOrRowNo)
   */
  public final static class CellOrRowNo {

    /**
     * Creates and returns a hash-comparison instance. The
     * given argument is not positionally modified. The present use case is
     * for the commitment-hash of a row in another chain.
     * 
     * @param hash 32-byte hash (do not modify, not copied)
     * 
     * @return  an instance with a cell of type {@linkplain DataType#HASH} and
     *          given {@code hash} value.
     */
    public static CellOrRowNo ofHash(ByteBuffer hash) {
      if (hash.remaining() != HASH_WIDTH)
        throw new IllegalArgumentException(
            "expected %d bytes (actual given %d)"
            .formatted(HASH_WIDTH, hash.remaining()));
      byte[] bytes = new byte[HASH_WIDTH];
      hash.get(hash.position(), bytes);
      Cell cell =
          new Cell.UnsaltedReveal(DataType.HASH, ByteBuffer.wrap(bytes));
      return new CellOrRowNo(cell);
    }

    private final Cell cell;
    private final long rowNo;


    /** Creates a cell instance. */
    public CellOrRowNo(Cell cell) {
      this.cell = Objects.requireNonNull(cell);
      this.rowNo = 0L;
    }

    /** Creates a row-number instance. */
    public CellOrRowNo(long rowNo) {
      if (rowNo <= 0L)
        throw new IllegalArgumentException("rowNo: " + rowNo);
      var buffer = ByteBuffer.allocate(8).putLong(rowNo).flip();
      this.cell = new Cell.UnsaltedReveal(DataType.LONG, buffer);
      this.rowNo = rowNo;
    }


    /**
     * Returns {@code true} iff the underlying cell is redacted. A
     * row-number-wrapped instance (see {@link #isRowNo()}) is never
     * redacted -- it's a synthetic, always-revealed cell, not a row's
     * actual, possibly-redacted column value.
     */
    public boolean isRedacted() {
      return cell.isRedacted();
    }


    /** Returns {@code cell().hasData()}. */
    public boolean hasData() {
      return cell.hasData();
    }


    /**
     * Returns the data type. Row no.s are of type {@linkplain DataType#LONG}.
     * Note, the return value is only meaningful if {@link #hasData()} returns
     * {@code true}. (By convention, every redacted cell is a of type
     * {@linkplain DataType#HASH}, but since redaction loses type information,
     * the chosen return value is somewhat arbitrary.)
     */
    public DataType dataType() {
      return cell.dataType();
    }


    /**
     * Returns {@code true}, iff this is a wrapped row no.
     * 
     * @see #rowNo()
     */
    public boolean isRowNo() {
      return rowNo != 0L;
    }

    /**
     * Returns the row no.
     * 
     * @throws NoSuchElementException if {@link #isRowNo()} returns {@code false}
     */
    public long rowNo() throws NoSuchElementException {
      if (rowNo == 0L)
        throw new NoSuchElementException();
      return rowNo;
    }

    /** 
     * Returns the cell, or the row number wrapped as a cell.
     * When it's a wrapped row no., the cell is unsalted
     * and of type {@linkplain DataType#LONG} with value &ge; 1. 
     */
    public Cell cell() {
      return cell;
    }



    /**
     * Record-like equality semanitcs. (Not exercised anywhere in this codebase.)
     * @return {@code o instanceof CellOrRowNo other && other.cell().equals(cell())}
     */
    @Override 
    public boolean equals(Object o) {
      if (o == this)
        return true;
      if (o instanceof CellOrRowNo other) {
        if (rowNo != other.rowNo)
          return false;
        if (rowNo != 0L)
          return true;
        return other.cell.equals(cell);
      }
      return false;
    }

    /** Consistent with {@link #equals(Object)}. */
    @Override
    public int hashCode() {
      return rowNo == 0 ? cell.hash().limit(8).hashCode() : Long.hashCode(rowNo);
    }
  }

  /**
   * Binding op for a "cell" from a {@linkplain RowRelation#chainUri()
   * relation's chain} to a cell or row in another chain. 
   * This models foreign-key/primary-key relationships in SQL, but is more
   * flexible.
   *
   * @see BindOp#eval(CellOrRowNo, CellOrRowNo)
   */
  public enum BindOp {
    /**
     * Cell <em>values</em> are equal.
     * <br/>Symbol: {@code "="}.
     */
    EQ("="),
    /**
     * Value in <em>left</em> cell equals <em>right</em> {@linkplain Cell#hash() cell hash}.
     * <br/>Symbol: {@code "=H"}.
     */
    EQ_H("=H"),
    /**
     * Value in <em>left</em> cell equals the (skipledger) commitment hash of a row
     * in another chain.
     * <br/>Symbol: {@code "=C"}.
     */
    EQ_C("=C");

    private final String symbol;

    private BindOp(String symbol) {
      this.symbol = symbol;
    }

    /**
     * Returns this op's symbol. Used in JSON.
     * 
     * @see #forSymbol(String)
     */
    public String symbol() {
      return symbol;
    }

    /**
     * Evaluates this operator between {@code left} and {@code right}.
     * Either side may be an actual cell or a wrapped row number (see
     * {@link RowRelation#byRowNo()}) -- compared uniformly, since {@link
     * CellOrRowNo} doesn't distinguish the two beyond {@link
     * CellOrRowNo#isRowNo()}. A redacted or {@code NULL} cell on either
     * side is hardened to {@code false} rather than merely "unresolved":
     * treating redaction that way would let two otherwise-unrelated
     * receipts be stitched into a forged one, simply by redacting
     * whichever relationship cell would have disproved the join.
     */
    public boolean eval(CellOrRowNo left, CellOrRowNo right) {
      if (left.isRedacted() && right.isRedacted())
          return false;
      if (left.dataType().isNull() || right.dataType().isNull())
        return false;
      return switch (this) {
      case EQ -> equalValues(left, right);
      case EQ_H -> hashOfCell(left.cell(), right.cell());
      case EQ_C -> left.dataType().isHash() && equalValues(left, right);
      };
    }

    private boolean equalValues(CellOrRowNo left, CellOrRowNo right) {
      return left.cell().equalValue(right.cell());
    }
    
    private boolean hashOfCell(Cell left, Cell right) {
      return
          left.hasData() &&
          left.dataType().isHash() &&
          left.data().equals(right.hash());
    }


    /**
     * Returns the instance with the given {@code symbol}.
     * 
     * @see #symbol()
     */
    public static BindOp forSymbol(String symbol)
        throws IllegalArgumentException {
      for (var op : values()) {
        if (op.symbol.equals(symbol))
          return op;
      }
      throw new IllegalArgumentException(
          "unknown symbol (in quotes): '%s'".formatted(symbol));
    }
  }

  /**
   * How {@link #arg()} derives its value. Both forms are keyed by chain
   * identity -- see {@link LedgerRowSelector}'s {@code ROW_NO(:alias)} /
   * {@code :alias.column} forms, which these mirror.
   */
  public sealed interface ArgRef permits RowNoRef, CellRef {
    URI chainUri();
  }

  /** Mirrors {@code ROW_NO(:alias)}: the referenced chain's single resolved row's own row number. */
  public final static class RowNoRef implements ArgRef {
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
  public final static class CellRef implements ArgRef {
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
   * JSON {@link RowRelation} parser. {@code arg} is {@code {"chain_uri":
   * "..."}} for a {@link RowNoRef}, or {@code {"chain_uri": "...",
   * "cell_index": M}} for a {@link CellRef} -- presence of {@code
   * cell_index} alone disambiguates the two; no separate type tag is
   * needed.
   */
  public static class Parser implements JsonEntityParser<RowRelation> {

    @Override
    public JSONObject injectEntity(RowRelation rel, JSONObject jObj) {
      jObj.put(CHAIN_URI_KEY, rel.chainUri().toString());
      jObj.put(CELL_INDEX_KEY, rel.cellIndex());
      jObj.put(OP_KEY, rel.op().symbol());
      jObj.put(ARG_KEY, injectArg(rel.arg(), new JSONObject()));
      return jObj;
    }

    private JSONObject injectArg(ArgRef arg, JSONObject jObj) {
      jObj.put(CHAIN_URI_KEY, arg.chainUri().toString());
      if (arg instanceof CellRef c)
        jObj.put(CELL_INDEX_KEY, c.cellIndex());
      return jObj;
    }

    @Override
    public RowRelation toEntity(JSONObject jObj) throws JsonParsingException {
      URI chainUri = parseUri(JsonUtils.getString(jObj, CHAIN_URI_KEY, true));
      int cellIndex = JsonUtils.getInt(jObj, CELL_INDEX_KEY);
      BindOp op = BindOp.forSymbol(JsonUtils.getString(jObj, OP_KEY, true));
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
