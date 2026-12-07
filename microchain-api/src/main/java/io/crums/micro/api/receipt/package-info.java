/**
 * A receipt links entries (rows / column values) from multiple
 * microchain-backed ledgers.
 * <h2>Model</h2>
 * <p>
 * This models a receipt as data composed from entries in <em>multiple</em>
 * ledgers. It's designed to support normalized SQL schemas. (The {@code orders}
 * table and its relationship with the {@code customers} table, for example.)
 * </p>
 * <h3>Receipt parts</h3>
 * <p>
 * At minimum a {@linkplain io.crums.micro.api.receipt.Receipt} contains
 * ledger source rows from two or more chains (ledgers), identified by their
 * chain URIs. Other parts may be anchored or attached to a receipt later.
 * </p>
 * <ol>
 * <li>Commitment evidence. That is, chain-commitments are allowed to
 * <em>lag</em> receipt generation. (Important for live systems.)</li>
 * <li>Shape declaration. The producer of a receipt can declare the <em>
 * shape</em> of a receipt (how its entries are related) ahead of time. In
 * turn, a receipt may be verified against a
 * {@linkplain io.crums.micro.api.receipt.ReceiptShape}.</li>
 * </ol>
 * <p>
 * Besides the above "anchorings", other layers and structures may compliment
 * a receipt. These include committing shape declarations in their own chains
 * (recursive dog-foooding), and rendering the logical receipts (separately in
 * the {@code io.crums.micro.api.render} module).
 * </p>
 * <h2>Generating receipts</h2>
 * <p>
 * {@linkplain io.crums.micro.api.receipt.ReceiptGeneratorTemplate} (and
 * {@link io.crums.micro.api.receipt.LedgerRowSelector}) govern how receipts are
 * generated. While this is SQL-based, it lives on-prem and its form and data is
 * not designed for public dissemination.
 * </p>
 * <h2>Shape Generation</h2>
 * <p>
 * {@linkplain io.crums.micro.api.receipt.ReceiptShapeGenerator} takes the same
 * configuration data that {@code ReceiptGeneratorTemplate} uses to generate
 * receipts, but instead translates that configuration data to an SQL-agnostic
 * {@linkplain io.crums.micro.api.receipt.ReceiptShape}. Loosely, a receipt
 * shape is a declaration of row-relationships across chains. These can
 * capture SQL primary-key/foreign-key relationships. 
 * </p>
 * <h3>Verification: receipt vs. shape</h3>
 * <p>
 * A {@linkplain io.crums.micro.api.receipt.Receipt} may be verified against
 * a {@linkplain io.crums.micro.api.receipt.ReceiptShape} using the
 * {@linkplain io.crums.micro.api.receipt.ShapeVerification} class.
 * </p>
 */
package io.crums.micro.api.receipt;
