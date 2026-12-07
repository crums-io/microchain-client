/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.api;

import io.crums.sldg.src.json.EpochSeedParser;

/** JSON field name constants shared across all microchain REST API entities. */
public class ApiConstants {

  // /{user}/{chain}/sql-config
  public static final String BY_NO_QUERY_KEY       = "by_no_query";
  public static final String ROW_COUNT_QUERY_KEY   = "row_count_query";
  public static final String JDBC_URL_KEY          = "jdbc_url";
  public static final String JDBC_DRIVER_CLASS_KEY = "jdbc_driver_class";
  public static final String JDBC_DRIVER_JAR_KEY   = "jdbc_driver_jar";
  public static final String JDBC_PROPS_KEY        = "jdbc_props";
  public static final String TIMEZONE_KEY          = "timezone";
  public static final String DEFAULT_LAG_KEY       = "default_lag";

  // /{user}/{chain}/info
  public static final String LEDGER_TYPE_KEY  = "ledger_type";
  public static final String TITLE_KEY        = "title";
  public static final String DESCRIPTION_KEY  = "description";
  public static final String SALTED_KEY       = "salted";

  // /{user}/{chain}/salts  (owned by EpochSeedParser)
  public static final String SEED_START_KEY = EpochSeedParser.SEED_START_KEY;
  public static final String SEED_KEY       = EpochSeedParser.SEED_KEY;

  // /{user}/{chain}/commit
  public static final String START_ROW_KEY    = "start_row";
  public static final String INPUT_HASHES_KEY = "input_hashes";
  public static final String ROW_COUNT_KEY    = "row_count";

  // local config file
  public static final String CHAIN_URL_KEY    = "chain_url";
  public static final String ACCESS_TOKEN_KEY = "access_token";
  public static final String SALTS_KEY        = "salts";

  // local config file -- 'chains' object and shared-default URL prefix
  public static final String CHAINS_KEY         = "chains";
  public static final String BASE_CHAIN_URL_KEY = "base_chain_url";

  // local config file -- 'receipt_templates' object
  public static final String RECEIPT_TEMPLATES_KEY = "receipt_templates";
  public static final String ALIAS_KEY             = "alias";
  public static final String WHERE_KEY             = "where";
  public static final String ARGS_KEY              = "args";

  // receipt JSON (unanchored and anchored)
  public static final String ROWS_KEY  = "rows";
  public static final String STATE_KEY = "state";

  // ReceiptShape / RowRelation JSON -- the public counterpart to the
  // local-config-only 'chain'/'where'/'args' above. Reuses CHAIN_URI_KEY
  // (below) rather than a second chain-identifying key.
  public static final String RELATIONS_KEY   = "relations";
  public static final String CELL_INDEX_KEY  = "cell_index";
  public static final String OP_KEY          = "op";
  public static final String ARG_KEY         = "arg";
  public static final String PRIMARY_ROWS_KEY = "primary_rows";

  // Receipt JSON -- optional cross-chain relationship claim over 'chains'
  public static final String SHAPE_KEY = "shape";

  // ChainReceipt JSON -- distinct from CHAIN_URL_KEY (local config file):
  // a ChainReceipt's identifier need not be an http(s) URL.
  public static final String CHAIN_URI_KEY = "chain_uri";

  // Named/versioned/immutable publish pattern -- shared by /{user}/_receipt_templates
  // and /{user}/_receipt_shapes (the two currently use this identical shape).
  public static final String NAME_KEY         = "name";
  public static final String CONTENT_KEY      = "content";
  public static final String VERSION_KEY      = "version";
  public static final String CHAIN_ROW_KEY    = "chain_row_number";
  public static final String PUBLISHED_AT_KEY = "published_at";
  // publish request only, never returned: a Receipt the server must check
  // the submitted content against (render it, for a template; validate
  // well-formedness against it, for a shape) before accepting it
  public static final String TEST_RECEIPT_KEY = "test_receipt";

  // /{user}/_receipt_templates only -- the content-addressable store key;
  // receipt shapes have no such store (their content lives directly in
  // the row, so there's no separate hash to expose).
  public static final String TEMPLATE_CONTENT_HASH_KEY = "content_hash";

  // /_render_receipt request only: ad-hoc, unregistered template content
  // paired with the Receipt to render it against. Distinct from
  // TEST_RECEIPT_KEY above (that one's specifically about gating a
  // *publish*); also distinct from /_verify and the per-template /render,
  // which take a bare Receipt as the whole request body with no wrapper key.
  public static final String RECEIPT_KEY = "receipt";

  private ApiConstants() { }
}
