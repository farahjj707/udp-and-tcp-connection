// PeerConnect - Computer Networks I (10636454), An-Najah National University
// Group: Farah Jaber (12324311) and Tala Jaber (12324406)

import java.util.Map;

public class ChatService {
    private final Server server;

    public ChatService(Server server) {
        this.server = server;
    }

    public void relay(Session sender, Map<String, String> args) {
        String to = args.get("to");
        String id = args.getOrDefault("id", "");
        String text = args.get("text");

        if (to == null || text == null || text.isBlank() || text.codePointCount(0, text.length()) > Protocol.MAX_TEXT) {
            server.sendError(sender, "BAD_MESSAGE", "Missing recipient, or text empty / longer than 1000 characters", id);
            return;
        }
        Session recipient = server.getOnlineUser(to);
        if (recipient == null) {
            server.sendError(sender, "OFFLINE", to + " is not online", id);
            return;
        }
        recipient.send(Protocol.message("CHAT_TCP", "from", sender.getUsername(), "id", id,
                "text", text, "ts", String.valueOf(System.currentTimeMillis())));
        sender.send(Protocol.message("DELIVERED", "id", id, "to", to));
        server.log("TCP relay: " + sender.getUsername() + " -> " + to + " (" + text.length() + " chars, id " + id + ")");
    }
}
