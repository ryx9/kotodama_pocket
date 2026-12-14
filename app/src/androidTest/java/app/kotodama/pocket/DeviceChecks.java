package app.kotodama.pocket;

import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.view.inspector.WindowInspector;
import android.widget.*;
import java.io.*;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/** Optional live checks require a test phone, USB fixture feed and an unused installation. */
public final class DeviceChecks extends Instrumentation {
  private Bundle args;
  private String stage;

  @Override
  public void onCreate(Bundle arguments) {
    args = arguments;
    start();
  }

  private static void verify(boolean value, String message) {
    if (!value) throw new AssertionError(message);
  }

  private <T> T main(Callable<T> body) throws Exception {
    FutureTask<T> task = new FutureTask<>(body);
    runOnMainSync(task);
    return task.get();
  }

  private static View find(View v, String text) {
    if (v instanceof TextView) {
      TextView t = (TextView) v;
      if (text.contentEquals(t.getText()) || text.equals(String.valueOf(t.getHint()))) return t;
    }
    if (v instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) v;
      for (int i = 0; i < g.getChildCount(); i++) {
        View hit = find(g.getChildAt(i), text);
        if (hit != null) return hit;
      }
    }
    return null;
  }

  private View waitFor(String text) throws Exception {
    stage = "Finding " + text;
    for (int i = 0; i < 120; i++) {
      View hit =
          main(
              () -> {
                for (View root : WindowInspector.getGlobalWindowViews()) {
                  View found = find(root, text);
                  if (found != null && found.isShown()) return found;
                }
                return null;
              });
      if (hit != null) return hit;
      Thread.sleep(100);
    }
    throw new AssertionError(stage);
  }

  private void click(String name) throws Exception {
    View v = waitFor(name);
    main(
        () -> {
          if (v.getParent() instanceof AdapterView) {
            AdapterView<?> list = (AdapterView<?>) v.getParent();
            int pos = list.getPositionForView(v);
            if (pos >= 0) {
              return list.performItemClick(v, pos, list.getItemIdAtPosition(pos));
            }
          }
          return v.performClick();
        });
  }

  private void shell(String command) throws Exception {
    try (InputStream in =
        new ParcelFileDescriptor.AutoCloseInputStream(
            getUiAutomation().executeShellCommand(command))) {
      while (in.read() != -1) {}
    }
  }

  @Override
  public void onStart() {
    Bundle report = new Bundle();
    try {
      stage = "Local checks";
      checkPipeline();
      checkLongRecording();
      for (int type : new int[] {0, 129, 145, 225, 18})
        verify(VoiceKeyboard.sensitive(type), "Sensitive field accepted");
      verify(!VoiceKeyboard.sensitive(InputType.TYPE_CLASS_TEXT), "Normal field blocked");
      byte[] wav = Capture.wave(new byte[32000]);
      verify(wav.length == 32044 && wav[0] == 'R' && wav[8] == 'W' && wav[36] == 'd', "WAV header");
      verify(Groq.status(429).getMessage().contains("limit"), "Rate limit");
      verify(Groq.status(401).getMessage().contains("key"), "Unauthorized");
      verify(
          TitleFormatter.makeDictationTitle("Hey, can you check why CI failed")
              .startsWith("VN: "),
          "VN task title");
      verify(VoiceKeyboard.isT3Package("com.t3tools.t3code"), "T3 package match");
      verify(!VoiceKeyboard.isT3Package("com.google.android.apps.messaging"), "Non-T3 package");
      verify(T3Config.isKotodamaProject("kotodama", "/dev/kotodama"), "Kotodama project match");
      verify(!T3Config.isKotodamaProject("other", "/dev/other"), "External project match");
      if (args != null && args.containsKey("background")) background();
      if (args != null && args.containsKey("capture")) captureSetupScreens();
      if (args != null && args.containsKey("socket")) live(args.getString("socket"));
      report.putString("result", "PASS");
      finish(Activity.RESULT_OK, report);
    } catch (Throwable e) {
      android.util.Log.e("PocketChecks", stage, e);
      report.putString("failed", stage + " (" + e.getClass().getSimpleName() + ")");
      finish(Activity.RESULT_CANCELED, report);
    }
  }

  private void captureViewPng(Activity activity, File outFile) throws Exception {
    waitForIdleSync();
    Thread.sleep(250);
    android.graphics.Bitmap bmp =
        main(
            () -> {
              View decor = activity.getWindow().getDecorView();
              int w = decor.getWidth();
              int h = decor.getHeight();
              android.graphics.Bitmap b =
                  android.graphics.Bitmap.createBitmap(
                      w, h, android.graphics.Bitmap.Config.ARGB_8888);
              android.graphics.Canvas canvas = new android.graphics.Canvas(b);
              decor.draw(canvas);
              return b;
            });
    try (FileOutputStream out = new FileOutputStream(outFile)) {
      bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
    } finally {
      bmp.recycle();
    }
  }

  private void captureScreenPng(File outFile) throws Exception {
    waitForIdleSync();
    Thread.sleep(300);
    android.graphics.Bitmap bmp =
        main(
            () -> {
              android.util.DisplayMetrics dm =
                  getTargetContext().getResources().getDisplayMetrics();
              android.graphics.Bitmap b =
                  android.graphics.Bitmap.createBitmap(
                      dm.widthPixels, dm.heightPixels, android.graphics.Bitmap.Config.ARGB_8888);
              android.graphics.Canvas canvas = new android.graphics.Canvas(b);
              canvas.drawColor(Appearance.paper(getTargetContext()));
              java.util.List<View> roots =
                  new java.util.ArrayList<>(WindowInspector.getGlobalWindowViews());
              roots.sort(
                  (a, z) -> Integer.compare(windowLayer(a), windowLayer(z)));
              int[] loc = new int[2];
              for (View root : roots) {
                if (!root.isShown() || root.getWidth() <= 0 || root.getHeight() <= 0) continue;
                root.getLocationOnScreen(loc);
                canvas.save();
                canvas.translate(loc[0], loc[1]);
                root.draw(canvas);
                canvas.restore();
              }
              return b;
            });
    try (FileOutputStream out = new FileOutputStream(outFile)) {
      bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
    } finally {
      bmp.recycle();
    }
  }

  private static int windowLayer(View root) {
    ViewGroup.LayoutParams lp = root.getLayoutParams();
    if (!(lp instanceof WindowManager.LayoutParams)) return 0;
    int type = ((WindowManager.LayoutParams) lp).type;
    if (type == WindowManager.LayoutParams.TYPE_INPUT_METHOD) return 1;
    if (type >= WindowManager.LayoutParams.FIRST_SUB_WINDOW
        && type <= WindowManager.LayoutParams.LAST_SUB_WINDOW) return 2;
    if (type >= WindowManager.LayoutParams.FIRST_SYSTEM_WINDOW) return 3;
    return 0;
  }

  private void captureSetupScreens() throws Exception {
    Context c = getTargetContext();
    int prevMode = Appearance.mode(c);
    Credentials creds = new Credentials(c);
    boolean hadT3 = creds.t3Configured();
    String prevUrl = hadT3 ? creds.readT3Url() : "";
    String prevToken = "";
    if (hadT3) {
      try {
        prevToken = creds.readT3Token();
      } catch (Exception e) {
        hadT3 = false;
      }
    }
    T3Config config = new T3Config(c);
    String prevPinnedId = config.pinnedThreadId();
    String prevPinnedTitle = config.pinnedThreadTitle();
    T3Route prevRoute = T3Route.load(c);
    String prevIme =
        android.provider.Settings.Secure.getString(
            c.getContentResolver(), android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
    File dir = c.getExternalFilesDir(null);
    if (dir == null) dir = c.getFilesDir();
    try {
      Appearance.select(c, 1);
      Setup light =
          (Setup)
              startActivitySync(
                  new Intent(c, Setup.class)
                      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
      waitFor("Try dictation");
      captureViewPng(light, new File(dir, "setup_dictate.png"));
      click("Connect");
      waitFor("Groq API key");
      captureViewPng(light, new File(dir, "setup_connect.png"));
      click("Settings");
      waitFor("Theme");
      captureViewPng(light, new File(dir, "setup_settings.png"));

      // Verify VoiceKeyboard T3 Project/Chat bar + ListPopupWindow dropdowns
      creds.saveT3("http://127.0.0.1:3773", "t3mcp_test");
      config.setPinnedThread("th-preview", "VN: Fix auth flow");
      T3Route.PROMPT.save(c);
      click("Dictate");
      EditText sample = (EditText) waitFor("Try dictation");
      shell("ime enable app.kotodama.pocket/.VoiceKeyboard");
      shell("ime set app.kotodama.pocket/.VoiceKeyboard");
      main(
          () -> {
            sample.requestFocus();
            light
                .getSystemService(InputMethodManager.class)
                .showSoftInput(sample, InputMethodManager.SHOW_FORCED);
            return null;
          });
      View record = waitFor("🎙 Record");
      verify(
          main(
              () ->
                  ((android.graphics.drawable.ColorDrawable)
                              ((View) record.getParent()).getBackground())
                          .getColor()
                      == Appearance.paper(c)),
          "Light keyboard theme background");
      waitFor("Ask · ★ VN: Fix auth flow");
      captureScreenPng(new File(dir, "ime_light_t3.png"));

      click("T3: Ask chat");
      waitFor(T3Route.ACTIVE.label);
      captureScreenPng(new File(dir, "ime_dropdown.png"));
      click(T3Route.ACTIVE.label);
      waitFor("T3: Active chat");
      waitFor("★ VN: Fix auth flow");
      main(() -> { light.finish(); return null; });

      Appearance.select(c, 2);
      Setup dark =
          (Setup)
              startActivitySync(
                  new Intent(c, Setup.class)
                      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
      EditText darkSample = (EditText) waitFor("Try dictation");
      captureViewPng(dark, new File(dir, "setup_dictate_dark.png"));
      main(
          () -> {
            darkSample.requestFocus();
            dark
                .getSystemService(InputMethodManager.class)
                .showSoftInput(darkSample, InputMethodManager.SHOW_FORCED);
            return null;
          });
      waitFor("★ VN: Fix auth flow");
      Thread.sleep(600);
      captureScreenPng(new File(dir, "ime_dark_t3.png"));
      main(() -> { dark.finish(); return null; });
    } finally {
      Appearance.select(c, prevMode);
      if (!hadT3 || prevUrl.isEmpty() || prevToken.isEmpty()) creds.clearT3();
      else creds.saveT3(prevUrl, prevToken);
      config.setPinnedThread(prevPinnedId, prevPinnedTitle);
      prevRoute.save(c);
      if (prevIme != null && !prevIme.isEmpty()) shell("ime set " + prevIme);
    }
  }

  private static void checkPipeline() throws Exception {
    class Fake implements Dictation.Provider {
      int cleans;
      String raw = "raw";
      boolean fail;

      public String transcribe(String key, byte[] clip) {
        return raw;
      }

      public String clean(String key, String transcript) throws IOException {
        cleans++;
        if (fail) throw new IOException("offline");
        return "cleaned";
      }
    }
    Fake backend = new Fake();
    byte[] clip = new byte[0];
    verify("cleaned".equals(Dictation.run(backend, "", clip, () -> true).text), "Cleanup result");
    backend.fail = true;
    Dictation.Result fallback = Dictation.run(backend, "", clip, () -> true);
    verify(fallback.rawOnly && "raw".equals(fallback.text), "Cleanup fallback");
    verify(Dictation.run(backend, "", clip, () -> false).text.isEmpty(), "Cancellation");
    backend.raw = "";
    verify(
        Dictation.run(backend, "", clip, () -> true).text.isEmpty() && backend.cleans == 2,
        "Empty speech");
  }

  private void checkLongRecording() throws Exception {
    try (Recording recording = new Recording(getTargetContext().getCacheDir())) {
      byte[] part = new byte[Recording.PART_BYTES];
      recording.append(part, 0, part.length);
      recording.append(part, 0, 64000);
      int[] calls = {0};
      Dictation.Provider provider =
          new Dictation.Provider() {
            public String transcribe(String key, byte[] wav) throws IOException {
              calls[0]++;
              if (calls[0] == 2) throw new IOException("retry");
              verify(wav.length == (calls[0] == 1 ? part.length : 64000) + 44, "Part size");
              return calls[0] == 1 ? "first" : "second";
            }

            public String clean(String key, String raw) {
              return raw;
            }
          };
      try {
        recording.process(provider, "", () -> true);
        throw new AssertionError("Expected failure");
      } catch (IOException expected) {
      }
      verify(
          recording.process(provider, "", () -> true).text.equals("first second") && calls[0] == 3,
          "Resume from failed part");
    }
  }

  private static boolean awaitMic(Activity activity) throws InterruptedException {
    for (int i = 0; i < 30; i++) {
      Thread.sleep(100);
      if (activity.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
          == android.content.pm.PackageManager.PERMISSION_GRANTED) return true;
    }
    return false;
  }

  private void checkOutputs(Setup activity, EditText sample) throws Exception {
    android.content.ClipboardManager clipboard =
        activity.getSystemService(android.content.ClipboardManager.class);
    ClipData saved = main(clipboard::getPrimaryClip);
    try {
      for (Output mode : Output.values()) {
        stage = "Checking destination " + mode.name();
        mode.save(activity);
        main(
            () -> {
              clipboard.setPrimaryClip(ClipData.newPlainText("Pocket check", "baseline"));
              sample.setText("before ");
              sample.setSelection(sample.length());
              sample.requestFocus();
              return null;
            });
        shell("ime set app.kotodama.pocket/.VoiceKeyboard");
        main(
            () ->
                activity
                    .getSystemService(InputMethodManager.class)
                    .showSoftInput(sample, InputMethodManager.SHOW_IMPLICIT));
        DictationService service = startFixtureSession();
        main(
            () -> {
              service.finishTranscript(new Dictation.Result("result", false));
              return null;
            });
        String expected = mode == Output.COPY ? "before " : "before result";
        String copied = mode == Output.INSERT ? "baseline" : "result";
        boolean delivered = false;
        for (int i = 0; i < 40; i++) {
          delivered =
              main(
                  () -> {
                    ClipData item = clipboard.getPrimaryClip();
                    return expected.contentEquals(sample.getText())
                        && item != null
                        && copied.contentEquals(item.getItemAt(0).getText());
                  });
          if (delivered) break;
          Thread.sleep(100);
        }
        verify(delivered, "Delivery " + mode.name());
      }
    } finally {
      main(
          () -> {
            if (saved != null) clipboard.setPrimaryClip(saved);
            else clipboard.clearPrimaryClip();
            return null;
          });
    }
  }

  // Keep the real service, editor identity and notification. Replace only the live mic input.
  private DictationService startFixtureSession() throws Exception {
    click("🎙 Record");
    waitFor("●  Recording");
    return main(() -> {
      DictationService service = DictationService.active;
      service.releaseSessionResources();
      return service;
    });
  }

  private Notification recordingNotification(Context c) throws Exception {
    NotificationManager manager = c.getSystemService(NotificationManager.class);
    for (int i = 0; i < 100; i++) {
      for (android.service.notification.StatusBarNotification posted : manager.getActiveNotifications()) {
        Notification n = posted.getNotification();
        if (posted.getId() == 1 && n.actions != null && n.actions.length == 2) return n;
      }
      Thread.sleep(50);
    }
    throw new AssertionError("Recording controls missing from notification");
  }

  private void background() throws Exception {
    Context c = getTargetContext();
    Output previous = Output.load(c);
    Setup activity = (Setup) startActivitySync(
        new Intent(c, Setup.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    EditText sample = (EditText) waitFor("Try dictation");
    android.content.ClipboardManager clipboard = c.getSystemService(android.content.ClipboardManager.class);
    ClipData saved = main(clipboard::getPrimaryClip);
    try {
      Output.INSERT.save(c);
      shell("ime set app.kotodama.pocket/.VoiceKeyboard");
      main(() -> {
        sample.requestFocus();
        return activity.getSystemService(InputMethodManager.class).showSoftInput(sample, 0);
      });
      if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
          != android.content.pm.PackageManager.PERMISSION_GRANTED) {
        click("Allow recording notifications");
        for (int i = 0; i < 40; i++) {
          android.view.accessibility.AccessibilityNodeInfo root = getUiAutomation().getRootInActiveWindow();
          if (root != null) {
            java.util.List<android.view.accessibility.AccessibilityNodeInfo> options =
                root.findAccessibilityNodeInfosByViewId("com.android.permissioncontroller:id/permission_allow_button");
            if (!options.isEmpty()) {
              options.get(0).performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK);
              break;
            }
          }
          Thread.sleep(150);
        }
        main(() -> {
          sample.requestFocus();
          return activity.getSystemService(InputMethodManager.class).showSoftInput(sample, 0);
        });
      }
      checkOutputs(activity, sample);
      Output.INSERT.save(c);
      DictationService switched = startFixtureSession();
      String existing = main(() -> sample.getText().toString());
      main(() -> {
        sample.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        activity.getSystemService(InputMethodManager.class).restartInput(sample);
        return null;
      });
      waitForIdleSync();
      main(() -> {
        switched.finishTranscript(new Dictation.Result("fallback", true));
        return null;
      });
      waitFor("Dictation unavailable in this field");
      verify(main(() -> existing.contentEquals(sample.getText()) &&
          "fallback".contentEquals(clipboard.getPrimaryClip().getItemAt(0).getText())),
          "Password-field fallback");
      main(() -> {
        sample.setInputType(InputType.TYPE_CLASS_TEXT);
        activity.getSystemService(InputMethodManager.class).restartInput(sample);
        return null;
      });
      waitForIdleSync();
      click("🎙 Record");
      waitFor("●  Recording");
      Notification quick = recordingNotification(c);
      quick.actions[0].actionIntent.send();
      for (int i = 0; i < 100 && main(() -> DictationService.active != null &&
          DictationService.active.state == DictationService.State.RECORDING); i++) Thread.sleep(50);
      verify(main(() -> DictationService.active == null ||
          DictationService.active.state != DictationService.State.RECORDING), "Notification stop failed");
      main(() -> { DictationService.cancelSession(); return null; });
      click("🎙 Record");
      waitFor("●  Recording");
      DictationService original = main(() -> DictationService.active);
      long start = main(() -> original.recordingStart);
      shell("cmd statusbar expand-notifications");
      Thread.sleep(1100);
      shell("cmd statusbar collapse");
      Thread.sleep(700);
      shell("input keyevent BACK");
      shell("input keyevent HOME");
      Thread.sleep(800);
      verify(main(() -> original == DictationService.active &&
          original.state == DictationService.State.RECORDING && start == original.recordingStart),
          "Recording interrupted while away");
      main(() -> { activity.finishAndRemoveTask(); return null; });
      Thread.sleep(121000);
      verify(main(() -> original == DictationService.active && original.state == DictationService.State.RECORDING),
          "Removing the app task stopped the recording");
      if (Build.VERSION.SDK_INT >= 29) {
        verify(c.getSystemService(android.media.AudioManager.class).getActiveRecordingConfigurations()
            .stream().anyMatch(config -> !config.isClientSilenced() &&
                config.getClientAudioSource() == android.media.MediaRecorder.AudioSource.MIC),
            "Background microphone silenced");
      }
      Notification n = recordingNotification(c);
      n.actions[1].actionIntent.send();
      for (int i = 0; i < 50 && main(() -> DictationService.active != null); i++) Thread.sleep(100);
      verify(main(() -> DictationService.active == null), "Notification cancel failed");

      shell("am start -n app.kotodama.pocket/.Setup");
      EditText field = (EditText) waitFor("Try dictation");
      main(() -> {
        field.requestFocus();
        return c.getSystemService(InputMethodManager.class).showSoftInput(field, 0);
      });
      String before = main(() -> field.getText().toString());
      Output.INSERT.save(c);
      DictationService service = startFixtureSession();
      n.actions[1].actionIntent.send();
      waitForIdleSync();
      verify(main(() -> service == DictationService.active), "Stale notification canceled new recording");
      Recording fixture = new Recording(c.getCacheDir());
      try (InputStream input = new ParcelFileDescriptor.AutoCloseInputStream(
          getUiAutomation().executeShellCommand("cat /data/local/tmp/pocket-test-speech.wav"))) {
        DataInputStream audio = new DataInputStream(input);
        audio.readFully(new byte[44]);
        byte[] buf = new byte[8192];
        int count;
        while ((count = audio.read(buf)) > 0) fixture.append(buf, 0, count);
      }
      main(() -> {
        service.transcribe(fixture);
        return null;
      });
      shell("am start -a android.settings.SETTINGS");
      for (int i = 0; i < 900 && main(() -> DictationService.active != null); i++) {
        if (main(() -> service.state == DictationService.State.RETRY ||
              service.state == DictationService.State.REVIEW)) throw new AssertionError(main(() -> service.status));
        Thread.sleep(100);
      }
      verify(main(() -> DictationService.active == null), "Transcription timed out");
      shell("am start -n app.kotodama.pocket/.Setup");
      waitFor("Try dictation");
      verify(main(() -> clipboard.getPrimaryClip().getItemAt(0).getText().toString()
          .toLowerCase(java.util.Locale.ROOT).contains("country")), "Missing background transcript");
      verify(main(() -> before.contentEquals(field.getText())), "Wrote to background field");
      verify("app.kotodama.pocket/.VoiceKeyboard".equals(android.provider.Settings.Secure.getString(
          c.getContentResolver(), android.provider.Settings.Secure.DEFAULT_INPUT_METHOD)), "Keyboard switched");
    } finally {
      main(() -> {
        DictationService.cancelSession();
        if (saved != null) clipboard.setPrimaryClip(saved);
        else clipboard.clearPrimaryClip();
        return null;
      });
      previous.save(c);
    }
  }

  private void live(String name) throws Exception {
    Context c = getTargetContext();
    Credentials creds = new Credentials(c);
    byte[] clip;
    String token;
    try (LocalServerSocket server = new LocalServerSocket(name);
        LocalSocket peer = server.accept();
        DataInputStream input = new DataInputStream(peer.getInputStream())) {
      verify(
          peer.getPeerCredentials().getUid() == 2000 || peer.getPeerCredentials().getUid() == 0,
          "USB shell required");
      token = input.readUTF();
      int length = input.readInt();
      verify(length > 44 && length < 4000000, "Fixture size");
      clip = new byte[length];
      input.readFully(clip);
    }
    stage = "Checking for unrelated saved credentials";
    Models defaults = new Models(" ", "");
    verify(
        Models.WHISPER.equals(defaults.speech) && Models.CLEANUP.equals(defaults.cleanup),
        "Model defaults");
    verify(!creds.configured() || token.equals(creds.read()), "Use an unused installation");
    boolean hadKey = creds.configured();
    Output oldOutput = Output.load(c);
    int original = Appearance.mode(c);
    try {
      Output.INSERT.save(c);
      stage = "Provider authentication";
      Groq.check(token);
      stage = "Invalid provider key";
      try {
        Groq.check("invalid-testing-key");
        throw new AssertionError("Accepted invalid key");
      } catch (Groq.Failure expected) {
        verify(expected.getMessage().contains("key"), "Expected auth error");
      }
      Appearance.select(c, 2);
      verify(Appearance.dark(c), "Dark mode");
      Appearance.select(c, 1);
      verify(!Appearance.dark(c), "Light mode");
      Appearance.select(c, 2);
      Setup activity =
          (Setup)
              startActivitySync(new Intent(c, Setup.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      if (activity.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
          != android.content.pm.PackageManager.PERMISSION_GRANTED) {
        click("Allow microphone");
        stage = "Microphone permission dialog";
        for (int i = 0; i < 50; i++) {
          android.view.accessibility.AccessibilityNodeInfo root =
              getUiAutomation().getRootInActiveWindow();
          if (root != null) {
            java.util.List<android.view.accessibility.AccessibilityNodeInfo> buttons =
                root.findAccessibilityNodeInfosByViewId(
                    "com.android.permissioncontroller:id/permission_allow_foreground_only_button");
            if (buttons.isEmpty())
              buttons = root.findAccessibilityNodeInfosByText("While using the app");
            if (!buttons.isEmpty()) {
              buttons
                  .get(0)
                  .performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK);
              break;
            }
          }
          Thread.sleep(100);
        }
        verify(
            activity.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED
                || awaitMic(activity),
            "Permission missing");
      }
      stage = "Microphone capture and stop";
      Capture capture = new Capture();
      java.util.concurrent.CountDownLatch stopped = new java.util.concurrent.CountDownLatch(1);
      java.util.concurrent.atomic.AtomicBoolean healthy =
          new java.util.concurrent.atomic.AtomicBoolean();
      capture.start(
          c.getCacheDir(),
          (bytes, error) -> {
            healthy.set((bytes != null) || "No speech detected. Try again.".equals(error));
            if (bytes != null) bytes.close();
            stopped.countDown();
          });
      Thread.sleep(700);
      capture.stop();
      verify(
          stopped.await(5, java.util.concurrent.TimeUnit.SECONDS) && healthy.get(),
          "Microphone capture failed");
      click("Connect");
      EditText key = (EditText) waitFor("Groq API key");
      main(
          () -> {
            key.setText(token);
            return null;
          });
      click("Test and save key");
      waitFor("Connected. Key saved on this device.");
      verify(token.equals(creds.read()), "Keystore round trip");
      click("Dictate");
      EditText sample = (EditText) waitFor("Try dictation");
      main(
          () -> {
            sample.requestFocus();
            activity
                .getSystemService(InputMethodManager.class)
                .showSoftInput(sample, InputMethodManager.SHOW_IMPLICIT);
            return null;
          });
      String previous =
          android.provider.Settings.Secure.getString(
              c.getContentResolver(), android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
      shell("ime enable app.kotodama.pocket/.VoiceKeyboard");
      shell("ime set app.kotodama.pocket/.VoiceKeyboard");
      main(
          () ->
              activity
                  .getSystemService(InputMethodManager.class)
                  .showSoftInput(sample, InputMethodManager.SHOW_IMPLICIT));
      View record = waitFor("🎙 Record");
      verify(
          main(
              () ->
                  ((android.graphics.drawable.ColorDrawable)
                              ((View) record.getParent()).getBackground())
                          .getColor()
                      == Appearance.paper(c)),
          "Keyboard theme background");
      main(
          () -> {
            sample.setInputType(129);
            activity.getSystemService(InputMethodManager.class).restartInput(sample);
            return null;
          });
      waitFor("Dictation unavailable in this field");
      verify(main(() -> !record.isEnabled()), "Password field can record");
      main(
          () -> {
            sample.setInputType(1);
            activity.getSystemService(InputMethodManager.class).restartInput(sample);
            return null;
          });
      waitFor("Ready to dictate");
      click("🎙 Record");
      waitFor("●  Recording");
      waitFor("■  Stop and transcribe");
      Thread.sleep(121000);
      waitFor("●  Recording");
      click("Cancel");
      waitFor("Canceled");
      // Substitute a known utterance at the capture boundary. The actual network,
      // clipboard-independent editor insertion and IME switch run normally.
      DictationService service = startFixtureSession();
      creds.save("invalid-testing-key");
      main(
          () -> {
            Recording audio = new Recording(c.getCacheDir());
            audio.append(clip, 44, clip.length - 44);
            service.transcribe(audio);
            return null;
          });
      waitFor("Retry transcription");
      verify(main(() -> sample.getText().length() == 0), "Failed request inserted text");
      creds.save(token);
      click("Retry transcription");
      stage = "Live transcription, cleanup and editor insertion";
      for (int i = 0; i < 1000; i++) {
        String action = main(() -> ((Button) record).getText().toString());
        if ("Insert text".equals(action)) {
          stage = "Live cleanup must succeed";
          verify(!main(() -> service.status.contains("Cleanup unavailable")), stage);
          click("Insert text");
        }
        if ("Retry transcription".equals(action)) {
          stage = "Retry failed: " + main(() -> service.status);
          throw new AssertionError(stage);
        }
        if (main(
            () ->
                sample
                    .getText()
                    .toString()
                    .toLowerCase(java.util.Locale.ROOT)
                    .contains("country"))) {
          waitFor("🎙 Record");
          click("Back to typing");
          stage = "Explicit return to previous keyboard";
          for (int j = 0; j < 50; j++) {
            String current =
                android.provider.Settings.Secure.getString(
                    c.getContentResolver(), android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
            if (previous.equals(current)) {
              checkOutputs(activity, sample);
              return;
            }
            Thread.sleep(100);
          }
          throw new AssertionError(stage);
        }
        Thread.sleep(100);
      }
      throw new AssertionError(stage);
    } finally {
      if (hadKey) creds.save(token);
      else creds.clear();
      oldOutput.save(c);
      Appearance.select(c, original);
    }
  }
}
