/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.api.receipt;

import static io.crums.micro.api.ApiConstants.*;

import java.util.List;

import io.crums.util.json.JsonEntityParser;
import io.crums.util.json.JsonParsingException;
import io.crums.util.json.JsonUtils;
import io.crums.util.json.simple.JSONObject;

/**
 * An ordered set of {@link RowRelation}s declaring how the chain entries
 * of a {@code Receipt} with this shape relate to one another -- the
 * public, publishable, index-based counterpart to a {@link
 * ReceiptGeneratorTemplate}'s {@code chains()} list. Where a {@code
 * ReceiptGeneratorTemplate} is a local, never-published recipe for
 * <em>selecting</em> rows (keyed by alias and SQL column name, meaningful
 * only against one user's own local config), a {@code ReceiptShape} is
 * the same relationships expressed in terms that are meaningful -- and
 * mechanically checkable -- against an already-concrete {@code Receipt}
 * that holds no trace of either: a chain's own {@code chainUri} (see
 * {@link RowRelation}), and cell position within a row already revealed
 * in that receipt.
 *
 * <p>Because every piece of data a {@link RowRelation} needs is already
 * present in the {@code Receipt} itself (each chain entry's revealed
 * {@code SourceRow}s), verifying a shape against a receipt requires
 * nothing beyond the receipt's own bytes -- no database, no schema, and
 * no trust in whoever produced either the receipt or the shape: a
 * verifier either can or can't re-derive each relation's truth from data
 * already anchored elsewhere. A referenced cell that isn't revealed in a
 * given receipt (redacted) makes that one relation unverifiable, not
 * false -- callers should expect a verifier to report such relations
 * separately rather than treat them as violations.</p>
 */
public final class ReceiptShape {

  public static final Parser PARSER = new Parser();

  private final List<RowRelation> relations;

  /**
   * @param relations this shape's relations, in no particular required
   *                   order (unlike {@link ReceiptGeneratorTemplate#chains()},
   *                   nothing here is resolved sequentially)
   */
  public ReceiptShape(List<RowRelation> relations) {
    this.relations = List.copyOf(relations);
  }

  public List<RowRelation> relations() { return relations; }

  @Override
  public boolean equals(Object o) {
    return o == this || o instanceof ReceiptShape other && relations.equals(other.relations);
  }

  @Override
  public int hashCode() {
    return relations.hashCode();
  }


  // -- JSON parser -----------------------------------------------------------

  public static class Parser implements JsonEntityParser<ReceiptShape> {

    @Override
    public JSONObject injectEntity(ReceiptShape shape, JSONObject jObj) {
      jObj.put(RELATIONS_KEY, RowRelation.PARSER.toJsonArray(shape.relations()));
      return jObj;
    }

    @Override
    public ReceiptShape toEntity(JSONObject jObj) throws JsonParsingException {
      List<RowRelation> relations =
          RowRelation.PARSER.toEntityList(JsonUtils.getJsonArray(jObj, RELATIONS_KEY, true));
      return new ReceiptShape(relations);
    }
  }
}
