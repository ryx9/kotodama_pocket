package app.kotodama.pocket;

import android.content.Context;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import org.json.JSONObject;

/**
 * Coordinates delivery of transcripts to remote T3 Code threads and persists unsent messages to
 * files/t3-outbox/ whenever the T3 server is unreachable.
 */
final class T3Outbox {
  static final class SendOutcome {
    final boolean delivered;
    final String threadId;
    final String projectTitle;
    final boolean createdNew;
    final File outboxFile;
    final String error;

    SendOutcome(
        boolean delivered,
        String threadId,
        String projectTitle,
        boolean createdNew,
        File outboxFile,
        String error) {
      this.delivered = delivered;
      this.threadId = threadId;
      this.projectTitle = projectTitle;
      this.createdNew = createdNew;
      this.outboxFile = outboxFile;
      this.error = error;
    }
  }

  static final class Entry {
    final File textFile;
    final String message;
    final String route;
    final String projectId;
    final String projectTitle;
    final String threadId;
    final String title;
    final String error;

    Entry(
        File textFile,
        String message,
        String route,
        String projectId,
        String projectTitle,
        String threadId,
        String title,
        String error) {
      this.textFile = textFile;
      this.message = message;
      this.route = route;
      this.projectId = projectId;
      this.projectTitle = projectTitle;
      this.threadId = threadId;
      this.title = title;
      this.error = error;
    }
  }

  static final class RetryResult {
    final int sent;
    final int failed;
    final String lastError;

    RetryResult(int sent, int failed, String lastError) {
      this.sent = sent;
      this.failed = failed;
      this.lastError = lastError;
    }
  }

  final File outboxDir;

  T3Outbox(File root) {
    this.outboxDir = new File(root, "t3-outbox");
  }

  static T3Outbox fromContext(Context context) {
    return new T3Outbox(context.getFilesDir());
  }

  SendOutcome deliver(
      T3Client client,
      T3Config config,
      String message,
      String route,
      String explicitTitle,
      String explicitProjectId,
      String explicitThreadId,
      boolean persistOnFailure) {
    String cleanMessage = message == null ? "" : message.trim();
    if (cleanMessage.isEmpty()) return null;

    String normalizedRoute = "new".equals(route) ? "new" : "active";
    String title =
        explicitTitle != null && !explicitTitle.trim().isEmpty()
            ? explicitTitle.trim()
            : TitleFormatter.makeDictationTitle(cleanMessage);

    T3Client.Project target = null;
    try {
      List<T3Client.Project> projects = client.listProjects();
      if (projects.isEmpty()) {
        throw new T3Client.T3Exception("No projects registered on T3 server.", 0, false);
      }
      if (explicitProjectId != null && !explicitProjectId.trim().isEmpty()) {
        for (T3Client.Project p : projects) {
          if (explicitProjectId.trim().equals(p.id)) {
            target = p;
            break;
          }
        }
      }
      if (target == null) {
        target = config.targetProject(projects);
      }
      if (target == null) {
        throw new T3Client.T3Exception("Could not resolve a T3 project.", 0, false);
      }

      boolean isKotodama = T3Config.isKotodamaProject(target);
      T3Config.ModelSelection model = config.resolveModel(target);
      String provider = model != null ? model.provider : null;
      String modelName = model != null ? model.model : null;

      String resolvedThreadId;
      boolean createdNew;
      if ("new".equals(normalizedRoute) || !isKotodama) {
        resolvedThreadId =
            client.launchThread(target.id, title, cleanMessage, provider, modelName);
        createdNew = true;
        if (isKotodama) {
          config.setPinnedThread(resolvedThreadId, title);
        }
      } else {
        String candidate =
            explicitThreadId != null && !explicitThreadId.trim().isEmpty()
                ? explicitThreadId.trim()
                : config.pinnedThreadId();
        if (!candidate.isEmpty() && client.threadExists(candidate)) {
          client.sendToThread(candidate, cleanMessage);
          resolvedThreadId = candidate;
          createdNew = false;
          if (!candidate.equals(config.pinnedThreadId())) {
            config.setPinnedThread(candidate, title);
          }
        } else {
          if (!candidate.isEmpty() && candidate.equals(config.pinnedThreadId())) {
            config.clearPinnedThread();
          }
          resolvedThreadId =
              client.launchThread(target.id, title, cleanMessage, provider, modelName);
          createdNew = true;
          config.setPinnedThread(resolvedThreadId, title);
        }
      }

      config.rememberProject(target);
      return new SendOutcome(true, resolvedThreadId, target.title, createdNew, null, null);
    } catch (Exception e) {
      String detail = e.getMessage() == null ? "T3 delivery failed." : e.getMessage();
      File saved = null;
      if (persistOnFailure) {
        saved =
            saveOutbox(
                cleanMessage,
                detail,
                explicitProjectId != null ? explicitProjectId : (target != null ? target.id : null),
                target != null ? target.title : null,
                normalizedRoute,
                explicitThreadId,
                title);
      }
      return new SendOutcome(
          false,
          null,
          target != null ? target.title : null,
          false,
          saved,
          detail);
    }
  }

  File saveOutbox(
      String message,
      String error,
      String projectId,
      String projectTitle,
      String route,
      String threadId,
      String title) {
    outboxDir.mkdirs();
    String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(new Date());
    File txt = new File(outboxDir, stamp + ".txt");
    int suffix = 1;
    while (txt.exists()) {
      txt = new File(outboxDir, stamp + "-" + (suffix++) + ".txt");
    }
    try {
      JSONObject meta = new JSONObject();
      meta.put("route", "new".equals(route) ? "new" : "active");
      if (projectId != null && !projectId.isEmpty()) meta.put("project", projectId);
      if (projectTitle != null && !projectTitle.isEmpty()) meta.put("project_title", projectTitle);
      if (threadId != null && !threadId.isEmpty()) meta.put("thread_id", threadId);
      if (title != null && !title.isEmpty()) meta.put("title", title);
      if (error != null && !error.isEmpty()) meta.put("error", error);
      meta.put("created_at_ms", System.currentTimeMillis());

      writeUtf8Atomic(metaFileFor(txt), meta.toString(2));
      writeUtf8Atomic(txt, message);
      return txt;
    } catch (Exception ignored) {
      return null;
    }
  }

  List<Entry> listPending() {
    if (!outboxDir.isDirectory()) return Collections.emptyList();
    File[] files = outboxDir.listFiles((d, name) -> name.endsWith(".txt"));
    if (files == null || files.length == 0) return Collections.emptyList();
    Arrays.sort(files, Comparator.comparing(File::getName));
    List<Entry> out = new ArrayList<>(files.length);
    for (File txt : files) {
      try {
        String message = readUtf8(txt);
        JSONObject meta = readMetaJson(metaFileFor(txt));
        out.add(
            new Entry(
                txt,
                message,
                meta.optString("route", "active"),
                emptyToNull(meta.optString("project", "")),
                emptyToNull(meta.optString("project_title", "")),
                emptyToNull(meta.optString("thread_id", "")),
                emptyToNull(meta.optString("title", "")),
                emptyToNull(meta.optString("error", ""))));
      } catch (Exception ignored) {
      }
    }
    return out;
  }

  int count() {
    if (!outboxDir.isDirectory()) return 0;
    File[] files = outboxDir.listFiles((d, name) -> name.endsWith(".txt"));
    return files == null ? 0 : files.length;
  }

  RetryResult retryAll(T3Client client, T3Config config) {
    List<Entry> entries = listPending();
    int sent = 0;
    int failed = 0;
    String lastError = null;
    for (Entry entry : entries) {
      SendOutcome outcome =
          deliver(
              client,
              config,
              entry.message,
              entry.route,
              entry.title,
              entry.projectId,
              entry.threadId,
              false);
      if (outcome == null || outcome.delivered) {
        delete(entry.textFile);
        sent++;
      } else {
        failed++;
        lastError = outcome.error;
      }
    }
    return new RetryResult(sent, failed, lastError);
  }

  void delete(File txtFile) {
    if (txtFile == null) return;
    metaFileFor(txtFile).delete();
    txtFile.delete();
  }

  int clear() {
    if (!outboxDir.isDirectory()) return 0;
    File[] files = outboxDir.listFiles();
    if (files == null) return 0;
    int removed = 0;
    for (File f : files) {
      if (f.isFile() && f.getName().endsWith(".txt")) removed++;
      f.delete();
    }
    return removed;
  }

  static File metaFileFor(File txtFile) {
    String name = txtFile.getName();
    int dot = name.lastIndexOf('.');
    String stem = dot > 0 ? name.substring(0, dot) : name;
    return new File(txtFile.getParentFile(), stem + ".json");
  }

  private static String emptyToNull(String s) {
    return s == null || s.trim().isEmpty() ? null : s.trim();
  }

  private static JSONObject readMetaJson(File file) {
    if (!file.isFile()) return new JSONObject();
    try {
      return new JSONObject(readUtf8(file));
    } catch (Exception e) {
      return new JSONObject();
    }
  }

  private static String readUtf8(File file) throws IOException {
    try (FileInputStream in = new FileInputStream(file)) {
      byte[] buf = new byte[(int) Math.min(1024 * 1024, file.length())];
      int n = 0;
      while (n < buf.length) {
        int r = in.read(buf, n, buf.length - n);
        if (r < 0) break;
        n += r;
      }
      return new String(buf, 0, n, StandardCharsets.UTF_8);
    }
  }

  private static void writeUtf8Atomic(File target, String content) throws IOException {
    File parent = target.getParentFile();
    if (parent != null) parent.mkdirs();
    File tmp = new File(parent, "." + target.getName() + ".tmp");
    byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
    try (FileOutputStream out = new FileOutputStream(tmp)) {
      out.write(bytes);
    }
    if (!tmp.renameTo(target)) {
      tmp.delete();
      try (FileOutputStream out = new FileOutputStream(target)) {
        out.write(bytes);
      }
    }
  }
}
