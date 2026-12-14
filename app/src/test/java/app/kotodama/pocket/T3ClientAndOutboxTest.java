package app.kotodama.pocket;

import static org.junit.Assert.*;

import java.io.File;
import java.io.IOException;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class T3ClientAndOutboxTest {
  @Rule public TemporaryFolder temp = new TemporaryFolder();

  private static final class MockTransport implements T3Client.Transport {
    final List<String> urls = new ArrayList<>();
    final List<String> bodies = new ArrayList<>();
    final List<Map<String, String>> headersList = new ArrayList<>();
    final List<String> deletedUrls = new ArrayList<>();
    final Map<String, JSONObject> toolResponses = new HashMap<>();
    final List<JSONObject> recordedCalls = new ArrayList<>();
    boolean useSse;
    boolean legacyOnlyOAuth;
    boolean requireAutoScope;
    IOException failPostWith;
    int httpStatusOverride = 200;
    String httpErrorBodyOverride = "{}";
    private String lastChallenge = "";
    private String lastVerifierClientId = "mcp-client-1";

    @Override
    public T3Client.HttpResponse post(String url, Map<String, String> headers, String body)
        throws IOException {
      urls.add(url);
      headersList.add(new LinkedHashMap<>(headers));
      bodies.add(body);
      if (failPostWith != null) throw failPostWith;
      if (url.endsWith("/oauth/mcp/register")) {
        if (legacyOnlyOAuth) {
          return new T3Client.HttpResponse(404, "application/json", null, "{\"error\":\"not_found\"}");
        }
        return new T3Client.HttpResponse(
            201,
            "application/json",
            null,
            "{\"client_id\":\"" + lastVerifierClientId + "\",\"client_name\":\"Kotodama Pocket\"}");
      }
      if (url.endsWith("/oauth/mcp/decision")) {
        try {
          JSONObject req = new JSONObject(body);
          JSONObject auth = req.getJSONObject("authorization");
          JSONObject decision = req.getJSONObject("decision");
          lastChallenge = auth.getString("code_challenge");
          assertTrue(lastChallenge.matches("^[A-Za-z0-9_-]{43}$"));
          String state = auth.getString("state");
          String access = decision.getString("access");
          if (requireAutoScope && "full-access".equals(access)) {
            return new T3Client.HttpResponse(
                400,
                "application/json",
                null,
                "{\"message\":\"That pairing code cannot grant this access (insufficient_scope).\"}");
          }
          String redirect =
              auth.getString("redirect_uri") + "?code=auth-code-123&state=" + state;
          return new T3Client.HttpResponse(
              200, "application/json", null, new JSONObject().put("redirectTo", redirect).toString());
        } catch (Exception e) {
          throw new IOException(e);
        }
      }
      if (url.endsWith("/oauth/mcp/token")) {
        if (!body.contains("grant_type=authorization_code")
            || !body.contains("code=auth-code-123")
            || !body.contains("client_id=" + lastVerifierClientId)
            || lastChallenge.isEmpty()) {
          return new T3Client.HttpResponse(
              400, "application/json", null, "{\"error\":\"invalid_grant\"}");
        }
        try {
          String verifier = "";
          for (String part : body.split("&")) {
            if (part.startsWith("code_verifier=")) {
              verifier = java.net.URLDecoder.decode(part.substring("code_verifier=".length()), "UTF-8");
            }
          }
          byte[] digest =
              java.security.MessageDigest.getInstance("SHA-256")
                  .digest(verifier.getBytes(java.nio.charset.StandardCharsets.UTF_8));
          String computedChallenge =
              java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
          if (!lastChallenge.equals(computedChallenge)) {
            return new T3Client.HttpResponse(
                400, "application/json", null, "{\"error\":\"invalid_grant\"}");
          }
        } catch (Exception e) {
          throw new IOException(e);
        }
        return new T3Client.HttpResponse(
            200,
            "application/json",
            null,
            "{\"access_token\":\"t3mcp_exchanged\",\"token_type\":\"Bearer\",\"expires_in\":2592000}");
      }
      if (url.endsWith("/oauth/token")) {
        return new T3Client.HttpResponse(
            200, "application/json", null, "{\"access_token\":\"t3at_exchanged\"}");
      }
      if (httpStatusOverride >= 400) {
        return new T3Client.HttpResponse(
            httpStatusOverride, "application/json", null, httpErrorBodyOverride);
      }
      try {
        JSONObject req = new JSONObject(body);
        String method = req.optString("method");
        if ("notifications/initialized".equals(method)) {
          return new T3Client.HttpResponse(202, "application/json", "sess-1", "");
        }
        int id = req.optInt("id");
        JSONObject rpc = new JSONObject();
        rpc.put("jsonrpc", "2.0");
        rpc.put("id", id);
        if ("initialize".equals(method)) {
          rpc.put("result", new JSONObject().put("protocolVersion", T3Client.PROTOCOL_VERSION));
          return wrapResponse("sess-1", rpc);
        }
        if ("tools/call".equals(method)) {
          JSONObject params = req.getJSONObject("params");
          String toolName = params.getString("name");
          recordedCalls.add(params);
          JSONObject payload = toolResponses.get(toolName);
          if (payload == null) payload = new JSONObject();
          JSONObject result = new JSONObject();
          result.put("structuredContent", payload);
          rpc.put("result", result);
          return wrapResponse("sess-1", rpc);
        }
        return wrapResponse("sess-1", rpc);
      } catch (Exception e) {
        throw new IOException(e);
      }
    }

    @Override
    public void delete(String url, Map<String, String> headers) {
      deletedUrls.add(url);
    }

    private T3Client.HttpResponse wrapResponse(String sessionId, JSONObject rpc) {
      if (useSse) {
        String sse = "event: message\ndata: " + rpc.toString() + "\n\n";
        return new T3Client.HttpResponse(200, "text/event-stream", sessionId, sse);
      }
      return new T3Client.HttpResponse(200, "application/json", sessionId, rpc.toString());
    }
  }

  @Test
  public void parsePairingInputExtractsFragmentQueryAppLinksAndManualTokens() throws Exception {
    T3Client.PairingInput frag =
        T3Client.parsePairingInput("https://my-box.ts.net:3773/pair#token=K9X4M2P7Q8W3", "");
    assertEquals("https://my-box.ts.net:3773", frag.baseUrl);
    assertEquals("K9X4M2P7Q8W3", frag.bootstrapToken);
    assertEquals("", frag.accessToken);

    T3Client.PairingInput legacyFrag =
        T3Client.parsePairingInput("https://my-box.ts.net:3773/pair#token=t3bs_abc123", "");
    assertEquals("https://my-box.ts.net:3773", legacyFrag.baseUrl);
    assertEquals("t3bs_abc123", legacyFrag.bootstrapToken);

    T3Client.PairingInput query =
        T3Client.parsePairingInput("http://192.168.1.25:3773/pair?token=P2Q3R4S5T6U7", "");
    assertEquals("http://192.168.1.25:3773", query.baseUrl);
    assertEquals("P2Q3R4S5T6U7", query.bootstrapToken);

    T3Client.PairingInput appLink =
        T3Client.parsePairingInput(
            "t3code://pair?pairingUrl=https%3A%2F%2Fbox.ts.net%3A3773%2Fpair%23token%3DK9X4M2P7Q8W3",
            "");
    assertEquals("https://box.ts.net:3773", appLink.baseUrl);
    assertEquals("K9X4M2P7Q8W3", appLink.bootstrapToken);

    T3Client.PairingInput hosted =
        T3Client.parsePairingInput(
            "https://app.t3.codes/pair?host=https%3A%2F%2Fbox.ts.net%3A3773#token=K9X4M2P7Q8W3",
            "");
    assertEquals("https://box.ts.net:3773", hosted.baseUrl);
    assertEquals("K9X4M2P7Q8W3", hosted.bootstrapToken);

    T3Client.PairingInput manualPairingCode =
        T3Client.parsePairingInput("192.168.1.25:3773/", "k9x4-m2p7-q8w3");
    assertEquals("http://192.168.1.25:3773", manualPairingCode.baseUrl);
    assertEquals("K9X4M2P7Q8W3", manualPairingCode.bootstrapToken);
    assertEquals("", manualPairingCode.accessToken);

    T3Client.PairingInput manual =
        T3Client.parsePairingInput("192.168.1.25:3773/", "t3at_manual_long_bearer_token");
    assertEquals("http://192.168.1.25:3773", manual.baseUrl);
    assertEquals("", manual.bootstrapToken);
    assertEquals("t3at_manual_long_bearer_token", manual.accessToken);
  }

  @Test
  public void mcpOAuthExchangeScopeFallbackLegacyFallbackAndSseLifecycle() throws Exception {
    MockTransport transport = new MockTransport();
    String mcpAccess =
        T3Client.exchangeBootstrapToken("http://100.64.0.1:3773", "K9X4M2P7Q8W3", transport);
    assertEquals("t3mcp_exchanged", mcpAccess);
    assertTrue(transport.urls.get(0).endsWith("/oauth/mcp/register"));
    assertTrue(transport.urls.get(1).endsWith("/oauth/mcp/decision"));
    assertTrue(transport.urls.get(2).endsWith("/oauth/mcp/token"));

    // Verify automatic full-access -> auto fallback when pairing code only holds orchestration scopes
    MockTransport limitedTransport = new MockTransport();
    limitedTransport.requireAutoScope = true;
    String limitedAccess =
        T3Client.exchangeBootstrapToken("http://100.64.0.1:3773", "K9X4M2P7Q8W3", limitedTransport);
    assertEquals("t3mcp_exchanged", limitedAccess);
    assertEquals(4, limitedTransport.urls.size());
    assertTrue(limitedTransport.bodies.get(1).contains("\"full-access\""));
    assertTrue(limitedTransport.bodies.get(2).contains("\"auto\""));

    // Verify legacy /oauth/token fallback when /oauth/mcp/register returns 404
    MockTransport legacyTransport = new MockTransport();
    legacyTransport.legacyOnlyOAuth = true;
    String legacyAccess =
        T3Client.exchangeBootstrapToken("http://100.64.0.1:3773", "t3bs_secret", legacyTransport);
    assertEquals("t3at_exchanged", legacyAccess);
    assertTrue(legacyTransport.bodies.get(1).contains("subject_token=t3bs_secret"));

    transport.useSse = true;
    transport.toolResponses.put(
        "t3_project_list",
        new JSONObject()
            .put(
                "projects",
                new JSONArray()
                    .put(
                        new JSONObject()
                            .put("id", "p1")
                            .put("title", "kotodama")
                            .put("workspaceRoot", "/home/user/dev/kotodama")
                            .put("updatedAt", "2026-12-14T10:00:00Z"))));

    T3Client client = new T3Client("http://100.64.0.1:3773", mcpAccess, transport);
    List<T3Client.Project> projects = client.listProjects();
    assertEquals(1, projects.size());
    assertEquals("p1", projects.get(0).id);
    assertTrue(transport.deletedUrls.contains("http://100.64.0.1:3773/mcp"));
    assertEquals(
        "sess-1",
        transport.headersList.get(transport.headersList.size() - 1).get("mcp-session-id"));

    MockTransport errTransport = new MockTransport();
    errTransport.httpStatusOverride = 401;
    errTransport.httpErrorBodyOverride =
        "{\"error_description\":\"Only MCP client sessions are accepted here.\"}";
    T3Client badClient = new T3Client("http://100.64.0.1:3773", "non_mcp", errTransport);
    try {
      badClient.testConnection();
      fail("Expected 401 T3Exception");
    } catch (T3Client.T3Exception expected) {
      assertTrue(expected.getMessage().contains("not an MCP client session"));
    }
  }

  @Test
  public void configResolvesKotodamaAntigravityDefaultAndExternalProjects() {
    T3Config config = new T3Config(new T3Config.MapStore());
    T3Client.Project kotodama =
        new T3Client.Project("p-k", "kotodama_pocket", "/dev/kotodama_pocket", "2026-12-14", "", "");
    T3Client.Project other =
        new T3Client.Project("p-o", "webapp", "/dev/webapp", "2026-12-15", "", "");

    assertTrue(T3Config.isKotodamaProject(kotodama));
    assertFalse(T3Config.isKotodamaProject(other));

    T3Config.ModelSelection kModel = config.resolveModel(kotodama);
    assertNotNull(kModel);
    assertEquals("antigravity", kModel.provider);
    assertEquals("gemini-4-neon", kModel.model);

    // External project with no project default returns null (server default) unless overridden.
    assertNull(config.resolveModel(other));

    // Selecting missing project gracefully falls back to latest (index 0).
    config.selectProject(new T3Client.Project("deleted", "gone", "/gone", "", "", ""));
    assertEquals(other.id, config.targetProject(Arrays.asList(other, kotodama)).id);
    assertEquals("", config.selectedProjectId());
  }

  @Test
  public void outboxRoutingAndOfflineRetry() throws Exception {
    File root = temp.newFolder("outbox-root");
    T3Outbox outbox = new T3Outbox(root);
    T3Config config = new T3Config(new T3Config.MapStore());
    MockTransport transport = new MockTransport();

    T3Client.Project kotodama =
        new T3Client.Project("p-k", "kotodama", "/dev/kotodama", "2026-12-14", "", "");
    T3Client.Project external =
        new T3Client.Project("p-ext", "other-repo", "/dev/other-repo", "2026-12-13", "", "");

    transport.toolResponses.put(
        "t3_project_list",
        new JSONObject()
            .put(
                "projects",
                new JSONArray()
                    .put(
                        new JSONObject()
                            .put("id", kotodama.id)
                            .put("title", kotodama.title)
                            .put("workspaceRoot", kotodama.workspaceRoot)
                            .put("updatedAt", kotodama.lastActivity))
                    .put(
                        new JSONObject()
                            .put("id", external.id)
                            .put("title", external.title)
                            .put("workspaceRoot", external.workspaceRoot)
                            .put("updatedAt", external.lastActivity))));
    transport.toolResponses.put("t3_thread_read", new JSONObject().put("threadId", "th-pinned"));
    transport.toolResponses.put("t3_thread_launch", new JSONObject().put("threadId", "th-launched"));

    T3Client client = new T3Client("http://127.0.0.1:3773", "t3at_tok", transport);

    // 1. Kotodama pinned active chat uses t3_thread_send
    config.setPinnedThread("th-pinned", "Pinned chat");
    T3Outbox.SendOutcome activeOutcome =
        outbox.deliver(
            client, config, "Check why build failed", "active", null, null, null, true);
    assertTrue(activeOutcome.delivered);
    assertFalse(activeOutcome.createdNew);
    assertEquals("th-pinned", activeOutcome.threadId);

    // 2. Kotodama route="new" launches a thread with VN title and Antigravity default
    T3Outbox.SendOutcome newOutcome =
        outbox.deliver(
            client,
            config,
            "Hey, can you add dark mode toggle to settings",
            "new",
            null,
            null,
            null,
            true);
    assertTrue(newOutcome.delivered);
    assertTrue(newOutcome.createdNew);
    assertEquals("th-launched", newOutcome.threadId);
    assertEquals("th-launched", config.pinnedThreadId());
    JSONObject launchArgs =
        transport.recordedCalls.get(transport.recordedCalls.size() - 1).getJSONObject("arguments");
    assertTrue(launchArgs.getString("title").startsWith("VN: "));
    assertEquals("antigravity", launchArgs.getJSONObject("modelSelection").getString("instanceId"));
    assertEquals("gemini-4-neon", launchArgs.getJSONObject("modelSelection").getString("model"));

    // 3. Switching to another project clears previous pinned chat so active starts fresh until a chat is selected
    config.selectProject(external);
    assertEquals("", config.pinnedThreadId());
    T3Outbox.SendOutcome extFreshOutcome =
        outbox.deliver(client, config, "Run external tests", "active", null, null, null, true);
    assertTrue(extFreshOutcome.delivered);
    assertTrue(extFreshOutcome.createdNew);
    assertEquals(
        "t3_thread_launch",
        transport.recordedCalls.get(transport.recordedCalls.size() - 1).getString("name"));

    // 3b. Explicitly selecting a chat in an external project continues that chat
    config.setPinnedThread("th-pinned", "External chat");
    T3Outbox.SendOutcome extActiveOutcome =
        outbox.deliver(client, config, "Follow up in external chat", "active", null, null, null, true);
    assertTrue(extActiveOutcome.delivered);
    assertFalse(extActiveOutcome.createdNew);
    assertEquals("th-pinned", extActiveOutcome.threadId);
    assertEquals(
        "t3_thread_send",
        transport.recordedCalls.get(transport.recordedCalls.size() - 1).getString("name"));

    // 4. Offline error saves message to outbox, then retryAll delivers and removes it
    transport.failPostWith = new IOException("connection refused");
    T3Outbox.SendOutcome failedOutcome =
        outbox.deliver(client, config, "Save me while offline", "new", null, null, null, true);
    assertFalse(failedOutcome.delivered);
    assertNotNull(failedOutcome.outboxFile);
    assertEquals(1, outbox.count());

    transport.failPostWith = null;
    T3Outbox.RetryResult retry = outbox.retryAll(client, config);
    assertEquals(1, retry.sent);
    assertEquals(0, retry.failed);
    assertEquals(0, outbox.count());
  }

  @Test
  public void readThreadSnapshotParsesMessages() throws Exception {
    MockTransport transport = new MockTransport();
    transport.toolResponses.put(
        "t3_thread_read",
        new JSONObject()
            .put("threadId", "th-1")
            .put("title", "VN: Auth fix")
            .put("status", "idle")
            .put(
                "items",
                new JSONArray()
                    .put(
                        new JSONObject()
                            .put("role", "user")
                            .put("text", "Check auth token handling")
                            .put("createdAt", "2026-12-14T10:00:00Z"))
                    .put(
                        new JSONObject()
                            .put("role", "assistant")
                            .put("text", "Fixed PKCE exchange.")
                            .put("createdAt", "2026-12-14T10:01:00Z"))));
    T3Client client = new T3Client("http://127.0.0.1:3773", "t3mcp_tok", transport);
    T3Client.ThreadSnapshot snap = client.readThreadSnapshot("th-1", 6);
    assertEquals("VN: Auth fix", snap.title);
    assertEquals("idle", snap.status);
    assertEquals(2, snap.messages.size());
    assertEquals("user", snap.messages.get(0).role);
    assertEquals("Fixed PKCE exchange.", snap.messages.get(1).text);
  }

  @Test
  public void t3PackageDetectionAndRouteCycling() {
    assertTrue(VoiceKeyboard.isT3Package("com.t3tools.t3code"));
    assertTrue(VoiceKeyboard.isT3Package("app.t3code.mobile"));
    assertFalse(VoiceKeyboard.isT3Package("com.whatsapp"));
    assertFalse(VoiceKeyboard.isT3Package(null));

    assertEquals(T3Route.ACTIVE, T3Route.PROMPT.next());
    assertEquals(T3Route.NEW_CHAT, T3Route.ACTIVE.next());
    assertEquals(T3Route.OFF, T3Route.NEW_CHAT.next());
    assertEquals(T3Route.PROMPT, T3Route.OFF.next());
  }
}
