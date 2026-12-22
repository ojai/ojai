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
package org.ojai.json.mapreduce;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;

import org.apache.hadoop.conf.Configuration;
import org.apache.hadoop.fs.FileSystem;
import org.apache.hadoop.fs.Path;
import org.apache.hadoop.io.LongWritable;
import org.apache.hadoop.io.compress.CodecPool;
import org.apache.hadoop.io.compress.CompressionCodec;
import org.apache.hadoop.io.compress.CompressionCodecFactory;
import org.apache.hadoop.io.compress.Decompressor;
import org.apache.hadoop.mapreduce.InputSplit;
import org.apache.hadoop.mapreduce.RecordReader;
import org.apache.hadoop.mapreduce.TaskAttemptContext;
import org.apache.hadoop.mapreduce.lib.input.FileSplit;
import org.ojai.Document;
import org.ojai.json.Json;
import org.ojai.json.impl.JsonDocumentStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class JSONFileRecordReader extends RecordReader<LongWritable, Document> {

  public static final String MAX_DECOMPRESSED_BYTES_KEY = "ojai.mapreduce.max.decompressed.bytes";
  public static final long DEFAULT_MAX_DECOMPRESSED_BYTES = 1024L * 1024L * 1024L;

  private static Logger LOG = LoggerFactory.getLogger(JSONFileRecordReader.class);
  private InputStream inputStream;
  private JsonDocumentStream documentStream;
  private Iterator<Document> it;
  private long documentCount;
  private LongWritable key = null;
  private Document document;
  private long currentPos;
  private long start;
  private long end;
  private Decompressor decompressor;

  @Override
  public void close() throws IOException {
    IOException closeErr = null;
    try {
      if (documentStream != null) {
        documentStream.close();
      }
    } catch (Exception e) {
      closeErr = new IOException(
          "Error closing document Stream in JsonFileRecordReader", e);
    } finally {
      try {
        if (inputStream != null) {
          inputStream.close();
        }
      } catch (IOException e) {
        if (closeErr == null) {
          closeErr = e;
        } else {
          closeErr.addSuppressed(e);
        }
      } finally {
        if (decompressor != null) {
          CodecPool.returnDecompressor(decompressor);
          decompressor = null;
        }
      }
    }
    if (closeErr != null) {
      throw closeErr;
    }
  }

  @Override
  public LongWritable getCurrentKey() throws IOException, InterruptedException {
    return key;
  }

  @Override
  public Document getCurrentValue() throws IOException, InterruptedException {
    return document;
  }

  @Override
  public float getProgress() throws IOException, InterruptedException {
    if (start == end) {
      return 0.0F;
    }
    return Math.min(1.0F, (float)(currentPos - start) / (float)(end - start));
  }


  @Override
  public void initialize(InputSplit arg0, TaskAttemptContext taskContext)
      throws IOException, InterruptedException {

    documentStream = null;
    it = null;
    documentCount = 0;
    key = new LongWritable();
    document = null;
    currentPos = 0;

    /* get the split */
    FileSplit split = (FileSplit) arg0;

    /* get configuration object */
    Configuration job = taskContext.getConfiguration();

    /* initialize file /input stream */
    final Path path = split.getPath();
    FileSystem fs = path.getFileSystem(job);
    inputStream = fs.open(path);

    CompressionCodec codec = new CompressionCodecFactory(job).getCodec(path);

    if (codec != null) {
      decompressor = CodecPool.getDecompressor(codec);
      long maxBytes = job.getLong(MAX_DECOMPRESSED_BYTES_KEY, DEFAULT_MAX_DECOMPRESSED_BYTES);
      inputStream = new BoundedInputStream(codec.createInputStream(inputStream, decompressor), maxBytes);
    }

    start = split.getStart();
    end = start + split.getLength();

    /* Initialize a stream reader so that it can read multiple documents from */
    /* the file */

    documentStream = (JsonDocumentStream)Json.newDocumentStream(inputStream);
    it = documentStream.iterator();

  }

  @Override
  public boolean nextKeyValue() throws IOException, InterruptedException {
    boolean hasNextKeyVal = false;

    if (it.hasNext()) {
      key.set(documentCount);
      document = it.next();
      documentCount++;
      hasNextKeyVal = true;
      currentPos = documentStream.getInputStreamPosition();
    }

    return hasNextKeyVal;
  }

  private static final class BoundedInputStream extends FilterInputStream {
    private final long maxBytes;
    private long bytesRead;

    BoundedInputStream(InputStream in, long maxBytes) {
      super(in);
      this.maxBytes = maxBytes;
    }

    private void checkLimit(long added) throws IOException {
      if (maxBytes > 0 && added > 0) {
        bytesRead += added;
        if (bytesRead > maxBytes) {
          throw new IOException("Decompressed input exceeds maximum allowed size " + maxBytes + " bytes.");
        }
      }
    }

    @Override
    public int read() throws IOException {
      int b = super.read();
      if (b != -1) {
        checkLimit(1);
      }
      return b;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      int n = super.read(b, off, len);
      if (n > 0) {
        checkLimit(n);
      }
      return n;
    }
  }

}
