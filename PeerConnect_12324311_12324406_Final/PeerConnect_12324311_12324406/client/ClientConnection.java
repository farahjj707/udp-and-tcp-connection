// PeerConnect - Computer Networks I (10636454), An-Najah National University
// Group: Farah Jaber (12324311) and Tala Jaber (12324406)
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;


public class ClientConnection {
    public interface Listener {
        void onTcpFrame(String command, Map<String, String> data);
        void onUdpChat(String fromIp, int fromPort, Map<String, String> data);
        void onLog(String text);
        void onConnectionLost(String reason);
    }

    public static final int UDP_TIMEOUT_MS = 1000;   // wait for ACK
    public static final int UDP_EXTRA_RETRIES = 2;   // 1 send + 2 retries
    public static final int PING_INTERVAL_S = 10;
    public static final int PONG_TIMEOUT_MS = 25_000;

    private Socket socket;
    private PrintWriter output;
    private ExecutorService tcpWriter;
    private DatagramSocket udpSocket;
    private volatile boolean running;
    private volatile boolean udpReceiving = true;
    private volatile String localUser;
    private volatile long lastRx;
    private volatile Listener listener = new Listener() {
        public void onTcpFrame(String c, Map<String, String> d) {}
        public void onUdpChat(String i, int p, Map<String, String> d) {}
        public void onLog(String t) {}
        public void onConnectionLost(String r) {}
    };
    private ScheduledExecutorService pinger;

    private static final class PendingAck {
        final CompletableFuture<Boolean> future = new CompletableFuture<>();
        final InetAddress expectedAddress;
        final int expectedPort;
        final String expectedPeer;
        final String expectedLocalUser;
        PendingAck(InetAddress address, int port, String peer, String localUser) {
            expectedAddress = address; expectedPort = port; expectedPeer = peer; expectedLocalUser = localUser;
        }
    }
    private final ConcurrentHashMap<String, PendingAck> pendingAcks = new ConcurrentHashMap<>();
    private final AtomicLong counter = new AtomicLong();
    private final String sessionNonce = UUID.randomUUID().toString().replace("-", "");
    /** Remembers ids already shown (key from|id) so retransmissions are not displayed twice. */
    private final Set<String> seen = Collections.synchronizedSet(Collections.newSetFromMap(
            new LinkedHashMap<String, Boolean>() {
                @Override protected boolean removeEldestEntry(Map.Entry<String, Boolean> e) { return size() > 5000; }
            }));

    public void setListener(Listener l) { listener = l; }
    public void setLocalUser(String user) { localUser = user; }

    public void connect(String ip, int port) throws IOException {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(ip, port), 5000);
            udpSocket = new DatagramSocket();
        } catch (IOException e) { try { s.close(); } catch (IOException ignored) { } throw e; }
        socket = s;
        output = new PrintWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8), true);
        tcpWriter = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "tcp-writer");
            t.setDaemon(true);
            return t;
        });
        running = true;
        lastRx = System.currentTimeMillis();

        Thread tcp = new Thread(this::tcpLoop, "tcp-reader");
        tcp.setDaemon(true);
        tcp.start();
        Thread udp = new Thread(this::udpLoop, "udp-reader");
        udp.setDaemon(true);
        udp.start();

        pinger = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "ping");
            t.setDaemon(true);
            return t;
        });
        pinger.scheduleWithFixedDelay(() -> {
            if (!running) return;
            if (System.currentTimeMillis() - lastRx > PONG_TIMEOUT_MS) {
                lost("Server not responding (ping timeout)");
            } else {
                sendTcp("PING");
            }
        }, PING_INTERVAL_S, PING_INTERVAL_S, TimeUnit.SECONDS);
    }

    private void tcpLoop() {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while (running && (line = in.readLine()) != null) {
                lastRx = System.currentTimeMillis();
                try {
                    String[] parts = Protocol.split(line);
                    listener.onTcpFrame(parts[0], Protocol.parse(parts));
                } catch (RuntimeException e) {
                    listener.onLog("Ignored malformed TCP frame from server");
                }
            }
            if (running) lost("Server closed the connection");
        } catch (IOException e) {
            if (running) lost("Connection error: " + e.getMessage());
        }
    }

    private void udpLoop() {
        byte[] buffer = new byte[Protocol.MAX_FRAME * 2];
        while (running && !udpSocket.isClosed()) {
            try {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                udpSocket.receive(packet);
                if (!udpReceiving) {
                    listener.onLog("UDP datagram DROPPED (receiver disabled) from " + packet.getAddress().getHostAddress() + ":" + packet.getPort());
                    continue;
                }
                handleDatagram(packet);
            } catch (IOException e) {
                if (running && !udpSocket.isClosed()) listener.onLog("UDP socket error: " + e.getMessage());
            } catch (RuntimeException e) {
                listener.onLog("Ignored malformed UDP datagram: " + e.getClass().getSimpleName());
            }
        }
    }

    private void handleDatagram(DatagramPacket packet) throws IOException {
        String text = new String(packet.getData(), packet.getOffset(), packet.getLength(), StandardCharsets.UTF_8);
        String[] parts = Protocol.split(text);
        Map<String, String> data = Protocol.parse(parts);
        String ip = packet.getAddress().getHostAddress();
        int port = packet.getPort();

        if (packet.getLength() > Protocol.MAX_FRAME) {
            listener.onLog("Dropped oversized UDP datagram");
            return;
        }
        if ("ACK_UDP".equals(parts[0])) {
            String id = data.get("id");
            PendingAck pending = id == null ? null : pendingAcks.get(id);
            boolean validAckTimestamp;
            try { Long.parseLong(data.getOrDefault("ts", "")); validAckTimestamp = true; }
            catch (NumberFormatException e) { validAckTimestamp = false; }
            if (pending != null && "ack".equals(data.get("type")) && validAckTimestamp
                    && pending.expectedAddress.equals(packet.getAddress())
                    && pending.expectedPort == packet.getPort()
                    && pending.expectedPeer.equals(data.get("from"))
                    && pending.expectedLocalUser.equals(data.get("to"))) {
                pending.future.complete(true);
            } else {
                listener.onLog("Ignored invalid or unexpected UDP acknowledgment");
            }
            return;
        }
        if ("CHAT_UDP".equals(parts[0])) {
            String id = data.get("id"), from = data.get("from"), to = data.get("to"), payload = data.get("payload");
            boolean validTimestamp;
            try { Long.parseLong(data.getOrDefault("ts", "")); validTimestamp = true; }
            catch (NumberFormatException e) { validTimestamp = false; }
            if (id == null || id.isBlank() || id.length() > 128 || from == null
                    || !Protocol.USERNAME.matcher(from).matches() || to == null
                    || !Protocol.USERNAME.matcher(to).matches() || payload == null || payload.isBlank()
                    || !"text".equals(data.get("type")) || !validTimestamp
                    || payload.codePointCount(0, payload.length()) > Protocol.MAX_TEXT) {
                listener.onLog("Dropped malformed CHAT_UDP datagram");
                return;
            }
            if (localUser != null && !localUser.equals(to)) {
                listener.onLog("Dropped UDP message addressed to '" + to + "' (I am '" + localUser + "'), no ACK sent");
                return;
            }
            sendUdp(ip, port, Protocol.udp("ACK_UDP", "ack", id, to, from, ""));
            if (seen.add(from + "|" + id)) {
                listener.onUdpChat(ip, port, data);
            } else {
                listener.onLog("Duplicate UDP message " + id + " from " + from + " ignored (ACK re-sent)");
            }
            return;
        }
        listener.onLog("Ignored unknown UDP datagram type '" + parts[0] + "'");
    }

    private void lost(String reason) {
        if (!running) return;
        running = false;
        closeQuietly();
        listener.onConnectionLost(reason);
    }

    public int getUdpPort() { return udpSocket == null ? -1 : udpSocket.getLocalPort(); }
    public boolean hasLiveTcpSocket() {
        Socket s = socket;
        return s != null && s.isConnected() && !s.isClosed() && !s.isInputShutdown() && !s.isOutputShutdown();
    }
    public int getTcpRemotePort() {
        Socket s = socket;
        return s == null || s.getRemoteSocketAddress() == null ? -1 : s.getPort();
    }
    public boolean hasBoundUdpSocket() {
        DatagramSocket d = udpSocket;
        return d != null && d.isBound() && !d.isClosed();
    }
    public boolean isConnected() { return running; }
    public void setUdpReceiving(boolean on) { udpReceiving = on; }
    public boolean isUdpReceiving() { return udpReceiving; }

    public void sendTcp(String frame) {
        ExecutorService writer = tcpWriter;
        PrintWriter out = output;
        if (out == null || writer == null || !running) return;
        try {
            writer.execute(() -> {
                if (!running) return;
                out.println(frame);
                if (out.checkError() && running) lost("TCP write failed");
            });
        } catch (RejectedExecutionException ignored) {
            if (running) listener.onLog("TCP write queue is unavailable");
        }
    }

    public String nextMessageId(String username) {
        return username + "-" + sessionNonce + "-" + counter.incrementAndGet();
    }

    public void sendUdp(String ip, int port, String message) throws IOException {
        byte[] data = message.getBytes(StandardCharsets.UTF_8);
        udpSocket.send(new DatagramPacket(data, data.length, InetAddress.getByName(ip), port));
    }

    public boolean sendUdpReliable(String ip, int port, String datagram, String id) {
        PendingAck pending;
        try {
            String[] parts = Protocol.split(datagram);
            Map<String, String> fields = Protocol.parse(parts);
            String peer = fields.get("to");
            if (!"CHAT_UDP".equals(parts[0]) || !id.equals(fields.get("id"))
                    || localUser == null || peer == null || port < 1 || port > 65535) return false;
            pending = new PendingAck(InetAddress.getByName(ip), port, peer, localUser);
        } catch (Exception e) {
            listener.onLog("Invalid UDP destination or datagram: " + e.getMessage());
            return false;
        }
        CompletableFuture<Boolean> ack = pending.future;
        pendingAcks.put(id, pending);
        try {
            for (int attempt = 1; attempt <= 1 + UDP_EXTRA_RETRIES; attempt++) {
                listener.onLog("UDP send " + id + " attempt " + attempt + "/" + (1 + UDP_EXTRA_RETRIES) + " -> " + ip + ":" + port);
                sendUdp(ip, port, datagram);
                try {
                    if (ack.get(UDP_TIMEOUT_MS, TimeUnit.MILLISECONDS)) return true;
                } catch (java.util.concurrent.TimeoutException e) {
                    listener.onLog("UDP ACK timeout for " + id + " (attempt " + attempt + ")");
                }
            }
            return false;
        } catch (Exception e) {
            listener.onLog("UDP send error: " + e.getMessage());
            return false;
        } finally {
            pendingAcks.remove(id);
        }
    }

    public void logout() { logout(null); }

    public void logout(Runnable onComplete) {
        ExecutorService writer = tcpWriter;
        if (writer == null || !running) {
            close();
            if (onComplete != null) onComplete.run();
            return;
        }
        try {
            writer.execute(() -> {
                PrintWriter out = output;
                if (out != null && running) { out.println("LOGOUT"); out.flush(); }
                close();
                if (onComplete != null) onComplete.run();
            });
            writer.shutdown();
        } catch (RejectedExecutionException e) {
            close();
            if (onComplete != null) onComplete.run();
        }
    }

    public void close() {
        running = false;
        closeQuietly();
    }

    private void closeQuietly() {
        if (pinger != null) pinger.shutdownNow();
        if (tcpWriter != null && !tcpWriter.isShutdown()) tcpWriter.shutdownNow();
        if (udpSocket != null) udpSocket.close();
        try { if (socket != null) socket.close(); } catch (IOException ignored) { }
    }
}
