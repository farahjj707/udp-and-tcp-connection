import java.io.*;
import java.net.Socket;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
public class NetworkSmokeTest {
    static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
    public static void main(String[] args) throws Exception {
        check(Protocol.decode(Protocol.encode("hello world + &")) .equals("hello world + &"),"encoding");
        Path folder = Files.createTempDirectory("peerconnect-test");
        Path users = folder.resolve("users.txt");
        String salt = "demo-salt";
        Files.writeString(users, "testuser:"+salt+":"+AccountManager.sha256(salt+"test-password")+"\n");
        System.setProperty("peerconnect.users",users.toString());
        Server server = new Server();
        try {
            server.start("127.0.0.1",0);
            check(server.getAccountManager().authenticate("testuser","test-password"),"valid credentials");
            check(!server.getAccountManager().authenticate("testuser","wrong"),"invalid credentials");
            try (Socket socket = new Socket("127.0.0.1",server.getPort());
                 BufferedReader input = new BufferedReader(new InputStreamReader(socket.getInputStream(),StandardCharsets.UTF_8));
                 PrintWriter out = new PrintWriter(socket.getOutputStream(),true,StandardCharsets.UTF_8)) {
                socket.setSoTimeout(5000);
                out.println(Protocol.message("LOGIN","user","testuser","pass","test-password","udpPort","12345"));
                String line = input.readLine();
                check(line != null && line.startsWith("LOGIN_OK"), "login response");
                out.println("PING");
                boolean pong = false;
                for (int i=0; i<5; i++) {
                    String msg=input.readLine();
                    if ("PONG".equals(msg)) { pong=true; break; }
                    if (msg==null) break;
                }
                check(pong,"heartbeat response");
            }
        } finally {
            server.stop();
            Files.deleteIfExists(users);
            Files.deleteIfExists(folder);
        }
        System.out.println("PeerConnect network smoke test passed");
    }
}
