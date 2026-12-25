// PeerConnect - Computer Networks I (10636454), An-Najah National University
// Group: Farah Jaber (12324311) and Tala Jaber (12324406)

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;


public class Server {
    public static final int IDLE_TIMEOUT_MS = 30_000;

    private final ConcurrentHashMap<String, Session> online = new ConcurrentHashMap<>();
    private final Set<Session> connections = ConcurrentHashMap.newKeySet();
    private final AccountManager accountManager;
    private final ChatService chatService;

    private volatile Consumer<String> logger = message -> {};
    private volatile Runnable onChange = () -> {};

    private ServerSocket serverSocket;
    private ExecutorService threadPool;
    private ScheduledExecutorService reaper;
    private Thread acceptThread;
    private volatile boolean running;
    private volatile int idleTimeoutMs = IDLE_TIMEOUT_MS;

    @SuppressWarnings("this-escape")
    public Server() {
        accountManager = new AccountManager(this);
        chatService = new ChatService(this);
    }

    public void setLogger(Consumer<String> logger) { this.logger = logger; }
    public void setOnChange(Runnable onChange) { this.onChange = onChange; }
    public void setIdleTimeoutMs(int ms) { this.idleTimeoutMs = ms; }
    public void log(String message) { logger.accept(message); }
    public boolean isRunning() { return running; }
    public int getOnlineCount() { return online.size(); }
    public Map<String, Session> getOnlineUsers() { return online; }
    public Session getOnlineUser(String username) { return online.get(username); }
    public AccountManager getAccountManager() { return accountManager; }
    public ChatService getChatService() { return chatService; }
    public void notifyUsersChanged() { onChange.run(); }

    public synchronized void start(String bindIp, int port) throws IOException {
        if (running) return;
        accountManager.loadAccounts();
        serverSocket = new ServerSocket(port, 50, InetAddress.getByName(bindIp));
        threadPool = Executors.newCachedThreadPool();
        reaper = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "stale-session-reaper");
            t.setDaemon(true);
            return t;
        });
        reaper.scheduleWithFixedDelay(this::reapStale, 2, 2, TimeUnit.SECONDS);
        running = true;
        log("Server started on " + bindIp + ":" + serverSocket.getLocalPort());

        final ServerSocket listening = serverSocket;
        acceptThread = new Thread(() -> {
            while (running) {
                try {
                    Socket socket = listening.accept();
                    threadPool.submit(new ClientHandler(this, socket));
                } catch (IOException exception) {
                    if (running) log("Accept error: " + exception.getMessage());
                } catch (RuntimeException exception) {
                    if (running) log("Accept loop recovered from: " + exception);
                }
            }
        }, "accept-loop");
        acceptThread.start();
    }

    public int getPort() { return serverSocket == null ? -1 : serverSocket.getLocalPort(); }

    public synchronized void stop() {
        if (!running) return;
        running = false;
        try { serverSocket.close(); } catch (IOException ignored) { }
        reaper.shutdownNow();
        for (Session session : connections) {
            session.send(Protocol.message("ANNOUNCE", "text", "Server is shutting down"));
            session.close();
        }
        connections.clear();
        online.clear();
        threadPool.shutdownNow();
        try {
            threadPool.awaitTermination(2, TimeUnit.SECONDS);
            acceptThread.join(2000);
        } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        log("Server stopped");
        onChange.run();
    }

    public void track(Session session) { connections.add(session); }

    public synchronized boolean addOnlineUser(String username, Session session) {
        if (online.putIfAbsent(username, session) != null) return false;
        session.setUsername(username);
        return true;
    }

    public void removeSession(Session session, Socket socket) {
        try { socket.close(); } catch (IOException ignored) { }
        if (session == null) return;
        connections.remove(session);
        if (session.getUsername() != null && online.remove(session.getUsername(), session)) {
            log("Logged out / disconnected: " + session.getUsername());
            broadcastUsers();
            onChange.run();
        }
    }

    private void reapStale() {
        long now = System.currentTimeMillis();
        for (Session session : connections) {
            if (now - session.getLastSeen() > idleTimeoutMs) {
                log("Stale session removed (no traffic for " + (now - session.getLastSeen()) / 1000 + " s): "
                        + (session.getUsername() == null ? session.getIp() : session.getUsername()));
                session.close();
            }
        }
    }

    public synchronized String usersLine() {
        StringBuilder list = new StringBuilder();
        for (Session s : online.values()) {
            if (list.length() > 0) list.append(';');
            list.append(Protocol.encode(String.valueOf(s.getUsername()))).append(',')
                .append(Protocol.encode(s.getIp())).append(',')
                .append(s.getUdpPort()).append(',')
                .append(Protocol.encode(s.getStatus())).append(',')
                .append(s.getLastSeen());
        }
        return Protocol.message("USERS", "list", list.toString());
    }

    public synchronized void broadcastUsers() {
        String line = usersLine();
        for (Session s : online.values()) s.send(line);
    }

    public synchronized void sendUsers(Session recipient) {
        recipient.send(usersLine());
    }

    public void announce(String text) {
        String line = Protocol.message("ANNOUNCE", "text", text);
        for (Session s : online.values()) s.send(line);
        log("Announcement: " + text);
    }

    public void sendError(Session session, String code, String message, String id) {
        if (id == null || id.isEmpty()) session.send(Protocol.message("ERROR", "code", code, "msg", message));
        else session.send(Protocol.message("ERROR", "code", code, "msg", message, "id", id));
    }
}
