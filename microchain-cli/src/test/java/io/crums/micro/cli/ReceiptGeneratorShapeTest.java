/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.cli;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.crums.micro.api.DbConfig;
import io.crums.micro.api.LocalConfig;
import io.crums.micro.api.LocalConfig.ChainConfig;
import io.crums.micro.api.SqlConfig;
import io.crums.micro.api.receipt.LedgerRowSelector;
import io.crums.micro.api.receipt.ReceiptGeneratorTemplate;
import io.crums.micro.api.receipt.ReceiptShape;
import io.crums.micro.api.receipt.ReceiptShape.PrimaryChain;
import io.crums.micro.api.receipt.RowRelation;

/**
 * Exercises {@link ReceiptGenerator#generateShape(ReceiptGeneratorTemplate)}
 * end to end against a real {@link LocalConfig} -- confirming it never opens
 * a database connection (there is none configured here) and only ever makes
 * the same local-config-first / server-fallback HTTP calls {@code mchain
 * rows} itself would ({@code GET /info}, stubbed here to 404 so the
 * dry-run-capable local path is taken, same as an unregistered chain).
 */
class ReceiptGeneratorShapeTest {

  private static ServerSocket server;
  private static Thread serverThread;
  private static String baseChainUrl;

  private final static String NOT_FOUND_RESPONSE =
      "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";

  /** Always 404s -- simulates a chain not (yet) registered on the server,
   *  so {@code Main#resolveQueryConfig} falls back to the local sql-config.
   *  A plain socket, not {@code com.sun.net.httpserver}, since the latter
   *  lives in module {@code jdk.httpserver}, which {@code
   *  io.crums.micro.cli}'s module-info doesn't (and shouldn't, just for a
   *  test) require. */
  @BeforeAll
  static void startStubServer() throws IOException {
    server = new ServerSocket(0, 0, java.net.InetAddress.getLoopbackAddress());
    serverThread = new Thread(ReceiptGeneratorShapeTest::serveLoop, "stub-404-server");
    serverThread.setDaemon(true);
    serverThread.start();
    baseChainUrl = "http://localhost:" + server.getLocalPort() + "/bikeshop";
  }

  private static void serveLoop() {
    while (!server.isClosed()) {
      try (Socket socket = server.accept()) {
        socket.getOutputStream().write(NOT_FOUND_RESPONSE.getBytes(StandardCharsets.US_ASCII));
      } catch (IOException e) {
        return; // server closed
      }
    }
  }

  @AfterAll
  static void stopStubServer() throws IOException {
    server.close();
  }

  private SqlConfig sqlConfig(String byNoQuery) {
    return new SqlConfig(
        byNoQuery, "SELECT COUNT(*) FROM t",
        Optional.empty(), Optional.empty(), Optional.empty());
  }

  private ChainConfig chainConfig(SqlConfig sql) {
    return new ChainConfig(
        Optional.empty(), Optional.empty(), Optional.of(sql),
        Optional.empty(), List.of(), Optional.of(false)); // unsalted
  }

  @Test
  void generateShape_bikeshopTemplate_matchesExpectedShape() throws Exception {
    LocalConfig cfg = new LocalConfig(
        Optional.of(baseChainUrl), Optional.empty(), DbConfig.EMPTY,
        Optional.empty(), Optional.empty(),
        Map.of(
            "orders", chainConfig(sqlConfig(
                "SELECT order_id, customer_id, total FROM orders WHERE row_no = ?")),
            "order_items", chainConfig(sqlConfig(
                "SELECT item_id, order_id, qty FROM order_items WHERE row_no = ?"))),
        Map.of("order-receipt", new ReceiptGeneratorTemplate(List.of(
            new LedgerRowSelector("orders", Optional.empty(), List.of()),
            new LedgerRowSelector("order_items", Optional.of("order_id = ?"), List.of("ROW_NO(:orders)"))))));

    var generator = new ReceiptGenerator(cfg, null, null, null, null, null);
    ReceiptShape shape = generator.generateShape(cfg.resolveTemplate("order-receipt"));

    URI ordersUri = URI.create(baseChainUrl + "/orders");
    URI itemsUri = URI.create(baseChainUrl + "/order_items");

    List<PrimaryChain> primaries = shape.primaryChains();
    assertEquals(1, primaries.size());
    assertEquals(ordersUri, primaries.get(0).chainUri());
    assertEquals(1, primaries.get(0).rows());

    assertEquals(1, shape.relations().size());
    RowRelation rel = shape.relations().get(0);
    assertEquals(itemsUri, rel.chainUri());
    assertEquals(1, rel.cellIndex()); // order_id is index 1 in order_items' columns
    assertEquals(RowRelation.BindOp.EQ, rel.op());
    assertInstanceOf(RowRelation.RowNoRef.class, rel.arg());
    assertEquals(ordersUri, rel.arg().chainUri());
  }

  @Test
  void generateShape_unresolvableChainUrl_throwsIllegalState() {
    LocalConfig cfg = new LocalConfig(
        Optional.empty(), Optional.empty(), DbConfig.EMPTY, // no base_chain_url
        Optional.empty(), Optional.empty(),
        Map.of(
            "orders", chainConfig(sqlConfig("SELECT order_id FROM orders WHERE row_no = ?")),
            "order_items", chainConfig(sqlConfig("SELECT order_id FROM order_items WHERE row_no = ?"))),
        Map.of("order-receipt", new ReceiptGeneratorTemplate(List.of(
            new LedgerRowSelector("orders", Optional.empty(), List.of()),
            new LedgerRowSelector("order_items", Optional.of("order_id = ?"), List.of("ROW_NO(:orders)"))))));

    var generator = new ReceiptGenerator(cfg, null, null, null, null, null);
    assertThrows(IllegalStateException.class,
        () -> generator.generateShape(cfg.resolveTemplate("order-receipt")));
  }
}
