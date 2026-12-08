/**
 * A <em>microchain</em> is a pairing of any ledger-like data-source to a
 * {@code skipledger} commitment chain. Ledger owners control their ledgers
 * directly as they do now (whether automated or by human intervention) and
 * only reveal any parts of their ledger contents to interested parties when
 * they choose to.
 * <p>
 * The focus of this package is the client-side implementation (and
 * interpretation) of the REST API contract with the server[s] that host the
 * skipledger commitment chain[s]. The emphasis here is on transforming
 * ordinary SQL-backed ledger-like data to immutable, succinctly verifiable,
 * tamper-proof records.
 * </p>
 * <h2>Model summary</h2>
 * <p>
 * Here's brief summary of the central concepts:
 * </p>
 * <ol>
 * <li>A (skipledger) commitment chain records 64-bytes per ledger row.</li>
 * <li>Each 64-byte block records two SHA-256 hashes: one, the hash of the
 * contents of the ledger row (called the <em>input</em> hash); two, the
 * <em>commitment</em> hash of the ledger at that row (i.e. the hash of the
 * ledger when no more rows follow it).</li>
 * <li>The <em>input</em> hash (of the block) at any row number can be linked
 * to the ledger's latest commitment hash in a succinct, logarithmic sized
 * proof.</li>
 * <li>In turn, linking ledger-row (source) data to their input hash in
 * their block establishes that the row's data is indeed what was
 * committed there.</li>
 * <li>Each row's input hash is derived from each of its cells' own hash,
 * not from the cells' raw values directly.</li>
 * <li>This is what lets a cell's value be salted individually, preventing
 * it from being reverse-engineered from its hash.</li>
 * <li>It's also what lets an individual cell be redacted later, without
 * breaking the verifiability of the rest of the row.</li>
 * </ol>
 *
 * <h2>Endpoint summary</h2>
 * <p>
 * While no detail about how to calculate the input hash of a ledger row needs
 * to be stored at the server, certain chain configuration settings <em>may</em>
 * be saved there. These include ledger definitions in terms of SQL queries,
 * and seeding values for salting. Chain configuration is <em>private</em> data:
 * access to REST endpoints exposing configuration data is restricted by bearer
 * token. So too is access to a chain's {@code commit} endpoint.
 * </p>
 * 
 * <pre>
 *   GET  /{user}/{chain}/info       -> {@link io.crums.micro.api.ChainInfo}
 *   GET  /{user}/{chain}/salts      -> {@code List<}{@link io.crums.sldg.salt.EpochedTableSalt.EpochSeed}{@code >} (via {@link io.crums.sldg.src.json.EpochSeedParser})
 *   GET  /{user}/{chain}/sql-config -> {@link io.crums.micro.api.SqlConfig}
 *   GET  /{user}/{chain}/state      -> {@link io.crums.sldg.Path} (PathPack JSON)
 *   POST /{user}/{chain}/commit     -> {@link io.crums.micro.api.CommitRequest} /
 *                                      {@link io.crums.micro.api.RowCount}
 *   POST /{user}/{chain}/verify     -> {@link io.crums.micro.api.receipt.ChainReceipt}
 *   POST /_verify                   -> {@link io.crums.micro.api.receipt.Receipt} (multi-chain)
 * </pre>
 *
 * <h2>Library type mapping</h2>
 * <p>
 * The {@code /state} endpoint returns a commitment path serialised as a
 * {@linkplain io.crums.sldg.json.PathPackParser PathPack} JSON object, whose
 * schema is defined in <em>skipledger-base</em> ({@code io.crums.sldg.base}).
 * Consumers should parse the response directly with
 * {@link io.crums.sldg.json.PathPackParser}; this module re-exports
 * {@code skipledger-base} transitively so no extra dependency is needed.
 * </p><p>
 * The {@code /salts} response is a JSON array of epoch-seed objects. Parse it
 * with {@link io.crums.sldg.src.json.EpochSeedParser#PARSER} (returns
 * {@code List<EpochSeed>} via the inherited
 * {@link io.crums.util.json.JsonEntityReader#toEntityList toEntityList} method),
 * or use {@link io.crums.sldg.src.json.TableSaltReader#READER} to go directly
 * to a {@link io.crums.sldg.salt.TableSalt} in one step.
 * </p><p>
 * The {@code /verify} and {@code /_verify} endpoints take the caller's
 * already-held source rows (as an unanchored {@link io.crums.micro.api.receipt.Receipt}
 * / {@link io.crums.micro.api.receipt.ChainReceipt}) and return the same
 * receipt with a freshly-computed commitment path attached per chain entry.</p>
 * 
 * @see io.crums.micro.api.receipt
 */
package io.crums.micro.api;
