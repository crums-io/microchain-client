/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.api;

import static io.crums.micro.api.ApiConstants.*;

import java.util.Objects;
import java.util.Optional;

import io.crums.util.json.JsonEntityParser;
import io.crums.util.json.JsonParsingException;
import io.crums.util.json.JsonUtils;
import io.crums.util.json.simple.JSONObject;

/**
 * Public chain metadata from {@code GET /{user}/{chain}/info}.
 *
 * <p>Maps to {@code InfoResponse} in {@code ChainInfoResource}.
 */
public final class ChainInfo {

  public final static Parser PARSER = new Parser();

  private final int ledgerType;
  private final Optional<String> title;
  private final Optional<String> description;
  private final boolean salted;

  /**
   * @param ledgerType  1 = SQL ledger, 2 = log-file ledger
   * @param title       optional human-readable title
   * @param description optional description
   * @param salted      whether this chain's source rows are salted
   */
  public ChainInfo(int ledgerType, Optional<String> title, Optional<String> description, boolean salted) {
    this.ledgerType = ledgerType;
    this.title = Objects.requireNonNull(title, "title");
    this.description = Objects.requireNonNull(description, "description");
    this.salted = salted;
  }

  public int ledgerType()               { return ledgerType; }
  public Optional<String> title()       { return title; }
  public Optional<String> description() { return description; }
  public boolean salted()               { return salted; }

  @Override
  public boolean equals(Object o) {
    if (o == this)
      return true;
    return o instanceof ChainInfo other &&
        ledgerType == other.ledgerType && salted == other.salted &&
        title.equals(other.title) && description.equals(other.description);
  }

  @Override
  public int hashCode() {
    int h = ledgerType;
    h = 31 * h + title.hashCode();
    h = 31 * h + description.hashCode();
    h = 31 * h + Boolean.hashCode(salted);
    return h;
  }

  /**
   * {@code ChainInfo} JSON parser. Stateless.
   * 
   * @see ChainInfo#PARSER
   */
  public static class Parser implements JsonEntityParser<ChainInfo> {

    @Override
    public JSONObject injectEntity(ChainInfo info, JSONObject jObj) {
      jObj.put(LEDGER_TYPE_KEY, (long) info.ledgerType());
      info.title().ifPresent(t -> jObj.put(TITLE_KEY, t));
      info.description().ifPresent(d -> jObj.put(DESCRIPTION_KEY, d));
      jObj.put(SALTED_KEY, info.salted());
      return jObj;
    }

    @Override
    public ChainInfo toEntity(JSONObject jObj) throws JsonParsingException {
      int ledgerType  = JsonUtils.getNumber(jObj, LEDGER_TYPE_KEY, true).intValue();
      var title       = Optional.ofNullable(JsonUtils.getString(jObj, TITLE_KEY,       false));
      var description = Optional.ofNullable(JsonUtils.getString(jObj, DESCRIPTION_KEY, false));
      boolean salted  = JsonUtils.getBoolean(jObj, SALTED_KEY);
      return new ChainInfo(ledgerType, title, description, salted);
    }
  }
}
