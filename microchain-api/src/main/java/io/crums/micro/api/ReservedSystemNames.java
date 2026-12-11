/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.api;

/**
 * Names reserved for server-managed system entities. Never available to a
 * tenant's own chain-creation -- not just chain names: any entity path
 * living under the same {@link #SYS_PREFIX} namespace, e.g. a future
 * {@code sys/receipt_templates.src}-style resource path alongside the
 * chain name itself. Says nothing about usernames or any other namespace.
 * 
 * <h2>Note</h2>
 *
 * <p>Not enforced by any check today: chain names don't yet allow {@code
 * '/'} at all (see each server's own name-validation pattern), so a
 * tenant-chosen name colliding with {@link #SYS_PREFIX} is already
 * structurally impossible. Once hierarchical (slash-containing) chain
 * names are allowed generally, tenant-chosen names will need to
 * explicitly reject this prefix -- there's no check to update before
 * then, only one to add.</p>
 */
public final class ReservedSystemNames {

  /** Reserved top-level segment for server-managed entities. */
  public final static String SYS_PREFIX = "sys";

  /**
   * The per-user receipt-templates chain's name in {@code chain_infos}.
   * Also the storage key {@code ChainStorageService} commits/reads it
   * under. Distinct from the REST route it's published through ({@code
   * /{username}/_receipt_templates}), which keeps its own, unrelated
   * leading-underscore convention.
   */
  public final static String RECEIPT_TEMPLATES = SYS_PREFIX + "/receipt_templates";

  /**
   * The per-user receipt-shapes chain's name in {@code chain_infos}.
   * Same role as {@link #RECEIPT_TEMPLATES}, one level over.
   */
  public final static String RECEIPT_SHAPES = SYS_PREFIX + "/receipt_shapes";

  /**
   * True when {@code chainName} falls under the reserved {@link
   * #SYS_PREFIX} namespace -- a system chain, not a tenant's own. System
   * chains are read-only REST-wise: no generic {@code /commit}, {@code
   * /salts}, or {@code /sql-config} endpoint applies to one, since none of
   * those concepts (an externally-driven write path, a configurable salt
   * scheme, a tenant-supplied SQL ledger) apply to a server-managed chain.
   */
  public static boolean isReserved(String chainName) {
    return chainName != null && chainName.startsWith(SYS_PREFIX + "/");
  }

  private ReservedSystemNames() { }
}
