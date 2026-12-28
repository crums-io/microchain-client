/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.api.render;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import io.crums.micro.api.receipt.ChainReceipt;
import io.crums.micro.api.receipt.Receipt;
import io.crums.sldg.src.SourceRow;
import io.crums.sldg.src.SourceRowBuilder;

public class RenderingBuilderTest {

  private static final String CHAIN_URL = "https://micro.crums.io/bikeshop/orders";

  private Receipt sampleReceipt() {
    SourceRowBuilder builder = new SourceRowBuilder();
    SourceRow row = builder.buildRow(1L, "Acme Corp", 42L);
    ChainReceipt cr = new ChainReceipt(CHAIN_URL, List.of(row), Optional.empty());
    return new Receipt(List.of(cr));
  }

  @Test
  public void testBuildHtml_headlessTemplate_cspInjectedAsRealHead() {
    // No <head> -- this project's own receipt templates are typically
    // shaped this way (confirmed in practice, not just a hypothetical).
    String template = "<body><h1>Order</h1></body>";
    byte[] html = new RenderingBuilder(sampleReceipt(), template).buildHtml();
    String result = new String(html, StandardCharsets.UTF_8);
    assertTrue(result.contains("<head><meta http-equiv=\"Content-Security-Policy\""));
    assertTrue(result.contains("<h1>Order</h1>"));
  }

  @Test
  public void testBuildPdf_headlessTemplate_stillRendersSuccessfully() {
    // Regression check: the synthesized <head>/self-closed <meta/> from
    // ScriptContentGuard#injectNoScriptPolicy must stay well-formed XML,
    // or openhtmltopdf's strict pipeline would throw instead of this
    // producing real PDF bytes.
    String template = "<body><h1>Order</h1></body>";
    byte[] pdf = new RenderingBuilder(sampleReceipt(), template).buildPdf();
    assertTrue(pdf.length > 0);
  }
}
