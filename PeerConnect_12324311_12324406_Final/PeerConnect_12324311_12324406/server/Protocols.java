// PeerConnect - Computer Networks I (10636454), An-Najah National University
// Group: Farah Jaber (12324311) and Tala Jaber (12324406)
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

public final class Protocols {
    public static final int MAX_TEXT = 1000;
    public static final int MAX_FRAME = 32768;
    public static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_.-]{1,32}");

    private Protocols() {}

    public static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    public static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }

    public static String message(String command, String... keyValues) {
        StringBuilder result = new StringBuilder(command);
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            result.append('\t').append(keyValues[i]).append('=').append(encode(keyValues[i + 1]));
        }
        return result.toString();
    }

    public static String[] split(String frame) {
        return frame.split("\t", -1);
    }

    public static Map<String, String> parse(String[] parts) {
        Map<String, String> values = new HashMap<>();
        for (int i = 1; i < parts.length; i++) {
            int eq = parts[i].indexOf('=');
            if (eq > 0) {
                values.put(parts[i].substring(0, eq), decode(parts[i].substring(eq + 1)));
            }
        }
        return values;
    }

    public static String udp(String command, String type, String id, String from, String to, String payload) {
        return message(command, "id", id, "from", from, "to", to,
                "ts", String.valueOf(System.currentTimeMillis()), "type", type, "payload", payload);
    }
}
