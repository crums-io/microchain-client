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
 * A named, reusable recipe for generating a {@link Receipt}. An ordered
 * list of {@link LedgerRowSelector}s, the first of which is the "driver"
 * fed directly by the caller's generation-time inputs, with every later
 * step deriving its own bound values from a row already selected by an
 * earlier step. See {@link LedgerRowSelector} for the full binding rules.
 *
 * <p>Declared under a local config file's {@code receipt_templates} object,
 * keyed by template name:</p>
 * <pre>{@code
 * {
 *   "receipt_templates": {
 *     "order-receipt": {
 *       "chains": [
 *         { "alias": "orders" },
 *         { "alias": "order_items", "where": "order_id = ?", "args": ["ROW_NO(:orders)"] },
 *         { "alias": "customers",   "where": "customer_id = ?", "args": [":orders.customer_id"] }
 *       ]
 *     }
 *   }
 * }
 * }</pre>
 */
public final class ReceiptGeneratorTemplate {

  public final static Parser PARSER = new Parser();

  private final List<LedgerRowSelector> selectors;

  /** @param selectors the template's row-selection steps, in resolution order */
  public ReceiptGeneratorTemplate(List<LedgerRowSelector> selectors) {
    this.selectors = List.copyOf(selectors);
    if (this.selectors.isEmpty())
      throw new IllegalArgumentException("a receipt template must declare at least one selector");
  }

  public List<LedgerRowSelector> selectors() { return selectors; }

  @Override
  public boolean equals(Object o) {
    return o == this || o instanceof ReceiptGeneratorTemplate other && selectors.equals(other.selectors);
  }

  @Override
  public int hashCode() {
    return selectors.hashCode();
  }


  // -- JSON parser -----------------------------------------------------------

  /**
   * {@code ReceiptGeneratorTemplate} JSON parser. Stateless.
   *
   * @see ReceiptGeneratorTemplate#PARSER
   */
  public static class Parser implements JsonEntityParser<ReceiptGeneratorTemplate> {

    @Override
    public JSONObject injectEntity(ReceiptGeneratorTemplate tmpl, JSONObject jObj) {
      jObj.put(CHAINS_KEY, LedgerRowSelector.PARSER.toJsonArray(tmpl.selectors()));
      return jObj;
    }

    @Override
    public ReceiptGeneratorTemplate toEntity(JSONObject jObj) throws JsonParsingException {
      List<LedgerRowSelector> selectors =
          LedgerRowSelector.PARSER.toEntityList(JsonUtils.getJsonArray(jObj, CHAINS_KEY, true));
      return new ReceiptGeneratorTemplate(selectors);
    }
  }
}
