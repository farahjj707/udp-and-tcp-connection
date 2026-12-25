// PeerConnect - Computer Networks I (10636454), An-Najah National University
// Group: Farah Jaber (12324311) and Tala Jaber (12324406)

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;

public class ClientHandler implements Runnable {
    private final Server server;
    private final Socket socket;
    private Session session;

    public ClientHandler(Server server, Socket socket) {
        this.server = server;
        this.socket = socket;
    }

    @Override
    public void run() {
        try (BufferedReader input = new BufferedReader(
                new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
            session = new Session(socket);
            server.track(session);
            String line;
            while (server.isRunning() && (line = readBoundedLine(input, Protocol.MAX_FRAME)) != null) {
                session.updateLastSeen();
                try {
                    if (line.length() > Protocol.MAX_FRAME) {
                        server.sendError(session, "BAD_FRAME", "Frame too large", null);
                    } else if (!process(line)) {
                        break;
                    }
                } catch (Exception exception) { // malformed frame must never kill the thread
                    server.log("Malformed frame from " + describe() + ": " + exception.getClass().getSimpleName());
                    server.sendError(session, "BAD_FRAME", "Malformed frame", null);
                }
            }
        } catch (IOException exception) {
            server.log("Connection lost: " + describe());
        } finally {
            server.removeSession(session, socket);
        }
    }

    private static String readBoundedLine(BufferedReader input, int maxLength) throws IOException {
        StringBuilder line = new StringBuilder(Math.min(maxLength, 256));
        int ch;
        while ((ch = input.read()) != -1 && ch != '\n') {
            if (ch == '\r') continue;
            if (line.length() <= maxLength) line.append((char) ch);
        }
        if (ch == -1 && line.length() == 0) return null;
        return line.toString();
    }

    private String describe() {
        return session != null && session.getUsername() != null ? session.getUsername() : String.valueOf(socket.getRemoteSocketAddress());
    }

    private boolean process(String line) {
        String[] parts = Protocol.split(line);
        String command = parts[0];
        Map<String, String> args = Protocol.parse(parts);

        if (command.equals("PING")) { session.send("PONG"); return true; }
        if (command.equals("LOGIN")) return login(args);

        if (session.getUsername() == null) {
            server.sendError(session, "NOT_LOGGED_IN", "Login first", null);
            return true;
        }
        switch (command) {
            case "LOGOUT": session.send("LOGOUT_OK"); return false;
            case "USERS": server.sendUsers(session); break;
            case "STATUS": updateStatus(args.getOrDefault("status", "")); break;
            case "CHAT_TCP": server.getChatService().relay(session, args); break;
            default: server.sendError(session, "UNKNOWN_CMD", "Unknown command", null);
        }
        return true;
    }

    private boolean login(Map<String, String> args) {
        if (session.getUsername() != null) {
            server.sendError(session, "ALREADY_LOGGED_IN", "Already logged in", null);
            return true;
        }
        String username = args.getOrDefault("user", "");
        String password = args.getOrDefault("pass", "");
        int udpPort;
        try { udpPort = Integer.parseInt(args.getOrDefault("udpPort", "0")); } catch (NumberFormatException e) { udpPort = -1; }

        if (udpPort < 1 || udpPort > 65535) {
            server.sendError(session, "BAD_PORT", "Invalid UDP port", null);
            return false;
        }
        if (!server.getAccountManager().authenticate(username, password)) {
            server.log("Failed login attempt for user '" + username + "' from " + session.getIp());
            server.sendError(session, "BAD_CREDENTIALS", "Wrong username or password", null);
            return false;
        }
        session.setUdpPort(udpPort);
        if (!server.addOnlineUser(username, session)) {
            server.sendError(session, "DUPLICATE_LOGIN", "User '" + username + "' is already logged in", null);
            return false;
        }
        session.send(Protocol.message("LOGIN_OK", "user", username));
        server.log("Login: " + username + " from " + session.getIp() + " (UDP " + udpPort + ")");
        server.broadcastUsers();
        server.notifyUsersChanged();
        return true;
    }

    private void updateStatus(String status) {
        if (!status.equals("Online") && !status.equals("Busy") && !status.equals("Away")) {
            server.sendError(session, "BAD_STATUS", "Status must be Online, Busy or Away", null);
            return;
        }
        session.setStatus(status);
        server.log(session.getUsername() + " status -> " + status);
        server.broadcastUsers();
        server.notifyUsersChanged();
    }
}
