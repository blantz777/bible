/*
 * Copyright (C) 2026 Brian Lantz
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
 * PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <https://www.gnu.org/licenses/>.
 */
package net.blantz.bible;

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
    return props(url, key, "");
  }

  /** The same, with the key the embedding service wants from another machine. */
  static BibleProperties props(final String url, final String key, final String embedKey) {
    return new BibleProperties(
        url, key, "bible", 2, url + "/embed", embedKey, "Q: ", 3, 2, 2, 3, 10, 2);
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
