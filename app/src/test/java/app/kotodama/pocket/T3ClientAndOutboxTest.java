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
    IOException failPostWith;
    int httpStatusOverride = 200;

    @Override
    public T3Client.HttpResponse post(String url, Map<String, String> headers, String body)
        throws IOException {
      urls.add(url);
      headersList.add(new LinkedHashMap<>(headers));
      bodies.add(body);
      if (failPostWith != null) throw failPostWith;
      if (url.endsWith("/oauth/token")) {
        return new T3Client.HttpResponse(
            200, "application/json", null, "{\"access_token\":\"t3at_exchanged\"}");
      }
      if (httpStatusOverride >= 400) {
        return new T3Client.HttpResponse(httpStatusOverride, "application/json", null, "{}");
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
  public void parsePairingInputExtractsFragmentQueryAndManualTokens() throws Exception {
    T3Client.PairingInput frag =
        T3Client.parsePairingInput("https://my-box.ts.net:3773/pair#token=t3bs_abc123", "");
    assertEquals("https://my-box.ts.net:3773", frag.baseUrl);
    assertEquals("t3bs_abc123", frag.bootstrapToken);
    assertEquals("", frag.accessToken);

    T3Client.PairingInput query =
        T3Client.parsePairingInput("http://192.168.1.25:3773/pair?token=t3bs_xyz", "");
    assertEquals("http://192.168.1.25:3773", query.baseUrl);
    assertEquals("t3bs_xyz", query.bootstrapToken);

    T3Client.PairingInput manual =
        T3Client.parsePairingInput("192.168.1.25:3773/", "t3at_manual_token");
    assertEquals("http://192.168.1.25:3773", manual.baseUrl);
    assertEquals("", manual.bootstrapToken);
    assertEquals("t3at_manual_token", manual.accessToken);
  }

  @Test
  public void oauthExchangeAndMcpJsonAndSseLifecycle() throws Exception {
    MockTransport transport = new MockTransport();
    String access =
        T3Client.exchangeBootstrapToken("http://100.64.0.1:3773", "t3bs_secret", transport);
    assertEquals("t3at_exchanged", access);
    assertTrue(transport.bodies.get(0).contains("subject_token=t3bs_secret"));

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

    T3Client client = new T3Client("http://100.64.0.1:3773", access, transport);
    List<T3Client.Project> projects = client.listProjects();
    assertEquals(1, projects.size());
    assertEquals("p1", projects.get(0).id);
    assertTrue(transport.deletedUrls.contains("http://100.64.0.1:3773/mcp"));
    assertEquals("sess-1", transport.headersList.get(3).get("mcp-session-id"));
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

    // 3. External project NEVER uses active chat even with route="active"
    config.selectProject(external);
    T3Outbox.SendOutcome extOutcome =
        outbox.deliver(client, config, "Run external tests", "active", null, null, null, true);
    assertTrue(extOutcome.delivered);
    assertTrue(extOutcome.createdNew);
    assertEquals(
        "t3_thread_launch",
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
