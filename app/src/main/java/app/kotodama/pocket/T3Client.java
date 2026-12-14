package app.kotodama.pocket;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Remote T3 Code client communicating over Streamable HTTP MCP (/mcp) and OAuth2 token exchange
 * (/oauth/token) for `t3 pair` URLs or manual bearer tokens.
 */
final class T3Client {
  static final String PROTOCOL_VERSION = "2025-06-18";

  interface Transport {
    HttpResponse post(String url, Map<String, String> headers, String body) throws IOException;

    default void delete(String url, Map<String, String> headers) {}
  }

  static final class HttpResponse {
    final int status;
    final String contentType;
    final String sessionId;
    final String body;

    HttpResponse(int status, String contentType, String sessionId, String body) {
      this.status = status;
      this.contentType = contentType == null ? "" : contentType;
      this.sessionId = sessionId;
      this.body = body == null ? "" : body;
    }
  }

  static final class Project {
    final String id;
    final String title;
    final String workspaceRoot;
    final String lastActivity;
    final String defaultProvider;
    final String defaultModel;

    Project(
        String id,
        String title,
        String workspaceRoot,
        String lastActivity,
        String defaultProvider,
        String defaultModel) {
      this.id = id;
      this.title = title;
      this.workspaceRoot = workspaceRoot;
      this.lastActivity = lastActivity == null ? "" : lastActivity;
      this.defaultProvider = defaultProvider == null ? "" : defaultProvider;
      this.defaultModel = defaultModel == null ? "" : defaultModel;
    }
  }

  static final class ThreadInfo {
    final String id;
    final String title;
    final String status;
    final String updatedAt;

    ThreadInfo(String id, String title, String status, String updatedAt) {
      this.id = id;
      this.title = title == null || title.isEmpty() ? "(untitled)" : title;
      this.status = status == null ? "" : status;
      this.updatedAt = updatedAt == null ? "" : updatedAt;
    }
  }

  static final class PairingInput {
    final String baseUrl;
    final String bootstrapToken;
    final String accessToken;

    PairingInput(String baseUrl, String bootstrapToken, String accessToken) {
      this.baseUrl = baseUrl;
      this.bootstrapToken = bootstrapToken;
      this.accessToken = accessToken;
    }
  }

  static final class T3Exception extends Exception {
    final int httpStatus;
    final boolean retryable;

    T3Exception(String message, int httpStatus, boolean retryable) {
      super(message);
      this.httpStatus = httpStatus;
      this.retryable = retryable;
    }
  }

  private final String baseUrl;
  private final String bearerToken;
  private final Transport transport;
  private int nextRpcId = 1;

  T3Client(String baseUrl, String bearerToken) {
    this(baseUrl, bearerToken, defaultTransport());
  }

  T3Client(String baseUrl, String bearerToken, Transport transport) {
    this.baseUrl = Credentials.normalizeServerUrl(baseUrl);
    this.bearerToken = bearerToken == null ? "" : bearerToken.trim();
    this.transport = transport != null ? transport : defaultTransport();
  }

  static Transport defaultTransport() {
    return new Transport() {
      @Override
      public HttpResponse post(String url, Map<String, String> headers, String body)
          throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(30000);
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        for (Map.Entry<String, String> entry : headers.entrySet()) {
          conn.setRequestProperty(entry.getKey(), entry.getValue());
        }
        byte[] payload = body.getBytes(StandardCharsets.UTF_8);
        try (OutputStream out = conn.getOutputStream()) {
          out.write(payload);
        }
        int status = conn.getResponseCode();
        InputStream stream = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
        String responseBody = readStream(stream);
        String contentType = conn.getContentType();
        String sessionId = conn.getHeaderField("mcp-session-id");
        if (sessionId == null) sessionId = conn.getHeaderField("Mcp-Session-Id");
        conn.disconnect();
        return new HttpResponse(status, contentType, sessionId, responseBody);
      }

      @Override
      public void delete(String url, Map<String, String> headers) {
        try {
          HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
          conn.setConnectTimeout(3000);
          conn.setReadTimeout(3000);
          conn.setRequestMethod("DELETE");
          for (Map.Entry<String, String> entry : headers.entrySet()) {
            conn.setRequestProperty(entry.getKey(), entry.getValue());
          }
          conn.getResponseCode();
          conn.disconnect();
        } catch (Exception ignored) {
        }
      }
    };
  }

  static PairingInput parsePairingInput(String urlOrPairingLink, String manualToken)
      throws T3Exception {
    String raw = urlOrPairingLink == null ? "" : urlOrPairingLink.trim();
    String tok = manualToken == null ? "" : manualToken.trim();
    if (raw.isEmpty()) {
      throw new T3Exception("Enter a T3 server URL or pairing link.", 0, false);
    }
    if (!raw.startsWith("http://") && !raw.startsWith("https://")) {
      raw = "http://" + raw;
    }
    URI uri;
    try {
      uri = URI.create(raw);
    } catch (IllegalArgumentException e) {
      throw new T3Exception("Invalid T3 server URL.", 0, false);
    }
    String scheme = uri.getScheme();
    String host = uri.getHost();
    if (scheme == null || host == null || host.isEmpty()) {
      throw new T3Exception("Invalid T3 server URL.", 0, false);
    }
    int port = uri.getPort();
    StringBuilder origin = new StringBuilder();
    origin.append(scheme.toLowerCase(Locale.US)).append("://").append(host);
    if (port > 0) origin.append(":").append(port);
    String path = uri.getPath();
    if (path != null && !path.isEmpty() && !"/".equals(path)) {
      if (path.endsWith("/pair")) {
        path = path.substring(0, path.length() - "/pair".length());
      } else if (path.endsWith("/mcp")) {
        path = path.substring(0, path.length() - "/mcp".length());
      }
      if (!path.isEmpty() && !"/".equals(path)) {
        if (path.endsWith("/")) path = path.substring(0, path.length() - 1);
        origin.append(path);
      }
    }

    String extractedToken = extractTokenParam(uri.getRawFragment());
    if (extractedToken.isEmpty()) extractedToken = extractTokenParam(uri.getRawQuery());
    String effectiveToken = !tok.isEmpty() ? tok : extractedToken;
    if (effectiveToken.isEmpty()) {
      throw new T3Exception("Enter a pairing token or bearer access token.", 0, false);
    }
    if (effectiveToken.startsWith("t3bs_")) {
      return new PairingInput(origin.toString(), effectiveToken, "");
    }
    return new PairingInput(origin.toString(), "", effectiveToken);
  }

  static String exchangeBootstrapToken(String baseUrl, String bootstrapToken, Transport transport)
      throws T3Exception {
    Transport http = transport != null ? transport : defaultTransport();
    String url = Credentials.normalizeServerUrl(baseUrl) + "/oauth/token";
    String form =
        "grant_type="
            + urlEncode("urn:ietf:params:oauth:grant-type:token-exchange")
            + "&subject_token="
            + urlEncode(bootstrapToken)
            + "&subject_token_type="
            + urlEncode("urn:t3:params:oauth:token-type:environment-bootstrap")
            + "&requested_token_type="
            + urlEncode("urn:t3:params:oauth:token-type:access_token")
            + "&client_label="
            + urlEncode("Kotodama Pocket")
            + "&client_device_type="
            + urlEncode("mobile")
            + "&client_os="
            + urlEncode("Android");
    Map<String, String> headers = new LinkedHashMap<>();
    headers.put("Content-Type", "application/x-www-form-urlencoded");
    headers.put("Accept", "application/json");
    try {
      HttpResponse res = http.post(url, headers, form);
      if (res.status < 200 || res.status >= 300) {
        String msg = extractOAuthError(res.body);
        throw new T3Exception(
            msg != null ? msg : "Pairing failed (HTTP " + res.status + ").",
            res.status,
            res.status >= 500 || res.status == 429);
      }
      JSONObject json = new JSONObject(res.body);
      String accessToken = json.optString("access_token", "").trim();
      if (accessToken.isEmpty()) {
        throw new T3Exception("T3 pairing response did not include access_token.", res.status, false);
      }
      return accessToken;
    } catch (T3Exception e) {
      throw e;
    } catch (IOException e) {
      throw new T3Exception("Cannot reach T3 server for pairing: " + e.getMessage(), 0, true);
    } catch (Exception e) {
      throw new T3Exception("Invalid pairing response from T3 server.", 0, false);
    }
  }

  List<Project> listProjects() throws T3Exception {
    JSONObject args = new JSONObject();
    putJson(args, "limit", 50);
    JSONObject result = callTool("t3_project_list", args);
    JSONArray arr = result.optJSONArray("projects");
    List<Project> out = new ArrayList<>();
    if (arr != null) {
      for (int i = 0; i < arr.length(); i++) {
        JSONObject item = arr.optJSONObject(i);
        if (item == null) continue;
        String id = firstNonEmpty(item.optString("id", ""), item.optString("projectId", ""));
        String root = item.optString("workspaceRoot", "");
        String title = item.optString("title", "");
        if (title.isEmpty() && !root.isEmpty()) {
          int slash = root.lastIndexOf('/');
          title = slash >= 0 && slash + 1 < root.length() ? root.substring(slash + 1) : root;
        }
        String activity =
            firstNonEmpty(
                item.optString("lastActivity", ""),
                item.optString("updatedAt", ""),
                item.optString("createdAt", ""));
        JSONObject modelSel = item.optJSONObject("defaultModelSelection");
        String provider = "";
        String model = "";
        if (modelSel != null) {
          provider =
              firstNonEmpty(
                  modelSel.optString("instanceId", ""),
                  modelSel.optString("provider", ""),
                  modelSel.optString("providerInstanceId", ""));
          model = modelSel.optString("model", "");
        }
        if (!id.isEmpty()) {
          out.add(new Project(id, title, root, activity, provider, model));
        }
      }
    }
    Collections.sort(
        out,
        (a, b) -> {
          int cmp = b.lastActivity.compareTo(a.lastActivity);
          if (cmp != 0) return cmp;
          return a.title.compareToIgnoreCase(b.title);
        });
    return out;
  }

  List<ThreadInfo> listThreads(String projectId) throws T3Exception {
    JSONObject args = new JSONObject();
    if (projectId != null && !projectId.isEmpty()) putJson(args, "projectId", projectId);
    putJson(args, "includeSubagents", false);
    putJson(args, "limit", 30);
    JSONObject result = callTool("t3_thread_list", args);
    JSONArray arr = result.optJSONArray("threads");
    List<ThreadInfo> out = new ArrayList<>();
    if (arr != null) {
      for (int i = 0; i < arr.length(); i++) {
        JSONObject item = arr.optJSONObject(i);
        if (item == null) continue;
        String id = firstNonEmpty(item.optString("threadId", ""), item.optString("id", ""));
        String title = item.optString("title", "");
        String status = item.optString("status", "");
        String updatedAt =
            firstNonEmpty(item.optString("updatedAt", ""), item.optString("createdAt", ""));
        if (!id.isEmpty()) {
          out.add(new ThreadInfo(id, title, status, updatedAt));
        }
      }
    }
    Collections.sort(out, (a, b) -> b.updatedAt.compareTo(a.updatedAt));
    return out;
  }

  boolean threadExists(String threadId) throws T3Exception {
    if (threadId == null || threadId.trim().isEmpty()) return false;
    try {
      JSONObject args = new JSONObject();
      putJson(args, "threadId", threadId.trim());
      callTool("t3_thread_read", args);
      return true;
    } catch (T3Exception e) {
      if (e.retryable) throw e;
      return false;
    }
  }

  String launchThread(
      String projectId, String title, String message, String provider, String model)
      throws T3Exception {
    JSONObject args = new JSONObject();
    putJson(args, "projectId", projectId);
    putJson(args, "title", title);
    putJson(args, "message", message);
    if (provider != null && !provider.isEmpty() && model != null && !model.isEmpty()) {
      JSONObject modelSelection = new JSONObject();
      putJson(modelSelection, "instanceId", provider);
      putJson(modelSelection, "model", model);
      putJson(args, "modelSelection", modelSelection);
    }
    JSONObject res = callTool("t3_thread_launch", args);
    String threadId = firstNonEmpty(res.optString("threadId", ""), res.optString("id", ""));
    if (threadId.isEmpty()) {
      throw new T3Exception("T3 did not return a thread ID.", 200, false);
    }
    return threadId;
  }

  void sendToThread(String threadId, String message) throws T3Exception {
    JSONObject args = new JSONObject();
    putJson(args, "threadId", threadId);
    putJson(args, "message", message);
    putJson(args, "mode", "auto");
    callTool("t3_thread_send", args);
  }

  private static void putJson(JSONObject obj, String key, Object value) {
    try {
      obj.put(key, value);
    } catch (Exception ignored) {
    }
  }

  void testConnection() throws T3Exception {
    listProjects();
  }

  JSONObject callTool(String toolName, JSONObject arguments) throws T3Exception {
    if (baseUrl.isEmpty() || bearerToken.isEmpty()) {
      throw new T3Exception("T3 Code server is not configured.", 0, false);
    }
    String mcpUrl = baseUrl + "/mcp";
    String sessionId = null;
    try {
      sessionId = initializeSession(mcpUrl);
      sendInitializedNotification(mcpUrl, sessionId);
      int callId = nextRpcId++;
      JSONObject req = new JSONObject();
      req.put("jsonrpc", "2.0");
      req.put("id", callId);
      req.put("method", "tools/call");
      JSONObject params = new JSONObject();
      params.put("name", toolName);
      params.put("arguments", arguments != null ? arguments : new JSONObject());
      req.put("params", params);

      HttpResponse res = transport.post(mcpUrl, mcpHeaders(sessionId), req.toString());
      checkHttpStatus(res);
      JSONObject rpc = parseMcpJsonRpc(res, callId);
      if (rpc.has("error") && !rpc.isNull("error")) {
        JSONObject err = rpc.getJSONObject("error");
        throw new T3Exception(
            err.optString("message", "T3 tool error"), res.status, res.status >= 500);
      }
      JSONObject result = rpc.optJSONObject("result");
      if (result == null) {
        return new JSONObject();
      }
      if (result.optBoolean("isError", false)) {
        String text = extractFirstText(result);
        throw new T3Exception(
            text.isEmpty() ? "T3 returned a tool error." : text, res.status, false);
      }
      JSONObject structured = result.optJSONObject("structuredContent");
      if (structured != null) return structured;
      String text = extractFirstText(result);
      if (text.startsWith("{")) {
        return new JSONObject(text);
      }
      return new JSONObject();
    } catch (T3Exception e) {
      throw e;
    } catch (IOException e) {
      throw new T3Exception("Cannot reach T3 server: " + e.getMessage(), 0, true);
    } catch (Exception e) {
      throw new T3Exception("Unexpected T3 response: " + e.getMessage(), 0, false);
    } finally {
      if (sessionId != null && !sessionId.isEmpty()) {
        transport.delete(mcpUrl, mcpHeaders(sessionId));
      }
    }
  }

  private String initializeSession(String mcpUrl) throws Exception {
    int initId = nextRpcId++;
    JSONObject req = new JSONObject();
    req.put("jsonrpc", "2.0");
    req.put("id", initId);
    req.put("method", "initialize");
    JSONObject params = new JSONObject();
    params.put("protocolVersion", PROTOCOL_VERSION);
    params.put("capabilities", new JSONObject());
    JSONObject clientInfo = new JSONObject();
    clientInfo.put("name", "kotodama-pocket");
    clientInfo.put("version", "1.0");
    params.put("clientInfo", clientInfo);
    req.put("params", params);

    HttpResponse res = transport.post(mcpUrl, mcpHeaders(null), req.toString());
    checkHttpStatus(res);
    JSONObject rpc = parseMcpJsonRpc(res, initId);
    if (rpc.has("error") && !rpc.isNull("error")) {
      JSONObject err = rpc.getJSONObject("error");
      throw new T3Exception(err.optString("message", "MCP initialize failed"), res.status, false);
    }
    return res.sessionId;
  }

  private void sendInitializedNotification(String mcpUrl, String sessionId) {
    try {
      JSONObject notif = new JSONObject();
      notif.put("jsonrpc", "2.0");
      notif.put("method", "notifications/initialized");
      notif.put("params", new JSONObject());
      transport.post(mcpUrl, mcpHeaders(sessionId), notif.toString());
    } catch (Exception ignored) {
    }
  }

  private Map<String, String> mcpHeaders(String sessionId) {
    Map<String, String> headers = new LinkedHashMap<>();
    headers.put("Authorization", "Bearer " + bearerToken);
    headers.put("Content-Type", "application/json");
    headers.put("Accept", "application/json, text/event-stream");
    headers.put("mcp-protocol-version", PROTOCOL_VERSION);
    if (sessionId != null && !sessionId.isEmpty()) {
      headers.put("mcp-session-id", sessionId);
    }
    return headers;
  }

  private static void checkHttpStatus(HttpResponse res) throws T3Exception {
    if (res.status == 401 || res.status == 403) {
      throw new T3Exception(
          "T3 server rejected the bearer token. Pair again in Setup.", res.status, false);
    }
    if (res.status < 200 || res.status >= 300) {
      boolean retryable = res.status == 429 || res.status >= 500;
      throw new T3Exception(
          "T3 server error (HTTP " + res.status + ").", res.status, retryable);
    }
  }

  static JSONObject parseMcpJsonRpc(HttpResponse res, int expectedId) throws Exception {
    String trimmed = res.body.trim();
    if (res.contentType.toLowerCase(Locale.US).contains("text/event-stream")
        || trimmed.startsWith("event:")
        || trimmed.startsWith("data:")) {
      JSONObject fallback = null;
      String[] lines = trimmed.split("\r?\n");
      StringBuilder dataBuf = new StringBuilder();
      for (int i = 0; i <= lines.length; i++) {
        String line = i < lines.length ? lines[i] : "";
        if (line.startsWith("data:")) {
          if (dataBuf.length() > 0) dataBuf.append('\n');
          dataBuf.append(line.substring(5).trim());
        } else if (line.trim().isEmpty() && dataBuf.length() > 0) {
          String jsonText = dataBuf.toString().trim();
          dataBuf.setLength(0);
          if (jsonText.startsWith("{")) {
            JSONObject obj = new JSONObject(jsonText);
            if (obj.optInt("id", -1) == expectedId) return obj;
            fallback = obj;
          }
        }
      }
      if (fallback != null) return fallback;
      throw new T3Exception("Empty SSE response from T3 MCP server.", res.status, true);
    }
    if (trimmed.isEmpty()) {
      throw new T3Exception("Empty response from T3 MCP server.", res.status, true);
    }
    return new JSONObject(trimmed);
  }

  private static String extractFirstText(JSONObject result) {
    JSONArray content = result.optJSONArray("content");
    if (content == null) return "";
    for (int i = 0; i < content.length(); i++) {
      JSONObject item = content.optJSONObject(i);
      if (item != null && "text".equals(item.optString("type"))) {
        return item.optString("text", "").trim();
      }
    }
    return "";
  }

  private static String extractTokenParam(String raw) {
    if (raw == null || raw.isEmpty()) return "";
    for (String part : raw.split("&")) {
      int eq = part.indexOf('=');
      if (eq <= 0) continue;
      String key = part.substring(0, eq).trim();
      String val = part.substring(eq + 1).trim();
      if ("token".equals(key) || "bootstrap_token".equals(key)) {
        try {
          return java.net.URLDecoder.decode(val, "UTF-8");
        } catch (Exception e) {
          return val;
        }
      }
    }
    return "";
  }

  private static String extractOAuthError(String body) {
    try {
      JSONObject json = new JSONObject(body);
      String desc = json.optString("error_description", "").trim();
      if (!desc.isEmpty()) return desc;
      String err = json.optString("error", "").trim();
      return err.isEmpty() ? null : err;
    } catch (Exception e) {
      return null;
    }
  }

  private static String urlEncode(String s) {
    try {
      return URLEncoder.encode(s, "UTF-8");
    } catch (Exception e) {
      return s;
    }
  }

  private static String firstNonEmpty(String... values) {
    for (String v : values) {
      if (v != null && !v.trim().isEmpty()) return v.trim();
    }
    return "";
  }

  private static String readStream(InputStream stream) throws IOException {
    if (stream == null) return "";
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buf = new byte[4096];
    int n;
    while ((n = stream.read(buf)) > 0) {
      out.write(buf, 0, n);
    }
    stream.close();
    return out.toString(StandardCharsets.UTF_8.name());
  }
}
