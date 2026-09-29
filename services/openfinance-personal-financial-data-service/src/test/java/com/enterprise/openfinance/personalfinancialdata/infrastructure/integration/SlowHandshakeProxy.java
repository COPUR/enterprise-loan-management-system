package com.enterprise.openfinance.personalfinancialdata.infrastructure.integration;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Test-only TCP proxy in front of Redis. It holds back the first server reply of every new connection, which is the
 * reply to the connection handshake (HELLO), and forwards everything after it without delay. A slow handshake (TLS,
 * CPU throttling, a busy Redis) thus becomes reproducible while commands on an established connection stay fast.
 */
final class SlowHandshakeProxy implements AutoCloseable {

    private final ServerSocket serverSocket;
    private final String upstreamHost;
    private final int upstreamPort;
    private final Duration firstReplyDelay;
    private final Set<Socket> sockets = ConcurrentHashMap.newKeySet();

    SlowHandshakeProxy(String upstreamHost, int upstreamPort, Duration firstReplyDelay) throws IOException {
        this.serverSocket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        this.upstreamHost = upstreamHost;
        this.upstreamPort = upstreamPort;
        this.firstReplyDelay = firstReplyDelay;
        Thread.ofPlatform().daemon().name("slow-handshake-proxy").start(this::acceptConnections);
    }

    int port() {
        return serverSocket.getLocalPort();
    }

    private void acceptConnections() {
        while (!serverSocket.isClosed()) {
            try {
                Socket client = serverSocket.accept();
                Socket upstream = new Socket(upstreamHost, upstreamPort);
                client.setTcpNoDelay(true);
                upstream.setTcpNoDelay(true);
                sockets.add(client);
                sockets.add(upstream);
                Thread.ofPlatform().daemon().start(() -> forward(client, upstream, Duration.ZERO));
                Thread.ofPlatform().daemon().start(() -> forward(upstream, client, firstReplyDelay));
            } catch (IOException closed) {
                return;
            }
        }
    }

    private static void forward(Socket from, Socket to, Duration firstChunkDelay) {
        byte[] buffer = new byte[8192];
        boolean firstChunk = true;
        try (from; to) {
            InputStream in = from.getInputStream();
            OutputStream out = to.getOutputStream();
            int read;
            while ((read = in.read(buffer)) != -1) {
                if (firstChunk && !firstChunkDelay.isZero()) {
                    Thread.sleep(firstChunkDelay);
                }
                firstChunk = false;
                out.write(buffer, 0, read);
                out.flush();
            }
        } catch (IOException | InterruptedException connectionClosed) {
            // Either side closed the connection; closing both sockets ends the pair.
        }
    }

    @Override
    public void close() throws IOException {
        serverSocket.close();
        for (Socket socket : sockets) {
            try {
                socket.close();
            } catch (IOException ignored) {
                // Already closed by the forwarding thread.
            }
        }
    }
}
