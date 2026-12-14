package app.kotodama.pocket;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Persists T3 routing preferences and resolves target project, model defaults, and Kotodama vs
 * external project chat behavior.
 */
final class T3Config {
  static final String DEFAULT_KOTODAMA_PROVIDER = "antigravity";
  static final String DEFAULT_KOTODAMA_MODEL = "gemini-4-neon";
  static final int DEFAULT_PICKER_TIMEOUT_SECONDS = 8;

  private static final String KEY_SELECTED_PROJECT_ID = "selected_project_id";
  private static final String KEY_SELECTED_PROJECT_TITLE = "selected_project_title";
  private static final String KEY_SELECTED_PROJECT_ROOT = "selected_project_root";
  private static final String KEY_LATEST_PROJECT_ID = "latest_project_id";
  private static final String KEY_LATEST_PROJECT_TITLE = "latest_project_title";
  private static final String KEY_PINNED_THREAD_ID = "pinned_thread_id";
  private static final String KEY_PINNED_THREAD_TITLE = "pinned_thread_title";
  private static final String KEY_OVERRIDE_PROVIDER = "override_provider";
  private static final String KEY_OVERRIDE_MODEL = "override_model";
  private static final String KEY_PICKER_TIMEOUT = "picker_timeout_seconds";

  interface KeyValueStore {
    String getString(String key, String defValue);

    int getInt(String key, int defValue);

    void putString(String key, String value);

    void putInt(String key, int value);

    void remove(String key);
  }

  static final class ModelSelection {
    final String provider;
    final String model;

    ModelSelection(String provider, String model) {
      this.provider = provider;
      this.model = model;
    }
  }

  static final class MapStore implements KeyValueStore {
    private final Map<String, Object> map = new HashMap<>();

    @Override
    public String getString(String key, String defValue) {
      Object v = map.get(key);
      return v instanceof String ? (String) v : defValue;
    }

    @Override
    public int getInt(String key, int defValue) {
      Object v = map.get(key);
      return v instanceof Integer ? (Integer) v : defValue;
    }

    @Override
    public void putString(String key, String value) {
      map.put(key, value);
    }

    @Override
    public void putInt(String key, int value) {
      map.put(key, value);
    }

    @Override
    public void remove(String key) {
      map.remove(key);
    }
  }

  private final KeyValueStore store;

  T3Config(Context context) {
    final SharedPreferences prefs = context.getSharedPreferences("t3_config", 0);
    this.store =
        new KeyValueStore() {
          @Override
          public String getString(String key, String defValue) {
            return prefs.getString(key, defValue);
          }

          @Override
          public int getInt(String key, int defValue) {
            return prefs.getInt(key, defValue);
          }

          @Override
          public void putString(String key, String value) {
            prefs.edit().putString(key, value).apply();
          }

          @Override
          public void putInt(String key, int value) {
            prefs.edit().putInt(key, value).apply();
          }

          @Override
          public void remove(String key) {
            prefs.edit().remove(key).apply();
          }
        };
  }

  T3Config(KeyValueStore store) {
    this.store = store;
  }

  static boolean isKotodamaProject(T3Client.Project project) {
    if (project == null) return false;
    return isKotodamaProject(project.title, project.workspaceRoot);
  }

  static boolean isKotodamaProject(String title, String workspaceRoot) {
    if (matchesKotodamaName(title)) return true;
    if (workspaceRoot != null && !workspaceRoot.trim().isEmpty()) {
      String clean = workspaceRoot.trim();
      while (clean.endsWith("/") && clean.length() > 1) {
        clean = clean.substring(0, clean.length() - 1);
      }
      int slash = clean.lastIndexOf('/');
      String base = slash >= 0 ? clean.substring(slash + 1) : clean;
      return matchesKotodamaName(base);
    }
    return false;
  }

  private static boolean matchesKotodamaName(String name) {
    if (name == null) return false;
    String n = name.trim().toLowerCase(Locale.US);
    return "kotodama".equals(n)
        || "kotodama_pocket".equals(n)
        || "kotodama pocket".equals(n)
        || "kotodama-pocket".equals(n);
  }

  String selectedProjectId() {
    return store.getString(KEY_SELECTED_PROJECT_ID, "");
  }

  String selectedProjectTitle() {
    return store.getString(KEY_SELECTED_PROJECT_TITLE, "");
  }

  String latestProjectTitle() {
    return store.getString(KEY_LATEST_PROJECT_TITLE, "");
  }

  void selectProject(T3Client.Project project) {
    if (project == null) {
      useLatestProject();
      return;
    }
    String prevId = selectedProjectId();
    store.putString(KEY_SELECTED_PROJECT_ID, project.id);
    store.putString(KEY_SELECTED_PROJECT_TITLE, project.title);
    store.putString(KEY_SELECTED_PROJECT_ROOT, project.workspaceRoot);
    rememberProject(project);
    if (!project.id.equals(prevId)) {
      clearPinnedThread();
    }
  }

  void useLatestProject() {
    boolean hadSelected = !selectedProjectId().isEmpty();
    store.remove(KEY_SELECTED_PROJECT_ID);
    store.remove(KEY_SELECTED_PROJECT_TITLE);
    store.remove(KEY_SELECTED_PROJECT_ROOT);
    if (hadSelected) {
      clearPinnedThread();
    }
  }

  void rememberProject(T3Client.Project project) {
    if (project == null) return;
    store.putString(KEY_LATEST_PROJECT_ID, project.id);
    store.putString(KEY_LATEST_PROJECT_TITLE, project.title);
  }

  T3Client.Project targetProject(List<T3Client.Project> projects) {
    if (projects == null || projects.isEmpty()) return null;
    String selectedId = selectedProjectId();
    if (!selectedId.isEmpty()) {
      for (T3Client.Project p : projects) {
        if (selectedId.equals(p.id)) {
          store.putString(KEY_SELECTED_PROJECT_TITLE, p.title);
          store.putString(KEY_SELECTED_PROJECT_ROOT, p.workspaceRoot);
          return p;
        }
      }
      // Selected project disappeared on server; revert cleanly to latest.
      useLatestProject();
    }
    return projects.get(0);
  }

  String targetSummary() {
    String selected = selectedProjectTitle();
    if (!selected.isEmpty()) return selected;
    String latest = latestProjectTitle();
    return latest.isEmpty() ? "Latest project" : "Latest (" + latest + ")";
  }

  String pinnedThreadId() {
    return store.getString(KEY_PINNED_THREAD_ID, "");
  }

  String pinnedThreadTitle() {
    return store.getString(KEY_PINNED_THREAD_TITLE, "");
  }

  String chatSummary() {
    String id = pinnedThreadId();
    if (id.isEmpty()) return "";
    String title = pinnedThreadTitle();
    return !title.isEmpty() ? title : id.substring(0, Math.min(8, id.length()));
  }

  void setPinnedThread(String threadId, String title) {
    if (threadId == null || threadId.trim().isEmpty()) {
      clearPinnedThread();
      return;
    }
    store.putString(KEY_PINNED_THREAD_ID, threadId.trim());
    store.putString(KEY_PINNED_THREAD_TITLE, title == null ? "" : title.trim());
  }

  void clearPinnedThread() {
    store.remove(KEY_PINNED_THREAD_ID);
    store.remove(KEY_PINNED_THREAD_TITLE);
  }

  String overrideProvider() {
    return store.getString(KEY_OVERRIDE_PROVIDER, "");
  }

  String overrideModel() {
    return store.getString(KEY_OVERRIDE_MODEL, "");
  }

  void setModelOverride(String provider, String model) {
    String p = provider == null ? "" : provider.trim();
    String m = model == null ? "" : model.trim();
    if (p.isEmpty() && m.isEmpty()) {
      store.remove(KEY_OVERRIDE_PROVIDER);
      store.remove(KEY_OVERRIDE_MODEL);
    } else {
      store.putString(KEY_OVERRIDE_PROVIDER, p);
      store.putString(KEY_OVERRIDE_MODEL, m);
    }
  }

  int pickerTimeoutSeconds() {
    return Math.max(0, store.getInt(KEY_PICKER_TIMEOUT, DEFAULT_PICKER_TIMEOUT_SECONDS));
  }

  void setPickerTimeoutSeconds(int seconds) {
    store.putInt(KEY_PICKER_TIMEOUT, Math.max(0, seconds));
  }

  ModelSelection resolveModel(T3Client.Project project) {
    String ovProvider = overrideProvider();
    String ovModel = overrideModel();
    String projProvider = project != null ? project.defaultProvider : "";
    String projModel = project != null ? project.defaultModel : "";

    if (isKotodamaProject(project)) {
      if (!ovProvider.isEmpty() || !ovModel.isEmpty()) {
        String provider = ovProvider.isEmpty() ? DEFAULT_KOTODAMA_PROVIDER : ovProvider;
        String model =
            !ovModel.isEmpty()
                ? ovModel
                : (DEFAULT_KOTODAMA_PROVIDER.equals(provider) ? DEFAULT_KOTODAMA_MODEL : "");
        return !provider.isEmpty() && !model.isEmpty() ? new ModelSelection(provider, model) : null;
      }
      if (!projProvider.isEmpty() && !projModel.isEmpty()) {
        return new ModelSelection(projProvider, projModel);
      }
      return new ModelSelection(DEFAULT_KOTODAMA_PROVIDER, DEFAULT_KOTODAMA_MODEL);
    }

    if (!projProvider.isEmpty() && !projModel.isEmpty()) {
      return new ModelSelection(projProvider, projModel);
    }
    if (!ovProvider.isEmpty() || !ovModel.isEmpty()) {
      String model =
          !ovModel.isEmpty()
              ? ovModel
              : (DEFAULT_KOTODAMA_PROVIDER.equals(ovProvider) ? DEFAULT_KOTODAMA_MODEL : "");
      return !ovProvider.isEmpty() && !model.isEmpty()
          ? new ModelSelection(ovProvider, model)
          : null;
    }
    return null;
  }
}
