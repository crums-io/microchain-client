/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.api.receipt;

import static io.crums.micro.api.ApiConstants.*;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import io.crums.util.json.JsonEntityParser;
import io.crums.util.json.JsonParsingException;
import io.crums.util.json.JsonUtils;
import io.crums.util.json.simple.JSONArray;
import io.crums.util.json.simple.JSONObject;

/**
 * One row-selection step in a {@link ReceiptGeneratorTemplate}. Names the
 * local ledger to query ({@link #alias()} -- a lookup key into the local
 * config file's {@code chains} object, not necessarily a real table or
 * view name) and how to bind its {@code where} clause.
 *
 * <p>{@code where} is ordinary SQL -- the same shape {@code mchain rows
 * --where} accepts, with zero or more {@code ?} placeholders. {@code args}
 * supplies one value per {@code ?}, each either {@code ROW_NO(:alias)}
 * (the row number of the single row an earlier step already selected for
 * {@code alias}) or {@code :alias.column} (a named column's value from
 * that same row); {@code alias} must name an earlier step in the same
 * template, and both forms resolve to "no value" (zero rows for this
 * step, never an error) unless that earlier step selected exactly one
 * row.</p>
 *
 * <p>Only the first step may omit {@code args}: every {@code ?} in its
 * {@code where} (or, absent a {@code where}, the single caller-supplied
 * input) binds directly to the caller's generation-time inputs, and it
 * must select exactly one row, since every later step traces back to it.</p>
 *
 * <p>{@link #chainUri()} starts absent and is filled in later, via {@link
 * #withChainUri(URI)}, once {@link #alias()} has actually been resolved
 * against a {@code LocalConfig} -- never parsed from or written to JSON,
 * so a template's persisted form stays alias-only and reusable across
 * configs with different alias-to-URL bindings.</p>
 */
public final class LedgerRowSelector {

  public final static Parser PARSER = new Parser();

  private final String alias;
  private final Optional<String> where;
  private final List<String> args;
  private final Optional<URI> chainUri;

  /**
   * @param alias local alias, matching a key under the local config file's
   *              {@code chains} object
   * @param where SQL WHERE predicate (no leading {@code WHERE} keyword
   *              required); absent only for the first step, meaning "look
   *              up by row number directly"
   * @param args  one derivation expression per {@code ?} in {@code where};
   *              empty when {@code where} is absent, or (first step only)
   *              when every {@code ?} binds to a caller-supplied input
   */
  public LedgerRowSelector(String alias, Optional<String> where, List<String> args) {
    this(alias, where, args, Optional.empty());
  }

  private LedgerRowSelector(
      String alias, Optional<String> where, List<String> args, Optional<URI> chainUri) {
    this.alias = Objects.requireNonNull(alias, "alias");
    this.where = Objects.requireNonNull(where, "where");
    this.args = List.copyOf(args);
    this.chainUri = Objects.requireNonNull(chainUri, "chainUri");
  }

  public String alias()           { return alias; }
  public Optional<String> where() { return where; }
  public List<String> args()      { return args; }

  /** @see #withChainUri(URI) */
  public Optional<URI> chainUri() { return chainUri; }

  /** Returns a copy with {@link #alias()} resolved to {@code uri}. */
  public LedgerRowSelector withChainUri(URI uri) {
    return new LedgerRowSelector(
        alias, where, args, Optional.of(Objects.requireNonNull(uri, "uri")));
  }

  @Override
  public boolean equals(Object o) {
    if (o == this)
      return true;
    return o instanceof LedgerRowSelector other &&
        alias.equals(other.alias) && where.equals(other.where) && args.equals(other.args) &&
        chainUri.equals(other.chainUri);
  }

  @Override
  public int hashCode() {
    int h = alias.hashCode();
    h = 31 * h + where.hashCode();
    h = 31 * h + args.hashCode();
    h = 31 * h + chainUri.hashCode();
    return h;
  }


  // -- JSON parser -----------------------------------------------------------

  /**
   * {@code LedgerRowSelector} JSON parser. Stateless.
   *
   * @see LedgerRowSelector#PARSER
   */
  public static class Parser implements JsonEntityParser<LedgerRowSelector> {

    @Override
    public JSONObject injectEntity(LedgerRowSelector sel, JSONObject jObj) {
      jObj.put(ALIAS_KEY, sel.alias());
      sel.where().ifPresent(w -> jObj.put(WHERE_KEY, w));
      if (!sel.args().isEmpty()) {
        JSONArray arr = new JSONArray(sel.args().size());
        arr.addAll(sel.args());
        jObj.put(ARGS_KEY, arr);
      }
      return jObj;
    }

    @Override
    public LedgerRowSelector toEntity(JSONObject jObj) throws JsonParsingException {
      String alias = JsonUtils.getString(jObj, ALIAS_KEY, true);
      Optional<String> where = Optional.ofNullable(
          JsonUtils.getString(jObj, WHERE_KEY, false));

      List<String> args = List.of();
      JSONArray argsArr = JsonUtils.getJsonArray(jObj, ARGS_KEY, false);
      if (argsArr != null) {
        var list = new ArrayList<String>(argsArr.size());
        for (Object o : argsArr) list.add(String.valueOf(o));
        args = list;
      }

      return new LedgerRowSelector(alias, where, args);
    }
  }
}
