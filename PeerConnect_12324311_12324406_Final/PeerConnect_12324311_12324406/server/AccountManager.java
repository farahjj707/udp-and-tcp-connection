// PeerConnect - Computer Networks I (10636454), An-Najah National University
// Group: Farah Jaber (12324311) and Tala Jaber (12324406)
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;


public class AccountManager {
    private final Map<String, String[]> accounts = new ConcurrentHashMap<>();
    private final Server server;

    public AccountManager(Server server) {
        this.server = server;
    }

    public void loadAccounts() throws IOException {
        Path file = Paths.get(System.getProperty("peerconnect.users", "config/users.txt"));
        if (!Files.exists(file)) {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            String[][] demo = {{"alice", "alice123"}, {"bob", "bob123"}, {"carol", "carol123"}, {"dave", "dave123"}, {"erin", "erin123"}};
            List<String> lines = new ArrayList<>();
            for (String[] account : demo) {
                String salt = newSalt();
                lines.add(account[0] + ":" + salt + ":" + sha256(salt + account[1]));
            }
            Files.write(file, lines, StandardCharsets.UTF_8);
        }
        accounts.clear();
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] parts = line.split(":");
            if (parts.length == 3 && Protocol.USERNAME.matcher(parts[0]).matches()) {
                accounts.put(parts[0], new String[]{parts[1], parts[2]});
            } else {
                server.log("Ignored malformed line in " + file);
            }
        }
        server.log("Loaded " + accounts.size() + " accounts from " + file);
    }

    public boolean authenticate(String username, String password) {
        String[] entry = accounts.get(username);
        String salt = entry == null ? "00" : entry[0];
        byte[] actual = sha256(salt + password).getBytes(StandardCharsets.UTF_8);
        byte[] expected = (entry == null ? "x" : entry[1]).getBytes(StandardCharsets.UTF_8);
        return entry != null && MessageDigest.isEqual(actual, expected);
    }

    private static String newSalt() {
        byte[] salt = new byte[8];
        new SecureRandom().nextBytes(salt);
        return toHex(salt);
    }

    static String sha256(String value) {
        try {
            return toHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new RuntimeException(exception);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
