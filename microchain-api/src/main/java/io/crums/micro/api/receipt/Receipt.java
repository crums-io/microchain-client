/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.api.receipt;

import static io.crums.micro.api.ApiConstants.*;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import io.crums.util.json.JsonEntityParser;
import io.crums.util.json.JsonParsingException;
import io.crums.util.json.JsonUtils;
import io.crums.util.json.simple.JSONObject;

/**
 * One or more related ledger source-rows, grouped by chain -- the data
 * backing a tamper-evident "receipt" (see the project README's "Tamper-
 * evident receipts" section).
 *
 * <p>A fresh receipt is <em>unanchored</em>: every {@link ChainReceipt} entry's
 * {@link ChainReceipt#state()} is empty. Attaching a commitment path per
 * entry (fetched from each chain's {@code GET /state}, or in one round
 * trip (via the {@code /_verify} endpoint) upgrades it to
 * <em>anchored</em> -- see {@link ChainReceipt}.</p>
 *
 * <p>{@link #shape()} is an independent, optional second kind of extra
 * information a receipt may carry: a claim about how {@link #chains()}
 * relate to one another (see {@link ReceiptShape}), checkable purely
 * against data already in this instance, regardless of who attached it
 * or whether the chains are anchored. A receipt may instead (or also)
 * carry a mere <em>reference</em> to a separately-published shape (e.g.
 * a {@code receipt_shape_uri} element) -- that's a different, URI-based
 * mechanism this class deliberately knows nothing about, same spirit as
 * {@code render_template_uri} (see CLAUDE.md); {@link #shape()} only
 * ever holds an actual, already-resolved {@link ReceiptShape}.</p>
 */
public class Receipt {

  public static final Parser PARSER = new Parser();

  private final List<ChainReceipt> chains;
  private final Optional<ReceiptShape> shape;

  public Receipt(List<ChainReceipt> chains) {
    this(chains, Optional.empty());
  }

  /**
   * @param shape optional relationship claim over {@code chains} -- see
   *              {@link ReceiptShape}
   */
  public Receipt(List<ChainReceipt> chains, Optional<ReceiptShape> shape) {
    if (chains.isEmpty())
      throw new IllegalArgumentException("empty chains");
    // TODO: verify no duplicate chain-URLs
    this.chains = List.copyOf(chains);
    this.shape = Objects.requireNonNull(shape, "shape");
  }

  /** Returns {@code true} iff every chain is anchored. */
  public boolean isFullyAnchored() {
    return chains.stream().allMatch(ChainReceipt::isAnchored);
  }

  /**
   * Returns the list of chain-receipts (source-rows, possibly anchored
   * (annotated) with chain-proofs).
   * 
   * @return not empty
   */
  public final List<ChainReceipt> chains() {
    return chains;
  }

  /** Optional relationship claim over {@link #chains()} -- see {@link ReceiptShape}. */
  public final Optional<ReceiptShape> shape() {
    return shape;
  }

  /** Per {@link List#equals(Object)}: order-sensitive -- two receipts holding the same
   *  {@link ChainReceipt} entries (and the same {@link #shape()}) in a different order
   *  are not equal. */
  @Override
  public boolean equals(Object o) {
    if (this == o)
      return true;
    if (!(o instanceof Receipt other))
      return false;
    return chains.equals(other.chains) && shape.equals(other.shape);
  }

  /** Consistent with {@link #equals(Object)}. */
  @Override
  public int hashCode() {
    return 31 * chains.hashCode() + shape.hashCode();
  }


  // -- JSON parser -----------------------------------------------------------

  /** JSON {@link Receipt} parser. */
  public static class Parser implements JsonEntityParser<Receipt> {

    @Override
    public JSONObject injectEntity(Receipt receipt, JSONObject jObj) {
      jObj.put(CHAINS_KEY, ChainReceipt.PARSER.toJsonArray(receipt.chains()));
      receipt.shape().ifPresent(s -> jObj.put(SHAPE_KEY, ReceiptShape.PARSER.toJsonObject(s)));
      return jObj;
    }

    @Override
    public Receipt toEntity(JSONObject jObj) throws JsonParsingException {
      List<ChainReceipt> chains =
          ChainReceipt.PARSER.toEntityList(JsonUtils.getJsonArray(jObj, CHAINS_KEY, true));
      Optional<ReceiptShape> shape =
          Optional.ofNullable(ReceiptShape.PARSER.parseIfPresent(jObj, SHAPE_KEY));
      return new Receipt(chains, shape);
    }
  }
}
