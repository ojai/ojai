/**
 * Copyright (c) 2015 MapR, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.ojai;

import java.util.Iterator;
import java.util.NoSuchElementException;

import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.ojai.FieldSegment.IndexSegment;
import org.ojai.FieldSegment.NameSegment;
import org.ojai.annotation.API;
import org.ojai.annotation.API.NonNullable;
import org.ojai.antlr4.FieldPathLexer;
import org.ojai.antlr4.FieldPathParser;
import org.ojai.json.JsonOptions;
import org.ojai.util.Fields;
import org.ojai.util.impl.OjaiLimits;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.core.io.JsonStringEncoder;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;

/**
 * Immutable class for representing a field path.
 */
@API.Public
@API.Immutable
public final class FieldPath implements Comparable<FieldPath>, Iterable<FieldSegment>, Expression {
  private static Logger logger = LoggerFactory.getLogger(FieldPath.class);

  public static final FieldPath EMPTY = new FieldPath(new NameSegment("", null, false));

  /**
   * Use this method to translate a <code>String</code> into <code>FieldPath</code>.
   *
   * @param fieldPath the String to parse
   *
   * @return an immutable instance of {@link FieldPath} parsed from the input string
   *
   * @throws NullPointerException if the input string is null
   * @throws IllegalArgumentException if the input string has syntax error
   */
  public static FieldPath parseFrom(@NonNullable String fieldPath) {
    if (fieldPath == null) {
      throw new NullPointerException("Can not parse null string as FieldPath.");
    } else if (fieldPath.isEmpty()) {
      return EMPTY;
    }
    OjaiLimits.checkFieldPathLength(fieldPath);
    checkFieldPathDepth(fieldPath);

    FieldPath fp = null;
    if ((fp = fieldPathCache.getIfPresent(fieldPath)) == null) {
      try {
        FieldPathLexer lexer = new FieldPathLexer(CharStreams.fromString(fieldPath));
        lexer.removeErrorListeners();
        CommonTokenStream tokens = new CommonTokenStream(lexer);
        FieldPathErrorListener listener = new FieldPathErrorListener();
        FieldPathParser parser = new FieldPathParser(tokens);
        parser.removeErrorListeners();
        parser.addErrorListener(listener);

        fp = parser.parse().fp;
        if (listener.isError()) {
          throw new IllegalArgumentException(
              "'" + fieldPath + "' is not a valid FieldPath: "
              + listener.getErrorMsg(), listener.getException());
        }
        int segDepth = 0;
        for (FieldSegment seg = fp.rootSegment; seg != null; seg = seg.getChild()) {
          OjaiLimits.checkNestingDepth(++segDepth);
        }
        fieldPathCache.put(fieldPath, fp);
      } catch (RecognitionException e) {
        logger.error("Error parsing {} as a FieldPath: {}.", fieldPath, e.getMessage());
        throw new IllegalArgumentException(
            "Unable to parse '" + fieldPath + "' as a FieldPath.", e);
      }
    }

    return EMPTY.equals(fp) ? EMPTY : fp;
  }

  @Override
  public Iterator<FieldSegment> iterator() {
    return new FieldSegmentIterator();
  }

  @Override
  public boolean equals(Object obj) {
    if (this == obj) {
      return true;
    }
    if (!(obj instanceof FieldPath)) {
      return false;
    }

    FieldPath other = (FieldPath) obj;
    if (rootSegment == null) {
      return (other.rootSegment == null);
    }
    return rootSegment.equals(other.rootSegment);
  }

  @Override
  public int hashCode() {
    return ((rootSegment == null) ? 0 : rootSegment.hashCode());
  }

  @Override
  public String toString() {
    return asPathString();
  }

  /**
   * Compares two FieldPath segment by segment from left to right.
   * Named segments are compared lexicographically while indexed
   * segments are compared based on their index value. For same
   * position in a FieldPath, a name segment is considered greater
   * than the indexed segment.
   *
   * @return  the value {@code 0} if the specified FieldPath is equal to
   *          this FieldPath; a value less than {@code 0} if this FieldPath
   *          is smaller than the specified FieldPath; and a value greater
   *          than {@code 0} if this FieldPath is greater than the specified
   *          FieldPath
   */
  @Override
  public int compareTo(FieldPath other) {
    return rootSegment.compareTo(other.getRootSegment());
  }

  /**
   * Returns the {@code String} representation of this field path, quoting
   * only those name segments which were parsed from a quoted identifier.
   * @return The {@code String} representation of this {@code FieldPath}.
   */
  public String asPathString() {
    return rootSegment.asPathString(false);
  }

  public String asPathString(boolean quote) {
    return rootSegment.asPathString(quote);
  }

  public FieldSegment getRootSegment() {
    return rootSegment;
  }

  /**
   * @return a FieldPath with the specified name segment as the
   *         parent of the this FieldPath
   */
  public FieldPath cloneWithNewParent(String parentSegment) {
    String rootSegmentName = Fields.unquoteFieldName(parentSegment);
    NameSegment newRoot = new NameSegment(
        parentSegment, rootSegment.clone(), !rootSegmentName.equals(parentSegment));
    return new FieldPath(newRoot);
  }

  /**
   * @return a FieldPath with the specified name segment added as the
   *         child of the leaf of this FieldPath
   */
  public FieldPath cloneWithNewChild(String childSegment) {
    NameSegment newRoot = rootSegment.cloneWithNewChild(new NameSegment(childSegment));
    return new FieldPath(newRoot);
  }

  /**
   * @return a FieldPath with the specified index segment added as the
   *         child of the leaf of this FieldPath
   */
  public FieldPath cloneWithNewChild(int index) {
    NameSegment newRoot = rootSegment.cloneWithNewChild(new IndexSegment(index));
    return new FieldPath(newRoot);
  }

  /**
   * @return a {@code FieldPath} with specified {@codeFieldSegment} added as
   * the child of the leaf of this {@code FieldPath}
   */
  public FieldPath cloneWithNewChild(FieldSegment childSegment) {
    return new FieldPath(rootSegment.cloneWithNewChild(childSegment));
  }

  /**
   * @return a sub-segment of this FieldPath starting after the specified
   *         ancestor. For example, if the current FieldPath is "a.b.c.d"
   *         and the specified ancestor is "a.b", will return "c.d".<br/>
   *         If the ancestor is same as this, will return EMPTY. If the
   *         ancestor is not an actual ancestor, will return null.
   */
  public FieldPath cloneAfterAncestor(FieldPath ancestor) {
    if (this == ancestor) {
      return EMPTY;
    }

    FieldSegment c1 = rootSegment;
    FieldSegment c2 = ancestor.rootSegment;
    while (c1 != null && c2 != null) {
      if (!c1.segmentEquals(c2)) { // bad blood
        return null;
      }
      c1 = c1.getChild();
      c2 = c2.getChild();
    }

    if (c1 == null && c2 == null) {
      return EMPTY;          // ancestor same as this
    } else if (c1 == null    // ancestor is actually a progeny
        || c1.isIndexed()) { // or progeny starts at an index segment
      return null;
    }
    return new FieldPath((NameSegment) c1.clone());
  }

  /**
   * @return true if the other {@code FieldPath} is same or a child of this
   */
  public boolean isAtOrBelow(FieldPath other) {
    return rootSegment.isAtOrBelow(other.rootSegment);
  }

  /**
   * @return true if the other {@code FieldPath} is same or parent of this
   */
  public boolean isAtOrAbove(FieldPath other) {
    return rootSegment.isAtOrAbove(other.rootSegment);
  }

  /**
   * @return the root segment of the child if {@code FieldPath} contains ancestor
   *  entirely, returns {@value FieldPath#EMPTY} if field and ancestor are identical field
   *  paths or returns {@value null} if field and ancestor have a difference of at least
   *  one field or its type.
   */
  public FieldSegment segmentAfterAncestor(FieldPath ancestor) {
    if (this.equals(ancestor)) {
      return EMPTY.getRootSegment();
    }

    FieldSegment fseg = rootSegment;
    FieldSegment aseg = ancestor.getRootSegment();

    while(fseg != null && aseg != null) {
      if (!fseg.segmentEquals(aseg)) {
        if (fseg.isNamed() && aseg.isNamed()
            && ((NameSegment)fseg).getName().equals(((NameSegment)aseg).getName())
            && fseg.isArray()
            && aseg.isLeaf()) {
          return fseg;
        }
        return null;
      }
      fseg = fseg.getChild();
      aseg = aseg.getChild();
    }
    return fseg;
  }

  /**
   * Fast pre-parse depth guard bounding right-recursion inside ANTLR's generated parser.
   */
  private static void checkFieldPathDepth(String fieldPath) {
    int segments = 1;
    boolean inEscape = false;
    char quoteChar = 0;
    for (int i = 0; i < fieldPath.length(); i++) {
      char ch = fieldPath.charAt(i);
      if (inEscape) {
        inEscape = false;
      } else if (ch == '\\') {
        inEscape = true;
      } else if (quoteChar != 0) {
        if (ch == quoteChar) {
          quoteChar = 0;
        }
      } else if (ch == '"' || ch == '`') {
        quoteChar = ch;
      } else if (ch == '.' || ch == '[') {
        OjaiLimits.checkNestingDepth(++segments);
      }
    }
  }

  /**
   * Internal cache which stores recently parsed {@link FieldPath}
   * objects in an LRU map.
   */
  private static Cache<String, FieldPath> fieldPathCache =
      CacheBuilder.newBuilder().maximumSize(1000).build();

  final private NameSegment rootSegment;

  /**
   * For Antlr parser's use only.
   */
  @API.Internal
  public FieldPath(NameSegment root) {
    this.rootSegment = root;
  }

  final class FieldSegmentIterator implements Iterator<FieldSegment> {
    FieldSegment current = rootSegment;

    @Override
    public void remove() {
      throw new UnsupportedOperationException();
    }

    @Override
    public FieldSegment next() {
      if (current == null) {
        throw new NoSuchElementException();
      }
      FieldSegment ret = current;
      current = current.getChild();
      return ret;
    }

    @Override
    public boolean hasNext() {
      return current != null;
    }
  }

  final static class FieldPathErrorListener extends BaseErrorListener {
    private String errorMsg;
    private RecognitionException exception;

    @Override
    public void syntaxError(Recognizer<?, ?> recognizer, Object offendingSymbol, int line,
        int charPositionInLine, String msg, RecognitionException e) {
      this.errorMsg = String.format("At line:%d:%d: %s", line, charPositionInLine, msg);
      this.exception = e;
    }

    public boolean isError() {
      return errorMsg != null;
    }

    public String getErrorMsg() {
      return errorMsg;
    }

    public RecognitionException getException() {
      return exception;
    }
  }

  @Override
  public String asJsonString() {
    String path = asPathString();
    StringBuilder sb = new StringBuilder(path.length() + 4);
    sb.append('"');
    JsonStringEncoder.getInstance().quoteAsString(path, sb);
    sb.append('"');
    return sb.toString();
  }

  @Override
  public String asJsonString(JsonOptions options) {
    return asJsonString();
  }

  @Override
  public String getName() {
    return "fieldPath";
  }

}
