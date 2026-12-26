package dev.turboism.plugin.acp.protocol;

import java.io.InputStream;
import java.io.OutputStream;
import java.time.Duration;

/** Test seam for one full-duplex ACP JSONL transport. */
public interface AcpTransport extends AutoCloseable {

    /**
     * Handles stdout.
     *
     * @return the result
     */
    InputStream stdout();

    /**
     * Handles stderr.
     *
     * @return the result
     */
    InputStream stderr();

    /**
     * Handles stdin.
     *
     * @return the result
     */
    OutputStream stdin();

    /**
     * Handles is alive.
     *
     * @return the result
     */
    boolean isAlive();

    /**
     * Handles terminate.
     *
     * @param grace the grace
     */
    void terminate(Duration grace);

    @Override
    void close();
}
