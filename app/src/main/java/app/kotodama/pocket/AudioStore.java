package app.kotodama.pocket;

import android.content.Context;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import org.json.JSONObject;

/**
 * Durable on-device audio storage for pending captures, failed retries, and archived clips,
 * preserving routing metadata in a JSON sidecar beside each WAV file.
 */
final class AudioStore {
  private static final String PREFS = "audio";
  private static final String KEY_KEEP_AUDIO = "keep_audio";
  static final int MAX_ARCHIVE_FILES = 100;

  static final class Metadata {
    String route = "active";
    String project;
    String projectTitle;
    String threadId;
    String delivery;
    long createdAtMs;
    int attempts;
    String lastError;

    Metadata() {
      this.createdAtMs = System.currentTimeMillis();
    }

    Metadata copy() {
      Metadata m = new Metadata();
      m.route = route;
      m.project = project;
      m.projectTitle = projectTitle;
      m.threadId = threadId;
      m.delivery = delivery;
      m.createdAtMs = createdAtMs;
      m.attempts = attempts;
      m.lastError = lastError;
      return m;
    }

    JSONObject toJson() {
      JSONObject obj = new JSONObject();
      try {
        obj.put("route", route == null || route.isEmpty() ? "active" : route);
        if (project != null && !project.isEmpty()) obj.put("project", project);
        if (projectTitle != null && !projectTitle.isEmpty()) obj.put("project_title", projectTitle);
        if (threadId != null && !threadId.isEmpty()) obj.put("thread_id", threadId);
        if (delivery != null && !delivery.isEmpty()) obj.put("delivery", delivery);
        obj.put("created_at_ms", createdAtMs);
        obj.put("attempts", attempts);
        if (lastError != null && !lastError.isEmpty()) obj.put("last_error", lastError);
      } catch (Exception ignored) {
      }
      return obj;
    }

    static Metadata fromJson(JSONObject obj) {
      Metadata m = new Metadata();
      if (obj == null) return m;
      m.route = optNonEmpty(obj, "route", "active");
      m.project = optNonEmpty(obj, "project", null);
      m.projectTitle = optNonEmpty(obj, "project_title", null);
      m.threadId = optNonEmpty(obj, "thread_id", null);
      m.delivery = optNonEmpty(obj, "delivery", null);
      long ts = obj.optLong("created_at_ms", 0L);
      if (ts > 0) m.createdAtMs = ts;
      m.attempts = Math.max(0, obj.optInt("attempts", 0));
      m.lastError = optNonEmpty(obj, "last_error", null);
      return m;
    }

    private static String optNonEmpty(JSONObject obj, String key, String fallback) {
      if (!obj.has(key) || obj.isNull(key)) return fallback;
      String value = obj.optString(key, "").trim();
      return value.isEmpty() ? fallback : value;
    }
  }

  final File pendingDir;
  final File failedDir;
  final File archiveDir;
  final File scratchDir;

  AudioStore(File root) {
    this.pendingDir = new File(root, "pending-audio");
    this.failedDir = new File(root, "failed-dictations");
    this.archiveDir = new File(root, "dictation-archive");
    this.scratchDir = new File(root, "scratch");
  }

  static AudioStore fromContext(Context context) {
    return new AudioStore(context.getFilesDir());
  }

  static boolean keepAudio(Context context) {
    return context.getSharedPreferences(PREFS, 0).getBoolean(KEY_KEEP_AUDIO, true);
  }

  static void setKeepAudio(Context context, boolean keep) {
    context.getSharedPreferences(PREFS, 0).edit().putBoolean(KEY_KEEP_AUDIO, keep).apply();
  }

  File createPendingWav(Recording recording, Metadata metadata) throws IOException {
    pendingDir.mkdirs();
    String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(new Date());
    File wav = new File(pendingDir, "dictation-" + stamp + ".wav");
    int suffix = 1;
    while (wav.exists()) {
      wav = new File(pendingDir, "dictation-" + stamp + "-" + (suffix++) + ".wav");
    }
    recording.writeWav(wav);
    writeMetadata(wav, metadata != null ? metadata : new Metadata());
    return wav;
  }

  File createPendingFromWavBytes(byte[] wavBytes, Metadata metadata) throws IOException {
    pendingDir.mkdirs();
    String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(new Date());
    File wav = new File(pendingDir, "dictation-" + stamp + ".wav");
    int suffix = 1;
    while (wav.exists()) {
      wav = new File(pendingDir, "dictation-" + stamp + "-" + (suffix++) + ".wav");
    }
    writeBytesAtomic(wav, wavBytes);
    writeMetadata(wav, metadata != null ? metadata : new Metadata());
    return wav;
  }

  static File metadataFileFor(File wavFile) {
    String name = wavFile.getName();
    int dot = name.lastIndexOf('.');
    String stem = dot > 0 ? name.substring(0, dot) : name;
    return new File(wavFile.getParentFile(), stem + ".json");
  }

  void writeMetadata(File wavFile, Metadata metadata) {
    if (wavFile == null || metadata == null) return;
    File jsonFile = metadataFileFor(wavFile);
    try {
      byte[] bytes = metadata.toJson().toString(2).getBytes(StandardCharsets.UTF_8);
      writeBytesAtomic(jsonFile, bytes);
    } catch (Exception ignored) {
    }
  }

  Metadata readMetadata(File wavFile) {
    if (wavFile == null) return new Metadata();
    File jsonFile = metadataFileFor(wavFile);
    if (!jsonFile.isFile()) return new Metadata();
    try (FileInputStream in = new FileInputStream(jsonFile)) {
      byte[] buf = new byte[(int) Math.min(65536, jsonFile.length())];
      int n = 0;
      while (n < buf.length) {
        int r = in.read(buf, n, buf.length - n);
        if (r < 0) break;
        n += r;
      }
      return Metadata.fromJson(new JSONObject(new String(buf, 0, n, StandardCharsets.UTF_8)));
    } catch (Exception e) {
      return new Metadata();
    }
  }

  List<File> listPending() {
    return listWavs(pendingDir, true);
  }

  List<File> listFailed() {
    return listWavs(failedDir, true);
  }

  List<File> listArchived() {
    return listWavs(archiveDir, false);
  }

  int countWaitingRetry() {
    return listFailed().size() + listPending().size();
  }

  File archive(File wavFile, boolean keepAudio) {
    if (wavFile == null) return null;
    File oldMeta = metadataFileFor(wavFile);
    if (!keepAudio) {
      wavFile.delete();
      oldMeta.delete();
      return null;
    }
    if (!wavFile.isFile()) {
      oldMeta.delete();
      return null;
    }
    archiveDir.mkdirs();
    File dest = uniqueTarget(archiveDir, wavFile.getName());
    if (moveFile(wavFile, dest)) {
      oldMeta.delete();
      pruneArchive(MAX_ARCHIVE_FILES);
      return dest;
    }
    return wavFile;
  }

  File markFailed(File wavFile, String error) {
    if (wavFile == null || !wavFile.isFile()) return null;
    Metadata meta = readMetadata(wavFile);
    meta.attempts += 1;
    meta.lastError = error;

    File oldMeta = metadataFileFor(wavFile);
    failedDir.mkdirs();
    File dest;
    if (failedDir.equals(wavFile.getParentFile())) {
      dest = wavFile;
    } else {
      dest = uniqueTarget(failedDir, wavFile.getName());
      if (!moveFile(wavFile, dest)) {
        writeMetadata(wavFile, meta);
        return wavFile;
      }
      oldMeta.delete();
    }
    writeMetadata(dest, meta);
    return dest;
  }

  void discard(File wavFile) {
    if (wavFile == null) return;
    metadataFileFor(wavFile).delete();
    wavFile.delete();
  }

  int clearArchive() {
    if (!archiveDir.isDirectory()) return 0;
    File[] files = archiveDir.listFiles();
    if (files == null) return 0;
    int removed = 0;
    for (File f : files) {
      if (f.isFile() && f.delete()) removed++;
    }
    return removed;
  }

  void pruneArchive(int maxFiles) {
    List<File> archived = listWavs(archiveDir, true);
    int excess = archived.size() - maxFiles;
    for (int i = 0; i < excess; i++) {
      archived.get(i).delete();
    }
  }

  private static List<File> listWavs(File dir, boolean ascending) {
    if (dir == null || !dir.isDirectory()) return Collections.emptyList();
    File[] entries = dir.listFiles((d, name) -> name.endsWith(".wav"));
    if (entries == null || entries.length == 0) return Collections.emptyList();
    Arrays.sort(
        entries,
        (a, b) -> ascending ? a.getName().compareTo(b.getName()) : b.getName().compareTo(a.getName()));
    return Arrays.asList(entries);
  }

  private static File uniqueTarget(File dir, String name) {
    File candidate = new File(dir, name);
    if (!candidate.exists()) return candidate;
    int dot = name.lastIndexOf('.');
    String stem = dot > 0 ? name.substring(0, dot) : name;
    String ext = dot > 0 ? name.substring(dot) : "";
    int suffix = 1;
    while (candidate.exists()) {
      candidate = new File(dir, stem + "-" + (suffix++) + ext);
    }
    return candidate;
  }

  private static void writeBytesAtomic(File target, byte[] bytes) throws IOException {
    File parent = target.getParentFile();
    if (parent != null) parent.mkdirs();
    File tmp = new File(parent, "." + target.getName() + ".tmp");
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

  private static boolean moveFile(File src, File dst) {
    if (src.equals(dst)) return true;
    File parent = dst.getParentFile();
    if (parent != null) parent.mkdirs();
    if (src.renameTo(dst)) return true;
    File tmp = new File(parent, "." + dst.getName() + ".tmp");
    try (FileInputStream in = new FileInputStream(src);
        FileOutputStream out = new FileOutputStream(tmp)) {
      byte[] buf = new byte[8192];
      int n;
      while ((n = in.read(buf)) > 0) {
        out.write(buf, 0, n);
      }
    } catch (IOException e) {
      tmp.delete();
      return false;
    }
    if (!tmp.renameTo(dst)) {
      tmp.delete();
      return false;
    }
    src.delete();
    return true;
  }
}
