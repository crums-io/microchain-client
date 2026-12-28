/*
 * Copyright 2026 Babak Farhang
 */
package io.crums.micro.api.render;

/**
 * A template's realized output contains something that could execute
 * client-side script ({@code <script>}, an event-handler attribute, or a
 * {@code javascript:} URI) -- rejected regardless of whether the
 * template's own literal source passed {@link
 * ScriptContentGuard#validateSource} at publish time, since a Qute
 * expression can construct such text one piece at a time, driven by the
 * specific receipt being rendered. Not the server's fault (maps to HTTP
 * 422 in a server exposing this as a REST endpoint, not 500): the
 * template and the submitted receipt both parsed/validated fine
 * individually; this particular combination just isn't allowed.
 */
public class ScriptContentException extends RenderException {

  public ScriptContentException(String matched) {
    super("rendered output contains disallowed script content: '" + matched + "'");
  }
}
