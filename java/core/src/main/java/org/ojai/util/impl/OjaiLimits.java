/**
 * Copyright (c) 2026 MapR, Inc.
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
package org.ojai.util.impl;

import org.ojai.annotation.API;

@API.Internal
public final class OjaiLimits {

  public static final int MAX_ARRAY_INDEX =
      Integer.getInteger("org.ojai.maxArrayIndex", 100_000);

  public static final int MAX_FIELD_PATH_LENGTH =
      Integer.getInteger("org.ojai.maxFieldPathLength", 4_096);

  public static final int MAX_NESTING_DEPTH =
      Integer.getInteger("org.ojai.maxNestingDepth", 256);

  public static final int MAX_DECIMAL_LENGTH =
      Integer.getInteger("org.ojai.maxDecimalLength", 1_000);

  public static final int MAX_DECIMAL_SCALE =
      Integer.getInteger("org.ojai.maxDecimalScale", 1_000);

  public static final long MAX_DOCUMENT_FILE_BYTES =
      Long.getLong("org.ojai.maxDocumentFileBytes", 64L * 1024L * 1024L);

  private OjaiLimits() {}

  public static void checkArrayIndex(int index) {
    if (index < 0 || index > MAX_ARRAY_INDEX) {
      throw new IllegalArgumentException(
          "Array index " + index + " is out of allowed bounds [0, " + MAX_ARRAY_INDEX + "]");
    }
  }

  public static void checkFieldPathLength(String fieldPath) {
    if (fieldPath.length() > MAX_FIELD_PATH_LENGTH) {
      throw new IllegalArgumentException(
          "FieldPath length " + fieldPath.length()
          + " exceeds maximum allowed length " + MAX_FIELD_PATH_LENGTH);
    }
  }

  public static void checkNestingDepth(int depth) {
    if (depth > MAX_NESTING_DEPTH) {
      throw new IllegalArgumentException(
          "Nesting depth " + depth + " exceeds maximum allowed depth " + MAX_NESTING_DEPTH);
    }
  }

  public static void checkDecimalString(String decimalStr) {
    if (decimalStr.length() > MAX_DECIMAL_LENGTH) {
      throw new IllegalArgumentException(
          "Decimal string length " + decimalStr.length()
          + " exceeds maximum allowed length " + MAX_DECIMAL_LENGTH);
    }
  }

  public static void checkDecimalScale(java.math.BigDecimal decimal) {
    if (Math.abs((long) decimal.scale()) > MAX_DECIMAL_SCALE) {
      throw new IllegalArgumentException(
          "Decimal scale " + decimal.scale()
          + " exceeds maximum allowed absolute scale " + MAX_DECIMAL_SCALE);
    }
  }

}
