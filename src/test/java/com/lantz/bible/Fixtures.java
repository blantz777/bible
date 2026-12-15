package com.lantz.bible;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Settings and data for tests. */
final class Fixtures {

  /** John 3:16's number: the 26,137th verse. */
  static final int JOHN_3_16 = 26_136;

  /** The real numbering, read once. */
  static final Canon CANON = new Canon();

  private Fixtures() {}

  /** Short limits, so a test can go past them: 3 verses of a story, 2 of a topic's 2 passages. */
  static BibleProperties props(final String url, final String key) {
    return new BibleProperties(url, key, "bible", 2, url + "/embed", "Q: ", 3, 2, 2);
  }

  static InputStream stream(final String text) {
    return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
  }

  /** A file that can't be read. */
  static InputStream broken() {
    return new InputStream() {
      @Override
      public int read() throws IOException {
        throw new IOException("unreadable");
      }

      @Override
      public int read(final byte[] b, final int off, final int len) throws IOException {
        throw new IOException("unreadable");
      }
    };
  }
}
