package app.kotodama.pocket;

import java.io.*;

/** Seekable PCM storage, unlinked immediately so process death also removes the audio. */
final class Recording implements AutoCloseable {
  static final int PART_BYTES = 16000 * 2 * 180;
  private final RandomAccessFile audio;
  private long position;
  private final StringBuilder transcript = new StringBuilder();
  private boolean rawOnly;

  Recording(File directory) throws IOException {
    if (directory != null && !directory.exists()) directory.mkdirs();
    File file = File.createTempFile("dictation-", ".pcm", directory);
    audio = new RandomAccessFile(file, "rw");
    if (!file.delete()) {
      audio.close();
      throw new IOException("Could not create private recording");
    }
  }

  void append(byte[] data, int offset, int length) throws IOException {
    audio.write(data, offset, length);
  }

  long length() throws IOException {
    return audio.length();
  }

  // Only one provider worker advances the cursor. Failed parts remain available for retry.
  Dictation.Result process(Dictation.Provider provider, String key, Dictation.Progress progress)
      throws Exception {
    return processInternal(null, provider, null, key, null, null, progress);
  }

  Dictation.Result process(
      TranscriptionMode mode,
      Dictation.Provider groq,
      Dictation.Provider local,
      String key,
      Dictation.Reachability reachability,
      FailureLog log,
      Dictation.Progress progress)
      throws Exception {
    return processInternal(
        mode != null ? mode : TranscriptionMode.GROQ,
        groq,
        local,
        key,
        reachability,
        log,
        progress);
  }

  private Dictation.Result processInternal(
      TranscriptionMode mode,
      Dictation.Provider groq,
      Dictation.Provider local,
      String key,
      Dictation.Reachability reachability,
      FailureLog log,
      Dictation.Progress progress)
      throws Exception {
    long size = length();
    while (position < size) {
      if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
      audio.seek(position);
      byte[] part = new byte[(int) Math.min(PART_BYTES, size - position)];
      audio.readFully(part);
      int consumed = part.length;
      // Prefer a quiet word boundary in the last five seconds of a nonfinal part.
      if (position + consumed < size) {
        for (int end = consumed; end > part.length - 160000; end -= 640) {
          boolean quiet = true;
          for (int i = end - 640; i < end; i += 2) {
            if (Math.abs((int) (short) ((part[i] & 255) | (part[i + 1] << 8))) > 120) {
              quiet = false;
              break;
            }
          }
          if (quiet) {
            consumed = end;
            break;
          }
        }
      }
      byte[] wav =
          Capture.wave(consumed == part.length ? part : java.util.Arrays.copyOf(part, consumed));
      Dictation.Result result =
          mode == null
              ? Dictation.run(groq, key, wav, progress)
              : Dictation.runWithMode(mode, groq, local, key, wav, reachability, log, progress);
      if (!result.text.isEmpty()) {
        if (transcript.length() > 0) transcript.append(' ');
        transcript.append(result.text);
      }
      rawOnly |= result.rawOnly;
      position += consumed;
    }
    return new Dictation.Result(transcript.toString(), rawOnly);
  }

  void writeWav(File targetWav) throws IOException {
    long size = length();
    if (size > Integer.MAX_VALUE - 44) {
      throw new IOException("Recording too large for WAV container");
    }
    File parent = targetWav.getParentFile();
    if (parent != null) parent.mkdirs();
    File tmp = new File(parent, "." + targetWav.getName() + ".tmp");
    long savedPos = audio.getFilePointer();
    try (FileOutputStream out = new FileOutputStream(tmp)) {
      int pcmLen = (int) size;
      java.nio.ByteBuffer header =
          java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN);
      header.putInt(0x46464952).putInt(36 + pcmLen).putInt(0x45564157).putInt(0x20746d66);
      header.putInt(16)
          .putShort((short) 1)
          .putShort((short) 1)
          .putInt(16000)
          .putInt(16000 * 2)
          .putShort((short) 2)
          .putShort((short) 16)
          .putInt(0x61746164)
          .putInt(pcmLen);
      out.write(header.array());
      audio.seek(0);
      byte[] buf = new byte[16384];
      long remaining = size;
      while (remaining > 0) {
        int n = audio.read(buf, 0, (int) Math.min(buf.length, remaining));
        if (n <= 0) break;
        out.write(buf, 0, n);
        remaining -= n;
      }
    } finally {
      audio.seek(savedPos);
    }
    if (!tmp.renameTo(targetWav)) {
      tmp.delete();
      throw new IOException("Could not finalize WAV file");
    }
  }

  static Recording fromWav(File scratchDir, File wavFile) throws IOException {
    if (wavFile == null || !wavFile.isFile()) {
      throw new FileNotFoundException("WAV file missing");
    }
    scratchDir.mkdirs();
    Recording rec = new Recording(scratchDir);
    try (FileInputStream raw = new FileInputStream(wavFile);
        BufferedInputStream in = new BufferedInputStream(raw)) {
      byte[] riff = new byte[12];
      readFully(in, riff, 0, 12);
      if (riff[0] != 'R'
          || riff[1] != 'I'
          || riff[2] != 'F'
          || riff[3] != 'F'
          || riff[8] != 'W'
          || riff[9] != 'A'
          || riff[10] != 'V'
          || riff[11] != 'E') {
        throw new IOException("Invalid WAV header");
      }
      byte[] chunkHeader = new byte[8];
      boolean foundData = false;
      while (true) {
        int first = in.read();
        if (first == -1) break;
        chunkHeader[0] = (byte) first;
        readFully(in, chunkHeader, 1, 7);
        int chunkSize =
            (chunkHeader[4] & 255)
                | ((chunkHeader[5] & 255) << 8)
                | ((chunkHeader[6] & 255) << 16)
                | ((chunkHeader[7] & 255) << 24);
        if (chunkSize < 0) throw new IOException("Corrupt WAV chunk");
        if (chunkHeader[0] == 'd'
            && chunkHeader[1] == 'a'
            && chunkHeader[2] == 't'
            && chunkHeader[3] == 'a') {
          foundData = true;
          byte[] buf = new byte[16384];
          int remaining = chunkSize;
          while (remaining > 0) {
            int n = in.read(buf, 0, Math.min(buf.length, remaining));
            if (n <= 0) break;
            rec.append(buf, 0, n);
            remaining -= n;
          }
          break;
        }
        long skip = chunkSize + (chunkSize & 1);
        while (skip > 0) {
          long skipped = in.skip(skip);
          if (skipped <= 0) {
            if (in.read() == -1) break;
            skip--;
          } else {
            skip -= skipped;
          }
        }
      }
      if (!foundData || rec.length() == 0) {
        throw new IOException("WAV file contains no audio data");
      }
      return rec;
    } catch (IOException e) {
      rec.close();
      throw e;
    }
  }

  private static void readFully(InputStream in, byte[] buf, int off, int len) throws IOException {
    int read = 0;
    while (read < len) {
      int n = in.read(buf, off + read, len - read);
      if (n < 0) throw new EOFException("Unexpected end of WAV");
      read += n;
    }
  }

  public void close() {
    try {
      audio.close();
    } catch (IOException ignored) {
    }
  }
}
