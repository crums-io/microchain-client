/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.api;

import io.crums.sldg.src.json.EpochSeedParser;

/** JSON field name constants shared across all microchain REST API entities. */
public class ApiConstants {

  // /{user}/{chain}/sql-config
  public final static String BY_NO_QUERY_KEY       = "by_no_query";
  public final static String ROW_COUNT_QUERY_KEY   = "row_count_query";
  public final static String JDBC_URL_KEY          = "jdbc_url";
  public final static String JDBC_DRIVER_CLASS_KEY = "jdbc_driver_class";
  public final static String JDBC_DRIVER_JAR_KEY   = "jdbc_driver_jar";
  public final static String JDBC_PROPS_KEY        = "jdbc_props";
  public final static String TIMEZONE_KEY          = "timezone";
  public final static String DEFAULT_LAG_KEY       = "default_lag";

  // /{user}/{chain}/info
  public final static String LEDGER_TYPE_KEY  = "ledger_type";
  public final static String TITLE_KEY        = "title";
  public final static String DESCRIPTION_KEY  = "description";
  public final static String SALTED_KEY       = "salted";

  // /{user}/{chain}/salts  (owned by EpochSeedParser)
  public final static String SEED_START_KEY = EpochSeedParser.SEED_START_KEY;
  public final static String SEED_KEY       = EpochSeedParser.SEED_KEY;

  // /{user}/{chain}/commit
  public final static String START_ROW_KEY    = "start_row";
  public final static String INPUT_HASHES_KEY = "input_hashes";
  public final static String ROW_COUNT_KEY    = "row_count";

  // local config file
  public final static String CHAIN_URL_KEY    = "chain_url";
  public final static String ACCESS_TOKEN_KEY = "access_token";
  public final static String SALTS_KEY        = "salts";

  // local config file -- 'chains' object and shared-default URL prefix
  public final static String CHAINS_KEY         = "chains";
  public final static String BASE_CHAIN_URL_KEY = "base_chain_url";

  // local config file -- 'receipt_templates' object
  public final static String RECEIPT_TEMPLATES_KEY = "receipt_templates";
  public final static String ALIAS_KEY             = "alias";
  public final static String WHERE_KEY             = "where";
  public final static String ARGS_KEY              = "args";

  // receipt JSON (unanchored and anchored)
  public final static String ROWS_KEY  = "rows";
  public final static String STATE_KEY = "state";

  // ReceiptShape / RowRelation JSON -- the public counterpart to the
  // local-config-only 'chain'/'where'/'args' above. Reuses CHAIN_URI_KEY
  // (below) rather than a second chain-identifying key.
  public final static String RELATIONS_KEY   = "relations";
  public final static String CELL_INDEX_KEY  = "cell_index";
  public final static String OP_KEY          = "op";
  public final static String ARG_KEY         = "arg";
  public final static String PRIMARY_ROWS_KEY = "primary_rows";

  // Receipt JSON -- optional cross-chain relationship claim over 'chains'
  public final static String SHAPE_KEY = "shape";

  // ChainReceipt JSON -- distinct from CHAIN_URL_KEY (local config file):
  // a ChainReceipt's identifier need not be an http(s) URL.
  public final static String CHAIN_URI_KEY = "chain_uri";

  // Named/versioned/immutable publish pattern -- shared by /{user}/_receipt_templates
  // and /{user}/_receipt_shapes (the two currently use this identical shape).
  public final static String NAME_KEY         = "name";
  public final static String CONTENT_KEY      = "content";
  public final static String VERSION_KEY      = "version";
  public final static String CHAIN_ROW_KEY    = "chain_row_number";
  public final static String PUBLISHED_AT_KEY = "published_at";
  // publish request only, never returned: a Receipt the server must check
  // the submitted content against (render it, for a template; validate
  // well-formedness against it, for a shape) before accepting it
  public final static String TEST_RECEIPT_KEY = "test_receipt";

  // /{user}/_receipt_templates only -- the content-addressable store key;
  // receipt shapes have no such store (their content lives directly in
  // the row, so there's no separate hash to expose).
  public final static String TEMPLATE_CONTENT_HASH_KEY = "content_hash";

  // /_render_receipt request only: ad-hoc, unregistered template content
  // paired with the Receipt to render it against. Distinct from
  // TEST_RECEIPT_KEY above (that one's specifically about gating a
  // *publish*); also distinct from /_verify and the per-template /render,
  // which take a bare Receipt as the whole request body with no wrapper key.
  public final static String RECEIPT_KEY = "receipt";

  private ApiConstants() { }
}
