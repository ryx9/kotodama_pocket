package app.kotodama.pocket;

import static org.junit.Assert.*;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class AudioStoreTest {
  @Rule public TemporaryFolder temp = new TemporaryFolder();

  @Test
  public void recordingWavRoundTripAndMetadata() throws Exception {
    File root = temp.newFolder("audio-root");
    AudioStore store = new AudioStore(root);
    AudioStore.Metadata meta = new AudioStore.Metadata();
    meta.route = "new";
    meta.project = "proj-1";
    meta.projectTitle = "kotodama";
    meta.threadId = "th-9";
    meta.delivery = "t3";

    File wav;
    try (Recording rec = new Recording(store.scratchDir)) {
      byte[] pcm = new byte[32000];
      for (int i = 0; i < pcm.length; i += 2) {
        short sample = (short) ((i * 7) % 10000);
        pcm[i] = (byte) (sample & 255);
        pcm[i + 1] = (byte) (sample >>> 8);
      }
      rec.append(pcm, 0, pcm.length);
      wav = store.createPendingWav(rec, meta);
    }

    assertTrue(wav.isFile());
    assertEquals(32044, wav.length());
    assertEquals(1, store.listPending().size());
    assertEquals(1, store.countWaitingRetry());

    AudioStore.Metadata loaded = store.readMetadata(wav);
    assertEquals("new", loaded.route);
    assertEquals("proj-1", loaded.project);
    assertEquals("kotodama", loaded.projectTitle);
    assertEquals("th-9", loaded.threadId);
    assertEquals("t3", loaded.delivery);

    try (Recording reloaded = Recording.fromWav(store.scratchDir, wav)) {
      assertEquals(32000, reloaded.length());
      Dictation.Result r =
          reloaded.process(
              new Dictation.Provider() {
                public String transcribe(String key, byte[] clip) {
                  assertEquals(32044, clip.length);
                  return "hello world";
                }

                public String clean(String key, String raw) {
                  return "Hello world.";
                }
              },
              "",
              () -> true);
      assertEquals("Hello world.", r.text);
    }
  }

  @Test
  public void failedAudioPreservesMetadataAndRetryArchivesOrDeletes() throws Exception {
    File root = temp.newFolder("audio-fail");
    AudioStore store = new AudioStore(root);
    AudioStore.Metadata meta = new AudioStore.Metadata();
    meta.route = "active";
    meta.project = "proj-x";
    meta.threadId = "th-42";

    File pending = store.createPendingFromWavBytes(Capture.wave(new byte[1600]), meta);
    File failed = store.markFailed(pending, "Groq rate limit");
    assertNotNull(failed);
    assertFalse(pending.exists());
    assertEquals(store.failedDir, failed.getParentFile());
    assertEquals(0, store.listPending().size());
    assertEquals(1, store.listFailed().size());

    AudioStore.Metadata failedMeta = store.readMetadata(failed);
    assertEquals(1, failedMeta.attempts);
    assertEquals("Groq rate limit", failedMeta.lastError);
    assertEquals("proj-x", failedMeta.project);
    assertEquals("th-42", failedMeta.threadId);

    // Retry failure in place increments attempts without duplicating file.
    File stillFailed = store.markFailed(failed, "Still down");
    assertEquals(failed, stillFailed);
    assertEquals(2, store.readMetadata(stillFailed).attempts);
    assertEquals("Still down", store.readMetadata(stillFailed).lastError);

    // Archive with keepAudio = true moves WAV cleanly and cleans sidecar.
    File archived = store.archive(stillFailed, true);
    assertNotNull(archived);
    assertTrue(archived.isFile());
    assertFalse(stillFailed.exists());
    assertFalse(AudioStore.metadataFileFor(stillFailed).exists());
    assertEquals(0, store.listFailed().size());
    assertEquals(1, store.listArchived().size());
    assertEquals(1, store.clearArchive());
    assertEquals(0, store.listArchived().size());

    // Archive with keepAudio = false deletes WAV and sidecar.
    File pending2 = store.createPendingFromWavBytes(Capture.wave(new byte[1600]), meta);
    assertNull(store.archive(pending2, false));
    assertFalse(pending2.exists());
    assertFalse(AudioStore.metadataFileFor(pending2).exists());
  }

  @Test
  public void fromWavHandlesExtraRiffChunksBeforeData() throws Exception {
    File root = temp.newFolder("wav-chunks");
    AudioStore store = new AudioStore(root);
    byte[] wav = Capture.wave(new byte[] {1, 2, 3, 4});
    // Insert a 10-byte LIST chunk ("LIST", size=2, payload="ab") between fmt and data.
    byte[] custom = new byte[wav.length + 10];
    System.arraycopy(wav, 0, custom, 0, 36);
    custom[36] = 'L';
    custom[37] = 'I';
    custom[38] = 'S';
    custom[39] = 'T';
    custom[40] = 2;
    custom[44] = 'a';
    custom[45] = 'b';
    System.arraycopy(wav, 36, custom, 46, wav.length - 36);
    File file = new File(root, "extra.wav");
    Files.write(file.toPath(), custom);

    try (Recording rec = Recording.fromWav(store.scratchDir, file)) {
      assertEquals(4, rec.length());
    }
    List<File> none = store.listFailed();
    assertTrue(none.isEmpty());
  }
}
