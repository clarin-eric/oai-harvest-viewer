package eu.clarin.oai.viewer;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;

/**
 * Streams the first complete OAI-PMH (or static Repository) response and
 * ignores everything after its closing response tag.
 *
 * <p>Purpose: harvested responses can be concatenated with HTML error pages
 * (for example Anubis challenge pages), another response page, or other
 * trailing rubbish (I put garbage here originally, but IntelliJ says,
 * "use rubbish according to British English" lol)</p>
 *
 * <p>As xml parser would fail on that trailing content and
 * the whole page's records would be lost.  This stream stops at the first
 * closing {@code </OAI-PMH>} or {@code </Repository>} tag, so the parser sees
 * one complete XML document.</p>
 *
 * <p>Limitations:
 * This is a workaround for malformed harvested xml.
 * It does not repair malformed content inside the response.
 * It reads the first 8 KiB to decide whether the response is
 * OAI-PMH or a static Repository, so the root element must start within that
 * prefix.
 * If no closing tag is found, no truncation takes place and the
 * parser sees the whole input.</p>
 *
 * <p>Removal: once the harvester guarantees one clean XML document per file,
 * this class can be deleted and {@link OAIRequest} can pass
 * {@code Files.newInputStream(request)} directly to the parser.</p>
 */
final class OAIResponseInputStream extends InputStream {

    private static final int HEAD_SIZE = 8192;
    private static final int CHUNK_SIZE = 65536;
    private static final byte[] OAI_END = "</OAI-PMH>".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] REPOSITORY_END = "</Repository>".getBytes(StandardCharsets.US_ASCII);

    private final InputStream in;
    private final byte[] marker;
    private final byte[] buf;

    private int carryLen = 0;
    private int outPos = 0;
    private int outLen = 0;
    private boolean done = false;

    OAIResponseInputStream(InputStream source) throws IOException {
        try {
            byte[] head = new byte[HEAD_SIZE];
            int n = source.read(head);
            if (n <= 0)
                throw new IOException("empty OAI response");

            String text = new String(head, 0, n, StandardCharsets.ISO_8859_1);
            if (text.contains("<OAI-PMH")) {
                marker = OAI_END;
            } else if (text.contains("<Repository")) {
                marker = REPOSITORY_END;
            } else {
                throw new IOException("no OAI-PMH or Repository root found");
            }

            this.buf = new byte[marker.length - 1 + CHUNK_SIZE];
            this.in = new SequenceInputStream(
                    new ByteArrayInputStream(head, 0, n),
                    source);
        } catch (IOException | RuntimeException e) {
            source.close();
            throw e;
        }
    }

    @Override
    public int read() throws IOException {
        if (outPos >= outLen && !fill())
            return -1;
        return buf[outPos++] & 0xff;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        if (len == 0)
            return 0;
        if (outPos >= outLen && !fill())
            return -1;
        int n = Math.min(len, outLen - outPos);
        System.arraycopy(buf, outPos, b, off, n);
        outPos += n;
        return n;
    }

    /**
     * Refills buf; returns false at end of stream.
     */
    private boolean fill() throws IOException {
        while (!done) {
            // move the held-back tail to the front
            System.arraycopy(buf, outLen, buf, 0, carryLen);
            outPos = 0;
            outLen = 0;

            int n = in.read(buf, carryLen, buf.length - carryLen);
            if (n < 0) {
                outLen = carryLen;
                carryLen = 0;
                done = true;
                break;
            }

            int total = carryLen + n;
            int idx = indexOf(buf, total, marker);
            if (idx >= 0) {
                outLen = idx + marker.length;
                carryLen = 0;
                done = true;
                break;
            }

            carryLen = Math.min(marker.length - 1, total);
            outLen = total - carryLen;
            if (outLen > 0)
                return true;
        }
        return outPos < outLen;
    }

    private static int indexOf(byte[] data, int len, byte[] pattern) {
        byte first = pattern[0];
        int max = len - pattern.length;
        outer:
        for (int i = 0; i <= max; i++) {
            if (data[i] != first)
                continue;
            for (int j = 1; j < pattern.length; j++) {
                if (data[i + j] != pattern[j])
                    continue outer;
            }
            return i;
        }
        return -1;
    }

    @Override
    public void close() throws IOException {
        in.close();
    }
}
