// PeerConnect - Computer Networks I (10636454), An-Najah National University
// Group: Farah Jaber (12324311) and Tala Jaber (12324406)

import java.io.IOException;
import java.io.OutputStreamWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

public class Session {
    private final Socket socket;
    private final OutputStreamWriter output;
    private final String ip;
    private final long connectedAt = System.currentTimeMillis();

    private volatile String username;
    private volatile int udpPort;
    private volatile String status = "Online";
    private volatile long lastSeen = System.currentTimeMillis();

    public Session(Socket socket) throws IOException {
        this.socket = socket;
        this.output = new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8);
        this.ip = socket.getInetAddress().getHostAddress();
    }

    public synchronized void send(String line) {
        try {
            output.write(line + "\n");
            output.flush();
        } catch (IOException exception) {
            close();
        }
    }

    public void close() {
        try { socket.close(); } catch (IOException ignored) { }
    }

    public Socket getSocket() { return socket; }
    public String getIp() { return ip; }
    public long getConnectedAt() { return connectedAt; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public int getUdpPort() { return udpPort; }
    public void setUdpPort(int udpPort) { this.udpPort = udpPort; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public long getLastSeen() { return lastSeen; }
    public void updateLastSeen() { lastSeen = System.currentTimeMillis(); }
}
